package app.iduanju.ui.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Build
import android.os.IBinder
import android.net.ConnectivityManager
import android.net.Network
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.iduanju.core.hongguo.HGEpisode
import app.iduanju.core.hongguo.HGSeriesDetail
import app.iduanju.core.hongguo.HGStream
import app.iduanju.core.hongguo.HGStreamKind
import app.iduanju.core.hongguo.HGDashInfo
import app.iduanju.core.hongguo.HGDashTrack
import app.iduanju.core.huangguo.CoverCrypto
import app.iduanju.core.plugin.PluginMedia
import app.iduanju.core.plugin.PluginOut
import app.iduanju.plugin.validatePluginImageUrl
import org.json.JSONObject
import app.iduanju.IdjApp
import app.iduanju.data.DownloadParallelPrefs
import app.iduanju.data.HomeFolderPlaybackOrigin
import app.iduanju.data.VideoDownloadState
import app.iduanju.data.VideoDownloadStore
import app.iduanju.data.VideoDownloadTask
import app.iduanju.ui.home.adultHomeFolderSourceKeys
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.io.File
import java.io.ByteArrayOutputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/** Offline video downloads: app-private folder, raw streams kept as-is
 *  (direct mp4 / decrypted CENC mp4 / HLS folder with a local playlist / DASH
 *  dual-track folder with a local manifest), up to the configured number of
 *  episodes at once under a dataSync foreground service (default 5; HLS
 *  segments fetch with the configured per-episode thread count, default 16 -
 *  direct/CENC/DASH-track episodes stay single-stream each). Phase 2 added
 *  multi-bitrate HLS master playlists (the variant matching the player
 *  preference is downloaded whole, separate audio renditions included) and
 *  structured DASH dual-track. Live content is rejected at create time and
 *  again when its playlist carries no end-of-stream. Signed addresses are
 *  re-resolved per run; only episode identity (sid/vid/ep/page/media) and the
 *  preferred-quality label are persisted. */
object VideoDownloads {
    // Parallel engine (1.1.6): episode concurrency is decided by
    // DownloadParallelPrefs / the settings value, not by serialising the scope.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = ConcurrentHashMap<String, Job>()
    private val cencFiles = ConcurrentHashMap<String, CencFile>()
    private val coverBackfillRunning = AtomicBoolean(false)
    private val coverPersistInFlight: MutableSet<String> =
        java.util.Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
    private val networkBackfillRegistered = AtomicBoolean(false)
    private val _localCoverVersion = MutableStateFlow(0L)

    /** Bumped whenever a series cover file lands on disk, so history/continue rows
     *  that read [localCoverForSeries] during composition recompose and pick it up
     *  without waiting for a navigation change. */
    val localCoverVersion: StateFlow<Long> get() = _localCoverVersion

    fun downloadsDir(ctx: Context): File = File(ctx.filesDir, "downloads").apply { mkdirs() }

    private fun md5(s: String): String =
        java.security.MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    private fun safeName(vid: String): String =
        vid.replace(Regex("[^A-Za-z0-9_-]"), "_").let { if (it.length <= 80) it else it.take(47) + "-" + md5(vid) }
    private fun safePart(s: String?): String =
        s.orEmpty().replace(Regex("[^A-Za-z0-9_-]"), "").take(24).ifEmpty { "q" }

    fun relPathFor(vid: String, quality: String?, codec: String, kind: HGStreamKind): String {
        val stem = "${safeName(vid)}.${safePart(quality)}.${safePart(codec)}"
        return when (kind) {
            HGStreamKind.hls -> "$stem.hls"
            HGStreamKind.dash -> "$stem.dash"
            else -> "$stem.mp4"
        }
    }

    /** Resolve every selected episode, keep the playable ones queued. Returns the user-facing result. */
    suspend fun enqueueEpisodes(
        ctx: Context,
        sid: String,
        title: String,
        cover: String,
        episodes: List<HGEpisode>,
        origin: HomeFolderPlaybackOrigin?,
        live: Boolean,
        preferQuality: String?,
    ): String = withContext(Dispatchers.IO) {
        if (live) return@withContext "直播内容不支持下载"
        VideoDownloadStore.init(ctx)
        var added = 0; var dashRejected = 0; var failed = 0; var skipped = 0
        for (ep in episodes) {
            try {
                val r = EpisodeCache.resolve(ep).await()
                val picked = DecoderCaps.pick(r.streams, preferQuality)
                if (picked == null) { failed++; continue }
                if (picked.kind == HGStreamKind.dash && picked.dash == null) { dashRejected++; continue }
                val existing = VideoDownloadStore.snapshot().firstOrNull {
                    it.sid == sid && it.vid == ep.vid && it.ep == ep.ep && it.state != VideoDownloadState.FAILED
                }
                if (existing != null) { skipped++; continue }
                val task = VideoDownloadTask(
                    id = md5("$sid|${ep.vid}|${ep.ep}|${picked.quality}"),
                    sid = sid,
                    vid = ep.vid,
                    ep = ep.ep,
                    epTitle = ep.title,
                    page = ep.page,
                    media = ep.media,
                    title = title,
                    cover = cover,
                    quality = picked.quality,
                    codec = picked.codec,
                    kind = picked.kind.name,
                    state = VideoDownloadState.QUEUED,
                    relPath = relPathFor(ep.vid, picked.quality, picked.codec, picked.kind),
                    preferQuality = preferQuality,
                    homeFolderId = origin?.folderId.orEmpty(),
                    homeFolderAdult = origin?.adult == true,
                )
                VideoDownloadStore.upsert(task)
                added++
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { failed++ }
        }
        if (added > 0) startService(ctx.applicationContext)
        val parts = ArrayList<String>()
        if (added > 0) parts += "已加入下载 $added 集"
        if (dashRejected > 0) parts += "$dashRejected 集是 DASH 双轨但轨道信息不完整，已跳过"
        if (skipped > 0) parts += "已有 $skipped 集在下载列表里"
        if (failed > 0) parts += "$failed 集解析失败，可稍后再试"
        if (parts.isEmpty()) "没有可下载的集数" else parts.joinToString("；")
    }

    fun pause(id: String) {
        jobs[id]?.cancel()
        VideoDownloadStore.update(id) {
            if (it.state == VideoDownloadState.DOWNLOADING || it.state == VideoDownloadState.QUEUED)
                it.copy(state = VideoDownloadState.PAUSED) else it
        }
    }

    fun resume(ctx: Context, id: String) {
        val t = VideoDownloadStore.task(id) ?: return
        if (t.state == VideoDownloadState.COMPLETED) return
        VideoDownloadStore.update(id) { it.copy(state = VideoDownloadState.QUEUED, error = "") }
        startService(ctx.applicationContext)
    }

    fun delete(ctx: Context, id: String) {
        jobs[id]?.cancel()
        cencFiles.remove(id)?.let { runCatching { it.shutdown() } }
        val t = VideoDownloadStore.task(id)
        VideoDownloadStore.remove(id)
        if (t != null) {
            EpisodeCache.unregisterDownload(t.vid)
            scope.launch { deleteFiles(ctx, t) }
        }
    }

    /** Whole-series delete: stop this series' tasks, then remove its records and files.
     *  Playback history and other series are untouched. Mirrors single [delete] exactly. */
    fun deleteSeries(ctx: Context, ids: Collection<String>) {
        if (ids.isEmpty()) return
        val targets = ids.mapNotNull { VideoDownloadStore.task(it) }
        targets.forEach { EpisodeCache.unregisterDownload(it.vid) }
        if (targets.isEmpty()) return
        targets.forEach { t ->
            jobs[t.id]?.cancel()
            cencFiles.remove(t.id)?.let { runCatching { it.shutdown() } }
        }
        VideoDownloadStore.removeAll(targets.map { it.id })
        scope.launch { targets.forEach { deleteFiles(ctx, it) } }
    }

    private fun deleteFiles(ctx: Context, task: VideoDownloadTask) {
        File(downloadsDir(ctx), task.relPath + ".cover.jpg").delete()
        val f = File(downloadsDir(ctx), task.relPath)
        if (f.isDirectory) f.deleteRecursively() else {
            f.delete()
            File(f.parentFile, f.name + ".part").delete()
        }
    }

    fun startService(ctx: Context) {
        runCatching {
            ContextCompat.startForegroundService(ctx, Intent(ctx, VideoDownloadService::class.java))
        }
    }

    /** Completed files join the player's own lookup, so watching them needs no network. */
    fun registerCompletedTask(ctx: Context, task: VideoDownloadTask) {
        if (task.state != VideoDownloadState.COMPLETED) return
        val root = File(downloadsDir(ctx), task.relPath)
        val playable = playableFor(task, root) ?: return
        EpisodeCache.registerLocalDownload(task.vid, playable)
    }

    fun registerCompletedAll(ctx: Context) {
        VideoDownloadStore.init(ctx)
        VideoDownloadStore.snapshot().filter { it.state == VideoDownloadState.COMPLETED }
            .forEach { registerCompletedTask(ctx, it) }
        backfillCompletedCovers(ctx)
    }

    /** Local cover file kept beside the media file (relPath + ".cover.jpg"). */
    fun coverFileFor(ctx: Context, task: VideoDownloadTask): File =
        File(downloadsDir(ctx), task.relPath + ".cover.jpg")

    /** Cover to display for a task: the local file when it exists on disk, even if
     *  the stored field still holds the remote url (tasks finished before cover
     *  persistence landed, or a backfill that wrote the file before updating). */
    fun effectiveCover(ctx: Context, task: VideoDownloadTask): String {
        val f = coverFileFor(ctx, task)
        return if (f.isFile && f.length() > 0) "file://" + f.absolutePath else task.cover
    }

    /** Completed task of [sid] whose local cover file exists (checked by [exists]). */
    internal fun localCoverTask(
        tasks: List<VideoDownloadTask>, sid: String, exists: (VideoDownloadTask) -> Boolean,
    ): VideoDownloadTask? = tasks.firstOrNull {
        it.sid == sid && it.state == VideoDownloadState.COMPLETED && exists(it)
    }

    /** Local cover file:// uri for any completed download of [sid], for history/continue
     *  rows to show offline. Rows only reach the UI through the existing visibility
     *  filtering, so a locked adult series never surfaces here. */
    fun localCoverForSeries(ctx: Context, sid: String): String? {
        VideoDownloadStore.init(ctx)
        val task = localCoverTask(VideoDownloadStore.snapshot(), sid) { t ->
            val f = coverFileFor(ctx, t); f.isFile && f.length() > 0
        }
        if (task != null) return "file://" + coverFileFor(ctx, task).absolutePath
        // Series-level cover persisted from any successful online load (history /
        // continue-watching / detail), for items that were never downloaded:
        // offline those rows must not depend on the download registry at all.
        val f = seriesCoverFile(ctx, sid)
        return if (f.isFile && f.length() > 0) "file://" + f.absolutePath else null
    }

    fun coversDir(ctx: Context): File = File(ctx.filesDir, "covers").apply { mkdirs() }

    internal fun seriesCoverFileName(sid: String): String = md5(sid) + ".cover.jpg"

    fun seriesCoverFile(ctx: Context, sid: String): File = File(coversDir(ctx), seriesCoverFileName(sid))

    internal fun shouldPersistSeriesCover(cover: String, hasLocal: Boolean, inFlight: Boolean): Boolean =
        !hasLocal && !inFlight && coverNeedsBackfill(cover)

    /** Persist [cover] as the local series cover for [sid], best-effort and deduped.
     *  Called after any successful online cover load, so a row shown online can be
     *  shown offline later even when the series was never downloaded. The fetch
     *  itself is the load: offline it simply fails and a later online load retries. */
    fun scheduleSeriesCoverPersist(sid: String, cover: String, headers: Map<String, String> = emptyMap()) {
        if (sid.isEmpty() || !coverNeedsBackfill(cover)) return
        val key = md5(sid) + "|" + md5(cover)
        if (!coverPersistInFlight.add(key)) return
        scope.launch {
            try {
                val ctx = IdjApp.instance.applicationContext
                if (persistSeriesCover(ctx, sid, cover, headers) != null) {
                    _localCoverVersion.value += 1
                }
            } catch (_: Exception) {
                // Best-effort: no app instance (unit tests) or offline — retry later.
            } finally {
                coverPersistInFlight.remove(key)
            }
        }
    }

    /** Fetch-and-store the series cover now; returns the file:// uri or null.
     *  An already-stored cover is returned without touching the network. */
    suspend fun persistSeriesCover(
        ctx: Context, sid: String, cover: String, headers: Map<String, String> = emptyMap(),
    ): String? = persistSeriesCoverFile(
        coversDir(ctx.applicationContext), sid, cover, headers,
        PlayerHttp.client(false, cover), ::coverPluginAllowed,
    )

    internal suspend fun persistSeriesCoverFile(
        dir: File, sid: String, cover: String, headers: Map<String, String>,
        client: OkHttpClient, pluginAllowed: (String) -> Boolean,
    ): String? {
        val out = File(dir, seriesCoverFileName(sid))
        if (out.isFile && out.length() > 0) return "file://" + out.absolutePath
        return persistCoverTo(client, cover, headers, out, pluginAllowed)
    }

    private const val HISTORY_COVER_BACKFILL_LIMIT = 80

    /** Visible-history covers still missing a local file, newest first, deduped by
     *  series — the backfill candidate list. Callers pass only rows cleared for
     *  display under the current adult gate, so locked-adult covers never enter. */
    internal fun historyCoversNeedingPersist(
        rows: List<Pair<String, String>>, hasLocal: (String) -> Boolean,
        limit: Int = HISTORY_COVER_BACKFILL_LIMIT,
    ): List<Pair<String, String>> {
        val seen = HashSet<String>()
        val out = ArrayList<Pair<String, String>>()
        for ((sid, cover) in rows) {
            if (out.size >= limit) break
            if (sid.isEmpty() || !seen.add(sid)) continue
            if (!coverNeedsBackfill(cover) || hasLocal(sid)) continue
            out += sid to cover
        }
        return out
    }

    /** Best-effort backfill for completed tasks downloaded before cover
     *  persistence (1.1.26): point remote covers whose local file already exists at
     *  the file directly, and fetch the missing ones. Never blocks whoever called
     *  it; failures keep the remote url. The guard only prevents concurrent runs:
     *  a run that fails (offline cold start) must not consume the chance forever —
     *  the next call (back online, entering Download Management) retries. */
    fun backfillCompletedCovers(ctx: Context) = backfillAllCovers(ctx)

    /** [backfillCompletedCovers] plus visible-history series covers: a watched but
     *  never-downloaded item has no download task to carry a local cover, so its
     *  history/continue row can only go offline once the cover is persisted per
     *  series. Only rows cleared for display under the current adult gate are
     *  touched, so a locked adult cover is never fetched or warmed here. */
    fun backfillAllCovers(ctx: Context) {
        if (!coverBackfillRunning.compareAndSet(false, true)) return
        val appCtx = ctx.applicationContext
        scope.launch {
            try {
                VideoDownloadStore.init(appCtx)
                // Local file already on disk: just repoint the stored cover, no network.
                VideoDownloadStore.snapshot()
                    .filter { it.state == VideoDownloadState.COMPLETED }
                    .forEach { t ->
                        val f = coverFileFor(appCtx, t)
                        if (f.isFile && f.length() > 0 && !t.cover.startsWith("file:")) {
                            VideoDownloadStore.update(t.id) { it.copy(cover = "file://" + f.absolutePath) }
                        }
                    }
                // Remote cover, no local file yet: fetch it (best-effort, sequential).
                VideoDownloadStore.snapshot()
                    .filter { it.state == VideoDownloadState.COMPLETED && coverNeedsBackfill(it.cover) }
                    .forEach { t ->
                        val f = coverFileFor(appCtx, t)
                        if (f.isFile && f.length() > 0) return@forEach
                        val local = persistCoverTo(
                            PlayerHttp.client(false, t.cover), t.cover, emptyMap(), f,
                            pluginAllowed = ::coverPluginAllowed,
                        )
                        if (local != null) {
                            VideoDownloadStore.update(t.id) { it.copy(cover = local) }
                            _localCoverVersion.value += 1
                        }
                    }
                // History/continue series covers (visible rows only, newest first).
                val ia = runCatching { IdjApp.instance }.getOrNull()
                if (ia != null) {
                    val adultFolderIds = ia.settings.homeFolders.filter { it.adult }.map { it.id }.toSet()
                    val rows = runCatching {
                        ia.library.visibleHistoryUnmerged(
                            adultFolderIds, ia.cms.adultUnlocked,
                            adultHomeFolderSourceKeys(ia.settings.homeFolders),
                        )
                    }.getOrDefault(emptyList())
                    val candidates = historyCoversNeedingPersist(
                        rows.map { it.seriesId to it.cover },
                        hasLocal = { sid ->
                            val f = seriesCoverFile(appCtx, sid); f.isFile && f.length() > 0
                        },
                    )
                    for ((sid, cover) in candidates) {
                        val local = persistSeriesCover(appCtx, sid, cover)
                        if (local != null) _localCoverVersion.value += 1
                    }
                }
            } catch (_: Exception) {
                // Backfill is best-effort only; offline keeps showing the remote url attempt.
            } finally {
                coverBackfillRunning.set(false)
            }
        }
    }

    /** Re-run cover backfill whenever connectivity (re)appears: an offline cold
     *  start must not be the last chance to persist covers — coming back online
     *  is. Registered once per process; the callback also fires for the network
     *  that is already up at registration, which doubles as a startup retry. */
    fun ensureNetworkCoverBackfill(ctx: Context) {
        if (!networkBackfillRegistered.compareAndSet(false, true)) return
        val appCtx = ctx.applicationContext
        runCatching {
            val cm = appCtx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    backfillAllCovers(appCtx)
                }
            })
        }
    }

    internal fun playableFor(task: VideoDownloadTask, root: File): Playable? = when (task.kind) {
        HGStreamKind.hls.name -> File(root, "index.m3u8").takeIf { it.isFile && it.length() > 0 }?.let { idx ->
            Playable(idx.absolutePath, task.quality, task.codec, false, hls = true, kind = MediaKind.Hls)
        }
        HGStreamKind.dash.name -> File(root, "index.mpd").takeIf { it.isFile && it.length() > 0 }?.let { idx ->
            Playable(idx.absolutePath, task.quality, task.codec, false, kind = MediaKind.Dash)
        }
        HGStreamKind.mp4Cenc.name -> root.takeIf { it.isFile && it.length() > 0 }?.let { f ->
            Playable(f.absolutePath, task.quality, task.codec, true, kind = MediaKind.Progressive)
        }
        else -> root.takeIf { it.isFile && it.length() > 0 }?.let { f ->
            Playable(f.absolutePath, task.quality, task.codec, false, kind = MediaKind.Progressive)
        }
    }

    /** The completed task for one episode of a series, preferring an exact vid match
     *  (entries rebuilt from history/detail can carry a different vid reconstruction). */
    internal fun pickCompletedTask(
        tasks: List<VideoDownloadTask>, sid: String, ep: Int, vid: String,
    ): VideoDownloadTask? {
        val done = tasks.filter { it.sid == sid && it.ep == ep && it.state == VideoDownloadState.COMPLETED }
        return done.firstOrNull { it.vid == vid } ?: done.firstOrNull()
    }

    /** Offline fallback by (series, episode): a completed task whose file still exists,
     *  re-registered under its own vid so later lookups hit it directly. */
    fun completedPlayableForEpisode(ctx: Context, sid: String, ep: Int, vid: String): Playable? {
        VideoDownloadStore.init(ctx)
        val task = pickCompletedTask(VideoDownloadStore.snapshot(), sid, ep, vid) ?: return null
        val playable = playableFor(task, File(downloadsDir(ctx), task.relPath)) ?: return null
        EpisodeCache.registerLocalDownload(task.vid, playable)
        return playable
    }

    /** Minimal offline detail synthesized from completed downloads of one series, for a
     *  cold start whose online detail fetch failed (no cached detail after restart):
     *  title/cover from the tasks, episode list from the tasks whose files still exist.
     *  Included tasks are registered in EpisodeCache so the player's local hit plays
     *  them with no network. Null when nothing playable is downloaded. */
    fun completedDetailFor(ctx: Context, sid: String): HGSeriesDetail? {
        VideoDownloadStore.init(ctx)
        val dir = downloadsDir(ctx)
        val tasks = VideoDownloadStore.snapshot()
        val detail = buildCompletedDetail(sid, tasks, playable = { playableFor(it, File(dir, it.relPath)) != null }, coverOf = { effectiveCover(ctx, it) }) ?: return null
        tasks.filter { it.sid == sid && it.state == VideoDownloadState.COMPLETED }
            .forEach { registerCompletedTask(ctx, it) }
        return detail
    }

    internal fun buildCompletedDetail(
        sid: String,
        tasks: List<VideoDownloadTask>,
        coverOf: (VideoDownloadTask) -> String = { it.cover },
        playable: (VideoDownloadTask) -> Boolean,
    ): HGSeriesDetail? {
        val done = tasks.filter { it.sid == sid && it.state == VideoDownloadState.COMPLETED && playable(it) }
        if (done.isEmpty()) return null
        val byEp = done.groupBy { it.ep }.mapValues { (_, group) -> group.first() }
        val episodes = byEp.keys.sorted().map { ep ->
            val t = byEp.getValue(ep)
            HGEpisode(t.ep, t.vid, 0, t.epTitle, t.page, t.media)
        }
        val first = done.firstOrNull { it.title.isNotBlank() } ?: done.first()
        return HGSeriesDetail(
            seriesId = sid,
            title = first.title.ifBlank { sid },
            cover = done.map { coverOf(it) }.firstOrNull { it.startsWith("file://") }
                ?: done.firstOrNull { coverOf(it).isNotBlank() }?.let { coverOf(it) }.orEmpty(),
            totalEps = episodes.maxOf { it.ep },
            episodes = episodes,
        )
    }

    private const val COVER_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

    /** Headers for fetching a cover image: caller/plugin headers win; only the missing
     *  User-Agent/Referer get fallbacks. Many image CDNs reject OkHttp's bare default
     *  UA (or a request with no Referer) even though the same cover loads fine through
     *  the plugin's own resolved headers at download time. */
    internal fun coverFetchHeaders(headers: Map<String, String>, cover: String): Map<String, String> {
        val out = LinkedHashMap(headers)
        if (out.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
            out["User-Agent"] = COVER_USER_AGENT
        }
        if (out.keys.none { it.equals("Referer", ignoreCase = true) }) {
            runCatching {
                val u = java.net.URI(cover.trim())
                val scheme = u.scheme?.lowercase()
                if ((scheme == "http" || scheme == "https") && !u.authority.isNullOrBlank()) {
                    out["Referer"] = "$scheme://${u.authority}/"
                }
            }
        }
        return out
    }

    /** A plugin that is installed and enabled may have its idjimg:// cover persisted;
     *  anything else (missing/disabled plugin, uninitialised store) may not. */
    private fun coverPluginAllowed(pluginId: String): Boolean =
        runCatching { IdjApp.instance.plugins.mediaPolicy(pluginId) != null }.getOrDefault(false)

    internal data class CoverTarget(
        val url: String,
        val headers: Map<String, String>,
        val transform: JSONObject?,
        val pluginId: String?,
    )

    /** Resolve a stored cover to its fetch target: idjimg:// refs are unwrapped to the
     *  inner http(s) url (validated exactly like the plugin image fetcher) with the
     *  ref's allowed headers overriding the caller's; plain http(s) covers pass with
     *  the caller's headers. Anything else (file:, empty, credentialed/invalid) -> null. */
    internal fun coverTarget(cover: String, headers: Map<String, String>): CoverTarget? {
        val c = cover.trim()
        if (c.isEmpty()) return null
        if (c.startsWith(PluginMedia.scheme)) {
            val ref = PluginMedia.parse(c) ?: return null
            val http = ref.url.trim().toHttpUrlOrNull() ?: return null
            runCatching { validatePluginImageUrl(http) }.getOrNull() ?: return null
            val merged = LinkedHashMap(headers)
            ref.headers.filterKeys { it.lowercase() in PluginOut.allowedHeaders }.forEach { (k, v) ->
                merged.keys.firstOrNull { it.equals(k, ignoreCase = true) }?.let { merged.remove(it) }
                merged[k] = v
            }
            return CoverTarget(http.toString(), merged, ref.transform, ref.plugin)
        }
        if (c.startsWith("http://") || c.startsWith("https://")) {
            val http = c.toHttpUrlOrNull() ?: return null
            runCatching { validatePluginImageUrl(http) }.getOrNull() ?: return null
            return CoverTarget(http.toString(), headers, null, null)
        }
        return null
    }

    internal fun coverNeedsBackfill(cover: String): Boolean {
        val c = cover.trim()
        return c.startsWith("http://") || c.startsWith("https://") || c.startsWith(PluginMedia.scheme)
    }

    private fun unscrambleCoverStripes(data: ByteArray, segments: Int): ByteArray? {
        val src = BitmapFactory.decodeByteArray(data, 0, data.size) ?: return null
        val plan = PluginMedia.stripes(src.height, segments)
        val bmp = if (plan.isEmpty()) src else {
            val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            for ((sy, dy, h) in plan) {
                canvas.drawBitmap(src, Rect(0, sy, src.width, sy + h), Rect(0, dy, src.width, dy + h), null)
            }
            src.recycle()
            out
        }
        val bytes = ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
        if (bmp === src) src.recycle() else bmp.recycle()
        return bytes.takeIf { it.isNotEmpty() }
    }

    /** Best-effort cover persistence at completion: downloads the cover bytes next to the
     *  media file and returns a file:// uri for the task cover, or null (keep the remote
     *  url) when there is nothing remote to save or the fetch fails. idjimg:// covers are
     *  unwrapped and fetched with the cover's own headers (which win over the caller's,
     *  e.g. stream headers), gated on the owning plugin being enabled; declared
     *  transforms and the CoverCrypto fallback are applied exactly like the plugin image
     *  fetcher, and HTML challenge pages are refused. */
    internal suspend fun persistCoverTo(
        client: OkHttpClient,
        cover: String,
        headers: Map<String, String>,
        outFile: File,
        pluginAllowed: (String) -> Boolean = { true },
    ): String? {
        val target = coverTarget(cover, headers) ?: return null
        if (target.pluginId != null && !pluginAllowed(target.pluginId)) return null
        return try {
            val n = downloadBytesToFile(client, target.url, coverFetchHeaders(target.headers, target.url), outFile)
            if (n <= 0 || !outFile.isFile || outFile.length() == 0L) return null
            val raw = outFile.readBytes()
            val head = raw.take(64).toByteArray().toString(Charsets.UTF_8).lowercase()
            if (head.contains("<!doctype") || head.contains("<html")) {
                outFile.delete()
                return null
            }
            var data = raw
            val t = target.transform
            if (t != null) {
                when (t.optString("type")) {
                    "aes" -> data = runCatching { PluginMedia.aes(t, raw) }.getOrDefault(raw)
                    "xor" -> data = runCatching { PluginMedia.xor(t, raw) }.getOrDefault(raw)
                    "stripes" -> {
                        val unscrambled = runCatching { unscrambleCoverStripes(raw, t.optInt("segments")) }.getOrNull()
                        if (unscrambled == null) {
                            outFile.delete()
                            return null
                        }
                        data = unscrambled
                    }
                }
            }
            val ck = CoverCrypto.kind(target.url)
            if (ck != CoverCrypto.Kind.plain && !CoverCrypto.looksLikeImage(data)) {
                val resolved = runCatching { CoverCrypto.decrypt(raw, ck) }.getOrNull()
                if (resolved != null && CoverCrypto.looksLikeImage(resolved)) data = resolved
            }
            if (!data.contentEquals(raw)) {
                val part = File(outFile.parentFile, outFile.name + ".part")
                part.writeBytes(data)
                if (!part.renameTo(outFile)) { outFile.delete(); part.renameTo(outFile) }
            }
            if (outFile.isFile && outFile.length() > 0) "file://" + outFile.absolutePath else null
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    /** Current simultaneous-episode cap from settings (default 5 before/without a saved value). */
    private fun parallelEpisodeLimit(): Int = runCatching {
        IdjApp.instance.settings.downloadParallelEpisodes
    }.getOrDefault(DownloadParallelPrefs.DEFAULT_PARALLEL_EPISODES)

    /** Per-episode thread count for a task starting now (default 16). Running tasks keep
     *  the value they started with; the thread setting only applies to new starts. */
    private fun threadsPerEpisode(): Int = runCatching {
        IdjApp.instance.settings.downloadThreadsPerEpisode
    }.getOrDefault(DownloadParallelPrefs.DEFAULT_THREADS_PER_EPISODE)

    /** Parallel engine loop, driven by [VideoDownloadService]. Fills up to the configured
     *  simultaneous-episode cap, then keeps polling while anything runs or waits, so
     *  raising the cap promptly starts waiting tasks and lowering it only stops new
     *  starts (running tasks are never cancelled for that). Returns when nothing is
     *  queued and nothing is running. */
    suspend fun runEngineLoop(ctx: Context, onTask: (VideoDownloadTask) -> Unit) {
        VideoDownloadStore.init(ctx)
        while (true) {
            currentCoroutineContext().ensureActive()
            val runningIds = jobs.filterValues { it.isActive }.keys.toSet()
            val toStart = pickTasksToStart(
                VideoDownloadStore.snapshot(), runningIds, parallelEpisodeLimit(),
            )
            for (next in toStart) {
                // Claim only if still queued (a pause may have landed after the snapshot).
                val running = VideoDownloadStore.update(next.id) {
                    if (it.state == VideoDownloadState.QUEUED) it.copy(state = VideoDownloadState.DOWNLOADING, error = "") else it
                } ?: continue
                if (running.state != VideoDownloadState.DOWNLOADING) continue
                onTask(running)
                val child = scope.launch { runTask(ctx, running, onTask) }
                jobs[running.id] = child
                child.invokeOnCompletion { jobs.remove(running.id, child) }
                // A pause landing in the claim window (before the job was
                // registered) must still stop this start.
                if (VideoDownloadStore.task(running.id)?.state != VideoDownloadState.DOWNLOADING) child.cancel()
            }
            val anyActive = jobs.values.any { it.isActive }
            val anyQueued = VideoDownloadStore.snapshot().any { it.state == VideoDownloadState.QUEUED }
            if (!anyActive && !anyQueued) return
            delay(200)
        }
    }

    private suspend fun runTask(ctx: Context, task: VideoDownloadTask, onTask: (VideoDownloadTask) -> Unit) {
        val report: (VideoDownloadTask) -> Unit = { t -> VideoDownloadStore.update(t.id) { cur ->
            cur.copy(
                downloaded = t.downloaded, total = if (t.total > 0) t.total else cur.total,
                segmentsDone = t.segmentsDone, segmentsTotal = t.segmentsTotal,
            )
        }?.let(onTask) }
        try {
            val cur = VideoDownloadStore.task(task.id) ?: return
            val ep = HGEpisode(cur.ep, cur.vid, 0, cur.epTitle, cur.page, cur.media)
            val r = EpisodeCache.resolve(ep, force = true).await()
            val picked = DecoderCaps.pick(r.streams, cur.quality)
                ?: throw IOException(r.err ?: "无法解析播放地址")
            if (picked.kind.name != cur.kind)
                throw IOException("片源格式已变化，请删除该任务重新下载")
            val root = File(downloadsDir(ctx), cur.relPath)
            when (picked.kind) {
                HGStreamKind.mp4Clear -> downloadDirectTask(ctx, cur, picked, report)
                HGStreamKind.mp4Cenc -> downloadCencTask(ctx, cur, picked, report)
                HGStreamKind.hls -> downloadHlsTask(ctx, cur, picked, report, threadsPerEpisode())
                HGStreamKind.dash -> downloadDashTask(ctx, cur, picked, report)
            }
            val probe = when (cur.kind) {
                HGStreamKind.hls.name -> File(root, "index.m3u8")
                HGStreamKind.dash.name -> File(root, "index.mpd")
                else -> root
            }
            if (!probe.exists() || probe.length() == 0L) throw IOException("下载文件为空")
            val dashBytes = if (cur.kind == HGStreamKind.dash.name) {
                File(root, "video.mp4").length() + File(root, "audio.m4a").length()
            } else 0L
            if (cur.kind == HGStreamKind.dash.name && dashBytes == 0L) throw IOException("下载文件为空")
            val localCover = persistCoverTo(
                PlayerHttp.client(false, cur.cover), cur.cover, picked.headers,
                File(downloadsDir(ctx), cur.relPath + ".cover.jpg"),
                pluginAllowed = ::coverPluginAllowed,
            )
            val done = VideoDownloadStore.update(cur.id) {
                it.copy(
                    state = VideoDownloadState.COMPLETED, error = "",
                    cover = localCover ?: it.cover,
                    downloaded = when (it.kind) {
                        HGStreamKind.hls.name -> it.downloaded
                        HGStreamKind.dash.name -> dashBytes
                        else -> probe.length()
                    },
                    total = when (it.kind) {
                        HGStreamKind.hls.name -> it.total
                        HGStreamKind.dash.name -> dashBytes
                        else -> probe.length()
                    },
                )
            }
            if (done != null) { registerCompletedTask(ctx, done); onTask(done) }
        } catch (e: CancellationException) {
            // Paused (or deleted) mid-flight: keep whatever partial bytes are resumable.
            if (task.kind == HGStreamKind.mp4Cenc.name) cencFiles[task.id]?.relax()
            VideoDownloadStore.update(task.id) {
                if (it.state == VideoDownloadState.DOWNLOADING) it.copy(state = VideoDownloadState.PAUSED) else it
            }
        } catch (e: Exception) {
            if (task.kind == HGStreamKind.mp4Cenc.name) {
                cencFiles.remove(task.id)?.let { runCatching { it.shutdown() } }
            }
            VideoDownloadStore.update(task.id) {
                it.copy(state = VideoDownloadState.FAILED, error = e.message ?: e.javaClass.simpleName)
            }
        }
    }

    private suspend fun downloadDirectTask(
        ctx: Context, task: VideoDownloadTask, stream: HGStream,
        report: (VideoDownloadTask) -> Unit,
    ) {
        val dir = downloadsDir(ctx)
        val target = File(dir, task.relPath)
        val part = File(dir, task.relPath + ".part")
        var lastSent = -1L
        downloadDirectFile(
            client = PlayerHttp.client(stream.lan, stream.url),
            url = stream.url, headers = stream.headers, partFile = part,
        ) { done, total ->
            if (done - lastSent >= 256 * 1024 || done == total) {
                lastSent = done
                report(task.copy(downloaded = done, total = total))
            }
        }
        if (!part.renameTo(target)) {
            target.delete()
            if (!part.renameTo(target)) throw IOException("保存下载文件失败")
        }
        target.setLastModified(System.currentTimeMillis())
    }

    private suspend fun downloadCencTask(
        ctx: Context, task: VideoDownloadTask, stream: HGStream,
        report: (VideoDownloadTask) -> Unit,
    ) {
        val target = File(downloadsDir(ctx), task.relPath)
        val urls = listOfNotNull(stream.url, stream.backupURL?.takeIf { it.isNotBlank() && it != stream.url })
        val headers = PlayerHttp.safe(stream.headers).toMutableMap().apply {
            putIfAbsent("User-Agent", "com.phoenix.read/73932")
        }
        val cf = cencFiles[task.id] ?: CencFile(task.id, urls, headers, stream.key, target) {}
            .also { cencFiles[task.id] = it }
        cf.prefetch(Long.MAX_VALUE)
        while (true) {
            currentCoroutineContext().ensureActive()
            if (cf.complete) break
            if (cf.isFailed) throw IOException("加密流下载失败")
            report(task.copy(downloaded = cf.downloadedBytes(), total = cf.totalBytes()))
            delay(400)
        }
        cencFiles.remove(task.id)
        if (!target.exists() || target.length() == 0L) throw IOException("下载文件为空")
    }

    private suspend fun downloadHlsTask(
        ctx: Context, task: VideoDownloadTask, stream: HGStream,
        report: (VideoDownloadTask) -> Unit,
        threadsPerEpisode: Int = DownloadParallelPrefs.DEFAULT_THREADS_PER_EPISODE,
    ) {
        val outDir = File(downloadsDir(ctx), task.relPath).apply { mkdirs() }
        val client = PlayerHttp.client(stream.lan, stream.url)
        val playlist = stream.hlsManifest?.takeIf { it.isNotBlank() } ?: fetchPlaylist(client, stream)
        var bytes = 0L
        downloadHlsResolved(
            client = client, firstText = playlist, firstUrl = stream.url,
            headers = stream.headers, keyBytes = decodeHex16(stream.key), outDir = outDir,
            preferQuality = task.preferQuality ?: stream.quality,
            segmentParallelism = threadsPerEpisode,
        ) { doneSegs, totalSegs, totalBytes ->
            bytes = totalBytes
            report(task.copy(downloaded = totalBytes, segmentsDone = doneSegs, segmentsTotal = totalSegs))
        }
        if (bytes == 0L) report(task.copy(downloaded = 0L))
    }

    private suspend fun downloadDashTask(
        ctx: Context, task: VideoDownloadTask, stream: HGStream,
        report: (VideoDownloadTask) -> Unit,
    ) {
        val dash = stream.dash ?: throw IOException("DASH 双轨信息不可用，无法下载")
        val root = File(downloadsDir(ctx), task.relPath).apply { mkdirs() }
        var lastSent = -1L
        downloadDashTracks(
            client = PlayerHttp.client(stream.lan, stream.url),
            dash = dash, headers = stream.headers, outDir = root,
        ) { done, total ->
            if (done - lastSent >= 256 * 1024 || done == total) {
                lastSent = done
                report(task.copy(downloaded = done, total = total, segmentsDone = 0, segmentsTotal = 0))
            }
        }
    }

    private suspend fun fetchPlaylist(client: OkHttpClient, stream: HGStream): String =
        fetchTextFile(client, stream.url, stream.headers)
}

/** Foreground service that keeps queued downloads moving after the UI is gone. */
class VideoDownloadService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var loopStarted = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "离线下载", NotificationManager.IMPORTANCE_LOW).apply {
                description = "视频离线下载进度"
            }
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundCompat(buildNotification("离线下载", "准备下载…"))
        if (!loopStarted) {
            loopStarted = true
            serviceScope.launch {
                VideoDownloads.runEngineLoop(applicationContext) { task -> notifyTask(task) }
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun notifyTask(task: VideoDownloadTask) {
        val kept = VideoDownloadStore.task(task.id) ?: return
        runCatching {
            getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotification(kept))
        }
    }

    private fun buildNotification(title: String, text: String): Notification {
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, app.iduanju.MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(0, 0, false)
            .build()
    }

    private fun buildNotification(task: VideoDownloadTask): Notification {
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, app.iduanju.MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val epText = if (task.epTitle.isNotBlank()) task.epTitle else "第 ${task.ep} 集"
        val detail = when (task.state) {
            VideoDownloadState.COMPLETED -> "下载完成"
            VideoDownloadState.FAILED -> "下载失败：${task.error}"
            VideoDownloadState.PAUSED -> "已暂停"
            else -> progressText(task)
        }
        val b = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(task.title.ifBlank { "离线下载" })
            .setContentText("$epText · $detail")
            .setContentIntent(open)
            .setOngoing(task.state == VideoDownloadState.DOWNLOADING || task.state == VideoDownloadState.QUEUED)
            .setOnlyAlertOnce(true)
        if (task.total > 0 && task.state == VideoDownloadState.DOWNLOADING) {
            b.setProgress(100, (task.progress * 100).toInt(), false)
        }
        return b.build()
    }

    private fun progressText(task: VideoDownloadTask): String = when {
        task.kind == HGStreamKind.hls.name && task.segmentsTotal > 0 ->
            "分片 ${task.segmentsDone}/${task.segmentsTotal}"
        task.total > 0 -> "${formatBytes(task.downloaded)} / ${formatBytes(task.total)}"
        task.downloaded > 0 -> "已下载 ${formatBytes(task.downloaded)}"
        else -> "等待下载…"
    }

    private fun formatBytes(n: Long): String = when {
        n >= 1024L * 1024 -> "%.1f MB".format(n / 1048576.0)
        n >= 1024L -> "${n / 1024} KB"
        else -> "$n B"
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= 34) {
            ServiceCompat.startForeground(
                this, NOTIF_ID, notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            @Suppress("DEPRECATION")
            startForeground(NOTIF_ID, notification)
        }
    }

    private companion object {
        const val CHANNEL = "video-downloads"
        const val NOTIF_ID = 4103
    }
}

/**
 * Pure queue decision for the parallel engine: how many queued tasks may start
 * now given the tasks already running (by id) and the simultaneous-episode cap.
 * Snapshot order is preserved (the longest-waiting queued task starts first,
 * same pick order as the old serial loop). A cap lowered below the running
 * count starts nothing and cancels nothing.
 */
internal fun pickTasksToStart(
    tasks: List<VideoDownloadTask>,
    runningIds: Set<String>,
    limit: Int,
): List<VideoDownloadTask> {
    val slots = (limit - runningIds.size).coerceAtLeast(0)
    if (slots == 0) return emptyList()
    return tasks.filter { it.state == VideoDownloadState.QUEUED && it.id !in runningIds }.take(slots)
}

// ── Engine primitives (pure IO + OkHttp; unit-tested directly) ───────────────────────────────

internal fun safeDownloadHeaders(headers: Map<String, String>): Map<String, String> =
    headers.entries
        .filter { (k, v) -> k.isNotBlank() && !k.equals("range", true) && k.all { it.code in 0x21..0x7e && it != ':' } && v.all { it.code >= 0x20 && it.code != 0x7f } }
        .associate { (k, v) -> k to v.trim() }

internal fun contentRangeTotal(header: String?): Long? =
    header?.substringAfterLast('/')?.trim()?.toLongOrNull()?.takeIf { it > 0 }

internal fun decodeHex16(hex: String?): ByteArray? {
    val clean = hex?.trim().orEmpty()
    if (clean.length != 32) return null
    return runCatching {
        ByteArray(16) { clean.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }.getOrNull()
}

/**
 * Downloads [url] into [partFile], resuming from its current length when the server
 * answers 206, restarting when it answers 200. Returns the full size when known.
 * The caller renames the part file on success.
 */
internal suspend fun downloadDirectFile(
    client: OkHttpClient,
    url: String,
    headers: Map<String, String>,
    partFile: File,
    onProgress: (downloaded: Long, total: Long) -> Unit = { _, _ -> },
): Long = withContext(Dispatchers.IO) {
    partFile.parentFile?.mkdirs()
    var offset = if (partFile.isFile) partFile.length() else 0L
    val req = Request.Builder().url(url)
        .apply {
            safeDownloadHeaders(headers).forEach { (k, v) -> header(k, v) }
            if (offset > 0) header("Range", "bytes=$offset-")
        }.build()
    val call = client.newCall(req)
    currentCoroutineContext()[Job]?.invokeOnCompletion { cause -> if (cause is CancellationException) runCatching { call.cancel() } }
    call.execute().use { resp ->
        if (resp.code == 416 && offset > 0) {
            onProgress(offset, offset)
            return@use offset
        }
        if (!resp.isSuccessful) throw IOException("下载失败 HTTP ${resp.code}")
        val body = resp.body ?: throw IOException("下载失败：空响应")
        val append = resp.code == 206 && offset > 0
        val total = contentRangeTotal(resp.header("Content-Range"))
            ?: body.contentLength().takeIf { it > 0 }?.let { if (append) offset + it else it }
            ?: if (append) offset else -1L
        var downloaded = if (append) offset else 0L
        val buf = ByteArray(256 * 1024)
        FileOutputStream(partFile, append).use { out ->
            val input = body.byteStream()
            var lastSent = -1L
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = input.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                downloaded += n
                if (downloaded - lastSent >= 256 * 1024) { lastSent = downloaded; onProgress(downloaded, total) }
            }
            out.flush()
            if (!append) offset = 0L
            onProgress(downloaded, total)
        }
        if (downloaded == 0L) throw IOException("下载文件为空")
        if (total > 0 && downloaded < total) throw IOException("下载不完整（$downloaded/$total 字节）")
        downloaded
    }
}

internal suspend fun downloadBytesToFile(
    client: OkHttpClient,
    url: String,
    headers: Map<String, String>,
    outFile: File,
): Long = withContext(Dispatchers.IO) {
    if (outFile.isFile && outFile.length() > 0) return@withContext outFile.length()
    outFile.parentFile?.mkdirs()
    val req = Request.Builder().url(url)
        .apply { safeDownloadHeaders(headers).forEach { (k, v) -> header(k, v) } }.build()
    val call = client.newCall(req)
    currentCoroutineContext()[Job]?.invokeOnCompletion { cause -> if (cause is CancellationException) runCatching { call.cancel() } }
    call.execute().use { resp ->
        if (!resp.isSuccessful) throw IOException("下载失败 HTTP ${resp.code}")
        val bytes = resp.body?.bytes() ?: throw IOException("下载失败：空响应")
        if (bytes.isEmpty()) throw IOException("下载文件为空")
        val part = File(outFile.parentFile, outFile.name + ".part")
        part.writeBytes(bytes)
        if (!part.renameTo(outFile)) { outFile.delete(); part.renameTo(outFile) }
        bytes.size.toLong()
    }
}

/**
 * Why this media playlist cannot be downloaded whole, or null when it can.
 * Master playlists never reach here (downloadHlsResolved picks a variant
 * first); a media playlist with no end-of-stream marker is treated as live
 * and refused, so a live channel can never become a half-downloaded task.
 */
internal fun hlsUnsupportedReason(playlist: String): String? {
    val head = playlist.trimStart('﻿')
    return when {
        !head.startsWith("#EXTM3U", ignoreCase = true) -> "不是有效的 HLS 播放列表"
        hlsIsMaster(playlist) -> "这是多码率主清单，需要先选择变体"
        Regex("""#EXT-X-KEY:[^\n]*METHOD\s*=\s*(?!NONE\b|AES-128\b)[A-Za-z0-9-]+""", RegexOption.IGNORE_CASE)
            .containsMatchIn(playlist) -> "加密方式不支持离线下载"
        !playlist.contains("#EXT-X-ENDLIST", ignoreCase = true) &&
            !Regex("""#EXT-X-PLAYLIST-TYPE:\s*VOD""", RegexOption.IGNORE_CASE).containsMatchIn(playlist) ->
            "直播内容不支持下载"
        else -> null
    }
}

internal fun hlsIsMaster(playlist: String): Boolean =
    playlist.contains("#EXT-X-STREAM-INF", ignoreCase = true)

internal fun hlsSegmentLines(playlist: String): List<String> =
    playlist.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }

internal fun segmentLocalName(index: Int, urlLine: String, filePrefix: String = ""): String {
    val path = runCatching { URI(urlLine).path }.getOrNull().orEmpty()
    val ext = path.substringAfterLast('.', "").lowercase().takeIf { it.length in 2..4 && it.all { c -> c.isLetterOrDigit() } }
    return filePrefix + "seg_%04d".format(index) + "." + (ext ?: "ts")
}

internal fun resolveMediaUrl(baseUrl: String, ref: String): String =
    runCatching { URI(baseUrl).resolve(ref.trim()).toString() }.getOrElse { ref.trim() }

internal fun rewriteHlsPlaylist(
    playlist: String,
    localNames: List<String>,
    keyLocalName: String?,
    mapLocalName: String?,
    keyLocalByUri: Map<String, String> = emptyMap(),
    mapLocalByKey: Map<String, String> = emptyMap(),
): String {
    var segIndex = 0
    val uriRe = Regex("""URI\s*=\s*"[^"]+"""", RegexOption.IGNORE_CASE)
    val uriValueRe = Regex("""URI\s*=\s*"([^"]+)"""", RegexOption.IGNORE_CASE)
    val byteRangeAttr = Regex(""",?\s*BYTERANGE\s*=\s*"[^"]*"""", RegexOption.IGNORE_CASE)
    val byteRangeValueRe = Regex("""BYTERANGE\s*=\s*"(\d+)@(\d+)"""", RegexOption.IGNORE_CASE)
    return playlist.lines().joinToString("\n") { line ->
        val t = line.trim()
        when {
            // Byte-range pieces were sliced into standalone local files.
            t.startsWith("#EXT-X-BYTERANGE", ignoreCase = true) -> ""
            t.startsWith("#EXT-X-KEY:") && (keyLocalName != null || keyLocalByUri.isNotEmpty()) -> {
                // Each KEY line points at its own downloaded key (rotation-safe);
                // the single-name fallback covers keyBytes-resolved keys.
                val local = uriValueRe.find(line)?.groupValues?.getOrNull(1)
                    ?.let { keyLocalByUri[it] } ?: keyLocalName
                if (local != null) uriRe.replace(line, "URI=\"$local\"") else line
            }
            t.startsWith("#EXT-X-MAP:") && (mapLocalName != null || mapLocalByKey.isNotEmpty()) -> {
                val uri = uriValueRe.find(line)?.groupValues?.getOrNull(1)
                val range = byteRangeValueRe.find(line)
                    ?.let { "${it.groupValues[2]}-${it.groupValues[1]}" } ?: ""
                val local = uri?.let { mapLocalByKey["$it#$range"] } ?: mapLocalName
                if (local != null) byteRangeAttr.replace(uriRe.replace(line, "URI=\"$local\""), "") else line
            }
            t.isNotEmpty() && !t.startsWith("#") -> localNames.getOrNull(segIndex++) ?: line
            else -> line
        }
    } + if (playlist.endsWith("\n")) "\n" else ""
}

/** One media segment of a playlist, with its optional byte range (start, length). */
internal data class HlsSegmentRef(val uriLine: String, val byteRange: Pair<Long, Long>?)

/**
 * Segment lines paired with any preceding `#EXT-X-BYTERANGE` tag. A range
 * without `@start` continues right after the previous range of the same URI
 * (0 for its first range), per the HLS spec.
 */
internal fun hlsSegmentRefs(playlist: String): List<HlsSegmentRef> {
    val out = ArrayList<HlsSegmentRef>()
    val tagRe = Regex("""#EXT-X-BYTERANGE:\s*(\d+)(?:@(\d+))?""", RegexOption.IGNORE_CASE)
    var pending: Pair<Long, Long>? = null
    val lastEndByUri = HashMap<String, Long>()
    for (raw in playlist.lines()) {
        val line = raw.trim()
        if (line.startsWith("#EXT-X-BYTERANGE", ignoreCase = true)) {
            val m = tagRe.find(line)
            if (m != null) {
                val len = m.groupValues[1].toLongOrNull()
                val start = m.groupValues.getOrNull(2)?.toLongOrNull()
                pending = ((start ?: -1L) to (len ?: 0L))
            }
            continue
        }
        if (line.isEmpty() || line.startsWith("#")) continue
        val range = pending?.let { (start, len) ->
            val realStart = if (start >= 0) start else lastEndByUri[line] ?: 0L
            realStart to len
        }
        if (range != null) lastEndByUri[line] = range.first + range.second
        out += HlsSegmentRef(line, range)
        pending = null
    }
    return out
}

internal suspend fun fetchTextFile(
    client: OkHttpClient,
    url: String,
    headers: Map<String, String>,
): String = withContext(Dispatchers.IO) {
    val req = Request.Builder().url(url)
        .apply { PlayerHttp.safe(headers).forEach { (k, v) -> header(k, v) } }.build()
    val call = client.newCall(req)
    currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
        if (cause is CancellationException) runCatching { call.cancel() }
    }
    call.execute().use { resp ->
        if (!resp.isSuccessful) throw IOException("播放列表 HTTP ${resp.code}")
        PlayerHttp.playlist(resp)
    }
}

/**
 * Downloads exactly [length] bytes starting at [start] of [url] into [outFile].
 * honours a server's 206 answer; when the server ignores Range (200) the extra
 * prefix is skipped and the wanted slice taken, so byte-range playlists work
 * against either kind of origin.
 */
internal suspend fun downloadRangeToFile(
    client: OkHttpClient,
    url: String,
    headers: Map<String, String>,
    outFile: File,
    start: Long,
    length: Long,
): Long = withContext(Dispatchers.IO) {
    if (length <= 0) throw IOException("字节范围无效")
    if (outFile.isFile && outFile.length() == length) return@withContext length
    outFile.parentFile?.mkdirs()
    val req = Request.Builder().url(url)
        .apply {
            safeDownloadHeaders(headers).forEach { (k, v) -> header(k, v) }
            header("Range", "bytes=$start-${start + length - 1}")
        }.build()
    val call = client.newCall(req)
    currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
        if (cause is CancellationException) runCatching { call.cancel() }
    }
    call.execute().use { resp ->
        if (!resp.isSuccessful) throw IOException("下载失败 HTTP ${resp.code}")
        val body = resp.body ?: throw IOException("下载失败：空响应")
        val part = File(outFile.parentFile, outFile.name + ".part")
        var written = 0L
        val buf = ByteArray(256 * 1024)
        body.byteStream().use { input ->
            FileOutputStream(part).use { out ->
                if (resp.code != 206) {
                    var toSkip = start
                    while (toSkip > 0) {
                        val n = input.read(buf, 0, minOf(buf.size.toLong(), toSkip).toInt())
                        if (n < 0) break
                        toSkip -= n
                    }
                }
                var remaining = length
                while (remaining > 0) {
                    currentCoroutineContext().ensureActive()
                    val n = input.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                    if (n < 0) break
                    out.write(buf, 0, n)
                    written += n
                    remaining -= n
                }
                out.flush()
            }
        }
        if (written != length) {
            part.delete()
            throw IOException("下载不完整（$written/$length 字节）")
        }
        if (!part.renameTo(outFile)) {
            outFile.delete()
            if (!part.renameTo(outFile)) throw IOException("保存分片失败")
        }
        written
    }
}

/**
 * Downloads every segment (and the encryption key / init segment when referenced)
 * into [outDir] and writes a rewritten local playlist named [indexName].
 * Already-complete segment files are kept, so a paused task resumes by calling
 * again. [filePrefix] namespaces segment/init/key files when a video playlist
 * and a separate audio playlist share one download folder (a master playlist
 * with an audio rendition). Byte-range pieces are sliced into standalone local
 * files, so the local playlist needs no range support.
 */
internal suspend fun downloadHlsPlaylist(
    client: OkHttpClient,
    playlistText: String,
    baseUrl: String,
    headers: Map<String, String>,
    keyBytes: ByteArray?,
    outDir: File,
    segmentParallelism: Int = DownloadParallelPrefs.DEFAULT_THREADS_PER_EPISODE,
    filePrefix: String = "",
    indexName: String = "index.m3u8",
    onProgress: (segmentsDone: Int, segmentsTotal: Int, bytesDownloaded: Long) -> Unit = { _, _, _ -> },
) {
    hlsUnsupportedReason(playlistText)?.let { throw IOException(it) }
    outDir.mkdirs()
    // Every distinct EXT-X-KEY URI gets its own local file: a source that rotates
    // keys mid-playlist would otherwise leave later segments decrypting against
    // the first key (front plays, later segments stall). A directly resolved
    // keyBytes still covers every KEY line, as before.
    val keyUriRe = Regex("""#EXT-X-KEY:[^\n]*URI\s*=\s*"([^"]+)"""", RegexOption.IGNORE_CASE)
    val keyLocalByUri = LinkedHashMap<String, String>()
    var keyLocalName: String? = null
    if (keyBytes != null && keyBytes.size == 16) {
        File(outDir, filePrefix + "key.bin").writeBytes(keyBytes)
        keyLocalName = filePrefix + "key.bin"
    } else {
        for (m in keyUriRe.findAll(playlistText)) {
            val uri = m.groupValues[1]
            if (uri in keyLocalByUri) continue
            val name = filePrefix + if (keyLocalByUri.isEmpty()) "key.bin" else "key_${keyLocalByUri.size}.bin"
            downloadBytesToFile(client, resolveMediaUrl(baseUrl, uri), headers, File(outDir, name))
            keyLocalByUri[uri] = name
        }
        keyLocalName = keyLocalByUri.values.firstOrNull()
    }
    // Every distinct EXT-X-MAP (init segment) gets its own local file, keyed by
    // URI + byte-range: fMP4 playlists that change init segment mid-stream
    // (discontinuity) must not reuse the first init for later segments.
    val mapLocalByKey = LinkedHashMap<String, String>()
    var mapLocalName: String? = null
    val mapLines = playlistText.lineSequence().map { it.trim() }
        .filter { it.startsWith("#EXT-X-MAP:", ignoreCase = true) }
    for (mapLine in mapLines) {
        val mapUri = Regex("""URI\s*=\s*"([^"]+)"""", RegexOption.IGNORE_CASE)
            .find(mapLine)?.groupValues?.getOrNull(1) ?: continue
        val mapRange = Regex("""BYTERANGE\s*=\s*"(\d+)@(\d+)"""", RegexOption.IGNORE_CASE).find(mapLine)
            ?.let { it.groupValues[2].toLongOrNull() to it.groupValues[1].toLongOrNull() }
            ?.let { (off, len) -> if (off != null && len != null) off to len else null }
        val mapKey = mapUri + "#" + (mapRange?.let { "${it.first}-${it.second}" } ?: "")
        if (mapKey in mapLocalByKey) continue
        val resolvedMap = resolveMediaUrl(baseUrl, mapUri)
        val ext = segmentLocalName(0, resolvedMap).substringAfterLast('.')
        val name = filePrefix + if (mapLocalByKey.isEmpty()) "init.$ext" else "init_${mapLocalByKey.size}.$ext"
        if (mapRange != null) {
            downloadRangeToFile(client, resolvedMap, headers, File(outDir, name), mapRange.first, mapRange.second)
        } else {
            downloadBytesToFile(client, resolvedMap, headers, File(outDir, name))
        }
        mapLocalByKey[mapKey] = name
    }
    mapLocalName = mapLocalByKey.values.firstOrNull()
    val segments = hlsSegmentRefs(playlistText)
    if (segments.isEmpty()) throw IOException("播放列表没有分片")
    val localNames = segments.mapIndexed { i, ref -> segmentLocalName(i, ref.uriLine, filePrefix) }
    // Fetch segments with bounded parallelism (default 16 threads per episode).
    // Segments are independent files and the rewritten playlist keeps index
    // order, so completion order does not matter. Progress is coalesced to at
    // most one store write per 200 ms (plus a final report) so parallel
    // completions cannot spam the task store / notification.
    val gate = Semaphore(DownloadParallelPrefs.clampThreadsPerEpisode(segmentParallelism))
    val doneCount = AtomicInteger(0)
    val totalBytes = AtomicLong(0L)
    val reportLock = Any()
    var lastReportedAt = 0L
    fun maybeReport(done: Int, bytes: Long) {
        synchronized(reportLock) {
            val now = System.currentTimeMillis()
            if (done >= segments.size || now - lastReportedAt >= 200L) {
                lastReportedAt = now
                onProgress(done, segments.size, bytes)
            }
        }
    }
    coroutineScope {
        segments.mapIndexed { i, ref ->
            async(Dispatchers.IO) {
                gate.withPermit {
                    currentCoroutineContext().ensureActive()
                    val target = File(outDir, localNames[i])
                    val resolved = resolveMediaUrl(baseUrl, ref.uriLine)
                    val n = ref.byteRange?.let { (rangeStart, rangeLen) ->
                        downloadRangeToFile(client, resolved, headers, target, rangeStart, rangeLen)
                    } ?: downloadBytesToFile(client, resolved, headers, target)
                    val done = doneCount.incrementAndGet()
                    val bytes = totalBytes.addAndGet(n)
                    maybeReport(done, bytes)
                    n
                }
            }
        }.awaitAll()
    }
    onProgress(segments.size, segments.size, totalBytes.get())
    val written = rewriteHlsPlaylist(playlistText, localNames, keyLocalName, mapLocalName, keyLocalByUri, mapLocalByKey)
    File(outDir, indexName).writeText(written)
    // The rewritten playlist must not reference anything missing on disk: a hole
    // is exactly "front plays, seeking later stalls". Fail the download rather
    // than completing a task that cannot play whole.
    val referenced = LinkedHashSet<String>()
    for (raw in written.lines()) {
        val line = raw.trim()
        when {
            line.isEmpty() -> Unit
            line.startsWith("#EXT-X-KEY:") || line.startsWith("#EXT-X-MAP:") ->
                Regex("""URI\s*=\s*"([^"]+)"""", RegexOption.IGNORE_CASE)
                    .find(line)?.groupValues?.getOrNull(1)?.let { referenced.add(it) }
            !line.startsWith("#") -> referenced.add(line)
        }
    }
    val missing = referenced.firstOrNull { name ->
        val f = File(outDir, name)
        !f.isFile || f.length() == 0L
    }
    if (missing != null) throw IOException("下载不完整：缺少 $missing")
}

// ── Multi-bitrate master playlists (phase 2) ────────────────────────────────────

internal data class HlsVariant(
    val url: String,
    val streamInfLine: String,
    val bandwidth: Long,
    val width: Int,
    val height: Int,
    val name: String?,
    val audioGroup: String?,
)

internal data class HlsAudioRendition(
    val groupId: String,
    val name: String?,
    val uri: String?,
    val isDefault: Boolean,
)

private fun hlsAttr(line: String, key: String): String? {
    Regex(Regex.escape(key) + """\s*=\s*"([^"]*)"""", RegexOption.IGNORE_CASE)
        .find(line)?.let { return it.groupValues[1] }
    return Regex(Regex.escape(key) + """\s*=\s*([^,\s]+)""", RegexOption.IGNORE_CASE)
        .find(line)?.groupValues?.getOrNull(1)
}

internal fun parseHlsVariants(masterText: String, baseUrl: String): List<HlsVariant> {
    val lines = masterText.lines().map { it.trim() }
    val out = ArrayList<HlsVariant>()
    for (i in lines.indices) {
        val line = lines[i]
        if (!line.startsWith("#EXT-X-STREAM-INF", ignoreCase = true)) continue
        val uriLine = lines.drop(i + 1).firstOrNull { it.isNotEmpty() && !it.startsWith("#") } ?: continue
        val res = hlsAttr(line, "RESOLUTION")?.split("x")?.mapNotNull { it.trim().toIntOrNull() }
        out += HlsVariant(
            url = resolveMediaUrl(baseUrl, uriLine),
            streamInfLine = line,
            bandwidth = hlsAttr(line, "BANDWIDTH")?.toLongOrNull()
                ?: hlsAttr(line, "AVERAGE-BANDWIDTH")?.toLongOrNull() ?: 0L,
            width = res?.getOrNull(0) ?: 0,
            height = res?.getOrNull(1) ?: 0,
            name = hlsAttr(line, "NAME"),
            audioGroup = hlsAttr(line, "AUDIO"),
        )
    }
    return out
}

internal fun parseHlsAudioRenditions(masterText: String, baseUrl: String): List<HlsAudioRendition> {
    val out = ArrayList<HlsAudioRendition>()
    for (raw in masterText.lines()) {
        val line = raw.trim()
        if (!line.startsWith("#EXT-X-MEDIA:", ignoreCase = true)) continue
        if (!hlsAttr(line, "TYPE").equals("AUDIO", ignoreCase = true)) continue
        val groupId = hlsAttr(line, "GROUP-ID") ?: continue
        out += HlsAudioRendition(
            groupId = groupId,
            name = hlsAttr(line, "NAME"),
            uri = hlsAttr(line, "URI")?.let { resolveMediaUrl(baseUrl, it) },
            isDefault = hlsAttr(line, "DEFAULT").equals("YES", ignoreCase = true),
        )
    }
    return out
}

/** Target height encoded by a player-preference quality label, or null for 原画/自动/未知. */
internal fun hlsTargetHeight(prefer: String?): Int? {
    val p = prefer?.trim().orEmpty()
    if (p.isEmpty()) return null
    val u = p.uppercase()
    return when {
        "4320" in p || "8K" in u -> 4320
        "2160" in p || "4K" in u -> 2160
        "1440" in p || "2K" in u -> 1440
        "1080" in p -> 1080
        "720" in p -> 720
        "480" in p -> 480
        "360" in p -> 360
        "240" in p -> 240
        else -> Regex("""(\d{3,4})\s*[pP]""").find(p)?.groupValues?.getOrNull(1)
            ?.toIntOrNull()?.takeIf { it in 144..4320 }
    }
}

/**
 * Variant following the player preference: an exact NAME match first, then the
 * variant at the preferred height (exact, else the highest at-or-below it, else
 * the lowest above it), else the highest-bandwidth variant - the same pick the
 * live player makes for a master playlist.
 */
internal fun pickHlsVariant(variants: List<HlsVariant>, preferQuality: String?): HlsVariant? {
    if (variants.isEmpty()) return null
    val prefer = preferQuality?.trim().orEmpty()
    if (prefer.isNotEmpty()) variants.firstOrNull { it.name.equals(prefer, ignoreCase = true) }?.let { return it }
    val byBandwidth = variants.maxWithOrNull(
        compareBy<HlsVariant> { it.bandwidth }.thenBy { it.width.toLong() * it.height }
    ) ?: return null
    val target = hlsTargetHeight(preferQuality) ?: return byBandwidth
    val known = variants.filter { it.height > 0 }
    if (known.isEmpty()) return byBandwidth
    known.filter { it.height == target }.maxByOrNull { it.bandwidth }?.let { return it }
    known.filter { it.height < target }
        .maxWithOrNull(compareBy<HlsVariant> { it.height }.thenBy { it.bandwidth })?.let { return it }
    return known.filter { it.height > target }
        .minWithOrNull(compareBy<HlsVariant> { it.height }.thenByDescending { it.bandwidth })
        ?: byBandwidth
}

private fun rewriteAudioGroup(streamInfLine: String): String {
    val re = Regex("""AUDIO\s*=\s*"[^"]*"""", RegexOption.IGNORE_CASE)
    return if (re.containsMatchIn(streamInfLine)) re.replace(streamInfLine, "AUDIO=\"audio\"")
    else streamInfLine.trimEnd(',') + ",AUDIO=\"audio\""
}

/**
 * Downloads an HLS stream whole: a media playlist directly, or a multi-bitrate
 * master by downloading the preferred variant (and its separate audio
 * rendition when the master declares one) and writing a local master that
 * references only local playlists. Live playlists are rejected by the media
 * download's own guard. [keyBytes] only applies to a direct media playlist;
 * variants fetched from a master carry their own key declarations.
 */
internal suspend fun downloadHlsResolved(
    client: OkHttpClient,
    firstText: String,
    firstUrl: String,
    headers: Map<String, String>,
    keyBytes: ByteArray?,
    outDir: File,
    preferQuality: String?,
    segmentParallelism: Int = DownloadParallelPrefs.DEFAULT_THREADS_PER_EPISODE,
    onProgress: (segmentsDone: Int, segmentsTotal: Int, bytesDownloaded: Long) -> Unit = { _, _, _ -> },
) {
    outDir.mkdirs()
    var text = firstText
    var url = firstUrl
    var hops = 0
    while (hlsIsMaster(text)) {
        if (++hops > 3) throw IOException("多码率主清单层级过深，无法下载")
        val variants = parseHlsVariants(text, url)
        val variant = pickHlsVariant(variants, preferQuality)
            ?: throw IOException("主清单没有可下载的变体")
        val rendition = variant.audioGroup?.let { group ->
            val list = parseHlsAudioRenditions(text, url).filter { it.groupId == group && it.uri != null }
            list.firstOrNull { it.isDefault } ?: list.firstOrNull()
        }
        val variantText = fetchTextFile(client, variant.url, headers)
        if (hlsIsMaster(variantText)) {
            text = variantText
            url = variant.url
            continue
        }
        val audioUri = rendition?.uri
        if (audioUri == null) {
            downloadHlsPlaylist(
                client, variantText, variant.url, headers, null, outDir, segmentParallelism,
                onProgress = onProgress,
            )
        } else {
            var baseDone = 0
            var baseTotal = 0
            var baseBytes = 0L
            var lastDone = 0
            var lastTotal = 0
            var lastBytes = 0L
            val aggregate: (Int, Int, Long) -> Unit = { d, t, b ->
                lastDone = d; lastTotal = t; lastBytes = b
                onProgress(baseDone + d, baseTotal + t, baseBytes + b)
            }
            downloadHlsPlaylist(
                client, variantText, variant.url, headers, null, outDir, segmentParallelism,
                filePrefix = "v", indexName = "video.m3u8", onProgress = aggregate,
            )
            baseDone += lastDone; baseTotal += lastTotal; baseBytes += lastBytes
            lastDone = 0; lastTotal = 0; lastBytes = 0L
            val audioText = fetchTextFile(client, audioUri, headers)
            if (hlsIsMaster(audioText)) throw IOException("含独立音轨的清单暂不支持下载")
            downloadHlsPlaylist(
                client, audioText, audioUri, headers, null, outDir, segmentParallelism,
                filePrefix = "a", indexName = "audio.m3u8", onProgress = aggregate,
            )
            File(outDir, "index.m3u8").writeText(buildString {
                append("#EXTM3U\n#EXT-X-VERSION:6\n")
                append("#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"audio\",NAME=\"音频\",DEFAULT=YES,AUTOSELECT=YES,URI=\"audio.m3u8\"\n")
                append(rewriteAudioGroup(variant.streamInfLine)).append("\nvideo.m3u8\n")
            })
        }
        return
    }
    downloadHlsPlaylist(
        client, text, url, headers, keyBytes, outDir, segmentParallelism,
        onProgress = onProgress,
    )
}

// ── Structured DASH dual-track (phase 2) ────────────────────────────────────────

private fun dashMpdInfo(dash: HGDashInfo): DashMpdInfo {
    fun map(track: HGDashTrack) = DashMpdTrack(
        id = track.id.toString(), url = track.url, backupUrls = track.backupUrls,
        mimeType = track.mimeType, codecs = track.codecs, bandwidth = track.bandwidth,
        width = track.width ?: 0, height = track.height ?: 0, frameRate = track.frameRate,
        initializationRange = track.initializationRange, indexRange = track.indexRange,
    )
    return DashMpdInfo(dash.duration, dash.minBufferTime, map(dash.video), map(dash.audio))
}

/**
 * Downloads both DASH tracks whole into [outDir] (video.mp4 + audio.m4a, each
 * resumed from its .part file) and writes the permanent local index.mpd whose
 * BaseURLs are those local files. No signed remote address is persisted.
 */
internal suspend fun downloadDashTracks(
    client: OkHttpClient,
    dash: HGDashInfo,
    headers: Map<String, String>,
    outDir: File,
    onProgress: (downloaded: Long, total: Long) -> Unit = { _, _ -> },
) {
    outDir.mkdirs()
    val videoOut = File(outDir, "video.mp4")
    val audioOut = File(outDir, "audio.m4a")
    var videoDone = 0L
    var videoTotal = 0L
    var audioDone = 0L
    var audioTotal = 0L
    fun reportCombined() {
        val done = videoDone + audioDone
        val total = (if (videoTotal > 0) videoTotal else videoDone) +
            (if (audioTotal > 0) audioTotal else audioDone)
        onProgress(done, total)
    }
    downloadTrackFile(client, dash.video, headers, videoOut) { d, t ->
        videoDone = d; videoTotal = t; reportCombined()
    }
    videoDone = videoOut.length(); videoTotal = videoDone; reportCombined()
    downloadTrackFile(client, dash.audio, headers, audioOut) { d, t ->
        audioDone = d; audioTotal = t; reportCombined()
    }
    audioDone = audioOut.length(); audioTotal = audioDone
    val mpd = try {
        DashMpd.renderLocalTracks(dashMpdInfo(dash), videoOut.toURI().toString(), audioOut.toURI().toString())
    } catch (e: IllegalArgumentException) {
        throw IOException("DASH 双轨清单生成失败")
    }
    val tmp = File(outDir, "index.mpd.part")
    tmp.writeText(mpd, Charsets.UTF_8)
    val target = File(outDir, "index.mpd")
    if (!tmp.renameTo(target)) {
        target.delete()
        if (!tmp.renameTo(target)) throw IOException("保存 DASH 清单失败")
    }
    target.setLastModified(System.currentTimeMillis())
    reportCombined()
}

private suspend fun downloadTrackFile(
    client: OkHttpClient,
    track: HGDashTrack,
    headers: Map<String, String>,
    outFile: File,
    onProgress: (downloaded: Long, total: Long) -> Unit,
) {
    if (outFile.isFile && outFile.length() > 0) {
        onProgress(outFile.length(), outFile.length())
        return
    }
    outFile.parentFile?.mkdirs()
    val part = File(outFile.parentFile, outFile.name + ".part")
    val candidates = (listOf(track.url) + track.backupUrls).filter { it.isNotBlank() }.distinct()
    if (candidates.isEmpty()) throw IOException("轨道下载地址不可用")
    var lastError: Exception? = null
    var done = false
    for (url in candidates) {
        try {
            downloadDirectFile(client, url, headers, part, onProgress)
            validateMp4Track(part)
            done = true
            break
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            lastError = e
            // A wrong-content part (error page saved as the track) must not be
            // resumed into the next candidate; a network-cut part stays for resume.
            if (e.message?.contains("不是有效的 MP4") == true) runCatching { part.delete() }
        }
    }
    if (!done || !part.isFile || part.length() == 0L) {
        throw IOException("轨道下载失败：${lastError?.message ?: "空文件"}")
    }
    if (!part.renameTo(outFile)) {
        outFile.delete()
        if (!part.renameTo(outFile)) throw IOException("保存轨道文件失败")
    }
    outFile.setLastModified(System.currentTimeMillis())
}

/** The first box of an MP4 track file must be a known ISOBMFF box type. */
private fun validateMp4Track(file: File) {
    val head = ByteArray(8)
    val n = java.io.FileInputStream(file).use { it.read(head) }
    if (n < 8) throw IOException("下载到的轨道不是有效的 MP4 文件")
    val type = String(head, 4, 4, Charsets.US_ASCII)
    if (type !in setOf("ftyp", "styp", "free", "skip", "wide", "mdat", "moov", "pdin", "mfra")) {
        throw IOException("下载到的轨道不是有效的 MP4 文件")
    }
}
