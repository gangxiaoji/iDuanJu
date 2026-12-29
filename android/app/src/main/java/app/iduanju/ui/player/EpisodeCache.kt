package app.iduanju.ui.player

import app.iduanju.IdjApp
import app.iduanju.core.hongguo.HGEpisode
import app.iduanju.core.hongguo.HGResolvedVideo
import app.iduanju.core.hongguo.HGStream
import app.iduanju.core.hongguo.HGStreamKind
import app.iduanju.core.hongguo.HGSubtitle
import app.iduanju.core.plugin.PluginVideo
import app.iduanju.core.tvbox.TVBoxId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * A ready-to-open episode: a decrypted local file, a decrypting stream (`idjcenc://`), a local playlist or a direct
 * address. [kind] null = let the player infer it.
 */
data class Playable(
    val uri: String, val quality: String?, val codec: String, val encrypted: Boolean, val hls: Boolean = false,
    val headers: Map<String, String> = emptyMap(), val note: String? = null,
    val kind: MediaKind? = null, val subtitles: List<HGSubtitle> = emptyList(), val live: Boolean = false,
    /** [kind] came from the response, not from the address. */
    val sniffed: Boolean = false,
    /** May lead into the local network. */
    val lan: Boolean = true,
    /** Strict direct-only media networking is reserved for validated structured DASH manifests. */
    val strictDash: Boolean = false,
    /** Stable, address-free candidate provenance for structured-DASH diagnostics. */
    val dashResolveId: Long? = null,
    val dashStreamIndex: Int? = null,
    val dashVideoRepresentationId: Int? = null,
    val dashAudioRepresentationId: Int? = null,
    val dashVideoWidth: Int? = null,
    val dashVideoHeight: Int? = null,
    /** Source address expiry; 0 means no stated expiry or a durable local item. */
    val expiresAt: Long = 0,
)

/** Plugin timestamps may be Unix seconds or milliseconds. */
internal fun isExpired(expiresAt: Long, now: Long = System.currentTimeMillis()): Boolean {
    if (expiresAt <= 0L) return false
    val expiryMs = if (expiresAt < 1_000_000_000_000L) (expiresAt * 1000L).coerceAtLeast(0L) else expiresAt
    return expiryMs <= now
}

/**
 * Resolving, opening and warming up episodes.
 *
 * - [resolve] keeps the provider's answer for a few minutes (signed addresses expire), so 画质 / 线路 switches and the
 *   next episode start without another round trip;
 * - [open] turns one stream into a [Playable]: ad-stripped local playlist for VOD HLS, decrypt-while-downloading for
 *   CENC, the address itself otherwise;
 * - [warm] prepares the next episode (resolve + first bytes), [preload] downloads an encrypted one completely.
 */
object EpisodeCache {
    private const val RESOLVE_TTL_MS = 3 * 60_000L
    /** CDN signature lifetimes are about two hours; never keep a local MPD longer than that. */
    internal const val DASH_MPD_TTL_MS = 120 * 60_000L
    private const val WARM_BYTES = 1_500_000L
    private const val CENC_WARM_BYTES = 2_000_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private class Stamped<T>(val value: T, val at: Long = System.currentTimeMillis()) {
        fun fresh(ttl: Long) = System.currentTimeMillis() - at < ttl
    }
    private val resolved = ConcurrentHashMap<String, Stamped<HGResolvedVideo>>()
    private class Resolving(val vid: String, val task: Deferred<HGResolvedVideo>)
    private val resolving = ConcurrentHashMap<String, Resolving>()
    private val inflight = ConcurrentHashMap<String, Deferred<Playable>>()
    private val ready = ConcurrentHashMap<String, Stamped<Playable>>()
    /** Decrypted episodes on disk by vid, so a re-watch needs no network at all. */
    private val disk = ConcurrentHashMap<String, File>()
    /** User-downloaded HLS playlists by vid: no TTL, they stay playable offline until
     *  the task is deleted or a playback failure forgets them for a fresh resolve. */
    private val localPlaylists = ConcurrentHashMap<String, Playable>()
    /** Completed user downloads by vid. Permanent like [localPlaylists]: playback-failure
     *  recovery ([forget]) must not evict these, or an offline re-watch is stranded online. */
    private val downloaded = ConcurrentHashMap<String, Playable>()
    @Volatile private var indexed = false
    private val firstFrames = android.util.LruCache<String, android.graphics.Bitmap>(6)
    private val done = MutableSharedFlow<String>(extraBufferCapacity = 8)

    /** vids whose encrypted file is now complete on disk (seek thumbnails can be read from it). */
    val completed: SharedFlow<String> get() = done

    /** Where the app's own playlists and decrypted episodes live. */
    val folder: String by lazy { dir().canonicalPath + File.separator }
    private fun dir(): File = File(IdjApp.instance.cacheDir, "hg-play").apply { mkdirs() }
    /** TVBox ids may be whole addresses: long ones keep a readable head and a hash, so names stay short and distinct. */
    private fun safeName(vid: String) = vid.replace(Regex("[^A-Za-z0-9_-]"), "_").let { if (it.length <= 80) it else it.take(47) + "-" + md5(vid) }
    private fun safePart(s: String?) = s.orEmpty().replace(Regex("[^A-Za-z0-9_-]"), "").take(24).ifEmpty { "q" }
    internal fun md5(s: String): String = java.security.MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    private fun key(ep: HGEpisode) = ep.vid + "|" + (ep.media?.hashCode() ?: 0)

    internal fun usesStructuredDashPipeline(vid: String, stream: HGStream): Boolean =
        PluginVideo.isPlugin(vid) && stream.kind == HGStreamKind.dash && stream.dash != null

    internal fun usesStrictDashNetwork(vid: String, stream: HGStream): Boolean =
        usesStructuredDashPipeline(vid, stream)

    /** Candidate provenance shared by direct playback and prepared/cache opens. */
    internal fun candidateIndexOf(streams: List<HGStream>, selected: HGStream): Int =
        selected.dashCandidateIndex?.takeIf { it >= 0 } ?: streams.indexOfFirst { it.streamId == selected.streamId }

    // ── lookup ──────────────────────────────────────────────────────────────────────────────────────────

    /** Off the main thread, once: what earlier sessions left on disk. */
    fun index() {
        if (indexed) return
        indexed = true
        val now = System.currentTimeMillis()
        dir().listFiles()?.forEach { f ->
            when {
                f.name.endsWith(".part") && now - f.lastModified() > 10 * 60_000L -> f.delete()
                f.name.endsWith(".mp4") && f.length() > 0 -> disk[f.name.substringBefore('.')] = f
                f.name.endsWith(".m3u8") && now - f.lastModified() > 24 * 3600_000L -> f.delete()
                f.name.endsWith(".mpd") && now - f.lastModified() > DASH_MPD_TTL_MS -> f.delete()
            }
        }
    }

    /** Zero-latency lookup: a complete local file, or something opened a moment ago. */
    fun peek(vid: String): Playable? {
        localPlaylists[vid]?.let { p ->
            val f = File(p.uri)
            if (f.isFile && f.length() > 0) return p
            localPlaylists.remove(vid, p)
        }
        downloaded[vid]?.let { p ->
            val f = File(p.uri)
            if (f.isFile && f.length() > 0) return p
            downloaded.remove(vid, p)
        }
        ready[vid]?.let { hit ->
            val p = hit.value
            if (p.uri.startsWith("/") && !p.hls) {
                val file = File(p.uri)
                if (file.length() > 0 && (p.kind != MediaKind.Dash || System.currentTimeMillis() - file.lastModified() < DASH_MPD_TTL_MS)) return p
                if (p.kind == MediaKind.Dash) file.delete()
                ready.remove(vid)
            } else if (p.uri.startsWith("$CENC_SCHEME://")) {
                val id = p.uri.removePrefix("$CENC_SCHEME://")
                val cf = CencStore.get(id)
                when {
                    cf == null || cf.isClosed -> ready.remove(vid)
                    cf.complete && cf.target.length() > 0 -> {
                        val local = Playable(cf.target.absolutePath, p.quality, p.codec, true, subtitles = p.subtitles)
                        ready[vid] = Stamped(local)
                        return local
                    }
                    cf.isFailed || !hit.fresh(RESOLVE_TTL_MS) -> {
                        ready.remove(vid)
                        CencStore.remove(id)
                    }
                    else -> return p
                }
            } else if (hit.fresh(RESOLVE_TTL_MS) && !isExpired(p.expiresAt)) return p else ready.remove(vid)
        }
        val f = disk[safeName(vid)] ?: return null
        if (f.length() <= 0) { disk.remove(safeName(vid)); return null }
        val parts = f.name.removeSuffix(".mp4").split('.')
        return Playable(f.absolutePath, parts.getOrNull(1)?.takeIf { it != "q" }, parts.getOrNull(2).orEmpty(), true)
    }

    /** The streams of an episode that was already resolved and is still valid. */
    fun peekResolved(ep: HGEpisode): HGResolvedVideo? = resolved[key(ep)]
        ?.takeIf { it.fresh(RESOLVE_TTL_MS) && !isExpired(it.value.expiresAt) }?.value

    /** Decoded first video frame, for instant swipe-back and next-episode previews. */
    fun peekFirstFrame(vid: String): android.graphics.Bitmap? = synchronized(firstFrames) { firstFrames.get(vid) }

    /** Extract and cache frame 0 from a local video file off the main thread. */
    fun cacheFirstFrame(vid: String, localPath: String) {
        if (!localPath.startsWith("/")) return
        synchronized(firstFrames) { if (firstFrames.get(vid) != null) return }
        val r = android.media.MediaMetadataRetriever()
        try {
            r.setDataSource(localPath)
            val bmp = if (android.os.Build.VERSION.SDK_INT >= 27) r.getScaledFrameAtTime(0L, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 720, 1280)
                else r.getFrameAtTime(0L, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            if (bmp != null) synchronized(firstFrames) { firstFrames.put(vid, bmp) }
        } catch (_: Throwable) {
        } finally {
            runCatching { r.release() }
        }
    }

    // ── resolve / open ──────────────────────────────────────────────────────────────────────────────────

    fun resolve(ep: HGEpisode, force: Boolean = false): Deferred<HGResolvedVideo> = synchronized(resolving) {
        val k = key(ep)
        if (force) {
            resolved.remove(k)
            resolving.remove(k)?.task?.cancel()
        } else {
            peekResolved(ep)?.let { return@synchronized CompletableDeferred(it) }
        }
        resolving[k]?.task?.takeIf { it.isActive } ?: scope.async(start = CoroutineStart.LAZY) {
            val r = if (TVBoxId.isTVBox(ep.vid)) runInterruptible { app.iduanju.data.Catalog.resolve(ep, force) } else app.iduanju.data.Catalog.resolve(ep, force)
            r.also { if (it.streams.isNotEmpty()) resolved[k] = Stamped(it) }
        }.also { task ->
            val entry = Resolving(ep.vid, task)
            resolving[k] = entry
            task.invokeOnCompletion { resolving.remove(k, entry) }
            task.start()
        }
    }

    /** TVBox resolving occupies the site's one thread or a hidden page: what nobody is going to play any more ends at once. */
    fun abandon(keep: String?) { resolving.values.filter { it.vid != keep && TVBoxId.isTVBox(it.vid) }.forEach { it.task.cancel() } }

    /** [live] streams are always played from their own address: a rewritten playlist would be a snapshot. */
    suspend fun open(vid: String, s: HGStream, live: Boolean = false, forceSniff: Boolean = false, candidateIndex: Int = -1, expiresAt: Long = 0, onStatus: (String) -> Unit = {}): Playable = withContext(Dispatchers.IO) {
        if (s.key.isNotEmpty() && s.kind == HGStreamKind.mp4Cenc) return@withContext openCenc(vid, s)
        if (usesStructuredDashPipeline(vid, s)) {
            return@withContext openDash(vid, s, candidateIndex = candidateIndex, expiresAt = expiresAt)
        }
        var kind = if (forceSniff) null else MediaKinds.guess(s.url, s.format, s.kind)
        val sniffed = kind == null
        if (kind == null) kind = try { runInterruptible { MediaKinds.sniff(s.url, s.headers, s.lan, if (live) 3_000 else 4_000) } } catch (e: CancellationException) { throw e } catch (e: Exception) {
            android.util.Log.i("IDJ", "sniff failed: ${e.javaClass.simpleName}"); MediaKind.Progressive
        }
        if (kind == MediaKind.Hls && !live) {
            onStatus("解析播放列表…")
            localPlaylist(vid, s)?.let { return@withContext it.copy(sniffed = sniffed, expiresAt = expiresAt) }
        }
        Playable(s.url, s.quality, s.codec, false, hls = kind == MediaKind.Hls, headers = s.headers, kind = kind, subtitles = s.subtitles, live = live, sniffed = sniffed, lan = s.lan, expiresAt = expiresAt)
    }

    /** DASH is exposed to Media3 only as a generated local MPD; signed track URLs are never logged. */
    internal fun openDash(
        vid: String,
        s: HGStream,
        outputDirectory: File = dir(),
        candidateIndex: Int = -1,
        expiresAt: Long = 0,
    ): Playable {
        val dash = s.dash ?: throw IllegalArgumentException("DASH 双轨信息不可用")
        val structuredDash = usesStructuredDashPipeline(vid, s)
        val bilibiliDash = structuredDash && PluginVideo.pluginId(vid) == "com.cue.bilibili"
        val resolvedCandidateIndex = s.dashCandidateIndex?.takeIf { it >= 0 } ?: candidateIndex.takeIf { it >= 0 } ?: -1
        fun map(track: app.iduanju.core.hongguo.HGDashTrack) = DashMpdTrack(
            id = track.id.toString(), url = track.url, backupUrls = track.backupUrls,
            mimeType = track.mimeType, codecs = track.codecs, bandwidth = track.bandwidth.toLong(),
            width = track.width ?: 0, height = track.height ?: 0, frameRate = track.frameRate,
            initializationRange = track.initializationRange, indexRange = track.indexRange,
        )
        val manifest = DashMpdInfo(dash.duration, dash.minBufferTime, map(dash.video), map(dash.audio))
        val strictDash = usesStrictDashNetwork(vid, s)
        val stem = safeName(vid) + "-" + md5(dash.video.url + "|" + dash.audio.url).take(12)
        val target = File(outputDirectory, "$stem.mpd")
        val temporary = File(outputDirectory, "$stem.mpd.part")
        temporary.delete()
        var phase = "manifest_render"
        try {
            val mpd = DashMpd.render(manifest)
            phase = "local_file_write"
            temporary.writeText(mpd, Charsets.UTF_8)
            phase = "local_file_finalize"
            if (!temporary.renameTo(target)) throw java.io.IOException("无法保存 DASH 播放清单")
            target.setLastModified(System.currentTimeMillis())
            if (bilibiliDash) {
                val candidate = PlayerDashDiagnostics.candidate(
                    streamIndex = resolvedCandidateIndex,
                    videoRepresentationId = dash.video.id,
                    audioRepresentationId = dash.audio.id,
                    videoWidth = dash.video.width ?: 0,
                    videoHeight = dash.video.height ?: 0,
                )
                PlayerDashDiagnostics.info(PlayerDashDiagnostics.event("mpd_rendered", candidate, null, null, resolveId = s.dashResolveId))
            }
        } catch (e: Exception) {
            temporary.delete()
            target.delete()
            if (bilibiliDash) {
                val candidate = PlayerDashDiagnostics.candidate(
                    streamIndex = resolvedCandidateIndex,
                    videoRepresentationId = dash.video.id,
                    audioRepresentationId = dash.audio.id,
                    videoWidth = dash.video.width ?: 0,
                    videoHeight = dash.video.height ?: 0,
                )
                PlayerDashDiagnostics.warn(
                    PlayerDashDiagnostics.event("mpd_failed", candidate, null, null, resolveId = s.dashResolveId) +
                        " phase=${PlayerDashDiagnostics.phase(phase)}",
                )
            }
            throw e
        }
        return Playable(
            target.absolutePath, s.quality, s.codec, false, headers = s.headers,
            kind = MediaKind.Dash, subtitles = s.subtitles, live = false, lan = s.lan,
            strictDash = strictDash,
            dashResolveId = s.dashResolveId.takeIf { bilibiliDash },
            dashStreamIndex = resolvedCandidateIndex.takeIf { bilibiliDash && it >= 0 },
            dashVideoRepresentationId = dash.video.id.takeIf { bilibiliDash },
            dashAudioRepresentationId = dash.audio.id.takeIf { bilibiliDash },
            dashVideoWidth = dash.video.width.takeIf { bilibiliDash },
            dashVideoHeight = dash.video.height.takeIf { bilibiliDash },
            expiresAt = expiresAt,
        )
    }

    private fun hexToBytes(hex: String): ByteArray? {
        val clean = hex.trim()
        if (clean.length % 2 != 0 || clean.isEmpty()) return null
        return runCatching {
            ByteArray(clean.length / 2) { i -> clean.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
        }.getOrNull()
    }

    /**
     * iOS serves the ad-stripped playlist from its loopback proxy; here it is written to a local file. Null when there
     * is nothing to strip or the playlist must stay as it is (live, separate audio renditions): play the address itself.
     */
    private fun localPlaylist(vid: String, s: HGStream): Playable? {
        val hasInline = !s.hlsManifest.isNullOrBlank()
        val hasHlsKey = s.key.isNotEmpty() && s.kind == HGStreamKind.hls
        if (!hasInline && !hasHlsKey && !app.iduanju.core.hls.HLSAdFilter.enabled) return null
        val headers = PlayerHttp.safe(s.headers)
        val prep = try {
            app.iduanju.core.hls.HLSLocal.prepare(s.url) { u ->
                if (hasInline && u == s.url) {
                    s.hlsManifest!!
                } else {
                    PlayerHttp.quick(s.lan, 5_000).newCall(Request.Builder().url(u).apply { headers.forEach { (k, v) -> header(k, v) } }.build()).execute().use { resp ->
                        if (!resp.isSuccessful) throw java.io.IOException("播放列表 HTTP ${resp.code}")
                        PlayerHttp.playlist(resp)
                    }
                }
            }
        } catch (e: Exception) { android.util.Log.i("IDJ", "playlist prepare failed: ${e.message}"); return null }
        var text = prep.text
        if (app.iduanju.core.hls.HLSLocal.hasSeparateRenditions(text) || !text.trimStart('﻿').startsWith("#EXTM3U")) return null
        if (!hasInline && "#EXT-X-ENDLIST" !in text && "#EXT-X-PLAYLIST-TYPE:VOD" !in text) return null
        val keyBytes = if (hasHlsKey) hexToBytes(s.key)?.takeIf { it.size == 16 } else null
        if (keyBytes != null) {
            val kf = File(dir(), safeName(vid) + "-" + md5(s.url).take(8) + ".key")
            kf.writeBytes(keyBytes)
            val keyUri = android.net.Uri.fromFile(kf).toString()
            text = text.lines().joinToString("\n") { line ->
                if (line.trim().uppercase().startsWith("#EXT-X-KEY:")) {
                    line.replace(Regex("""URI\s*=\s*"[^"]+"""", RegexOption.IGNORE_CASE), """URI="$keyUri"""")
                } else line
            }
        }
        val f = File(dir(), safeName(vid) + "-" + md5(s.url).take(8) + ".m3u8")
        f.writeText(text)
        val note = if (prep.removed > 0) "已去广告 ${prep.removed} 段 · ${prep.removedSeconds.toInt()}s" else null
        return Playable(f.absolutePath, s.quality, s.codec, false, hls = true, headers = s.headers, note = note, kind = MediaKind.Hls, subtitles = s.subtitles, lan = s.lan)
    }

    private fun openCenc(vid: String, s: HGStream): Playable {
        val f = File(dir(), "${safeName(vid)}.${safePart(s.quality)}.${safePart(s.codec)}.mp4")
        if (f.length() > 0) return Playable(f.absolutePath, s.quality, s.codec, true, subtitles = s.subtitles)
        val id = md5(f.name)
        val urls = listOfNotNull(s.url, s.backupURL?.takeIf { it.isNotBlank() && it != s.url })
        CencStore.open(id, urls) {
            CencFile(id, urls, mapOf("User-Agent" to "com.phoenix.read/73932"), s.key, f) { file ->
                disk[safeName(vid)] = file
                ready[vid] = Stamped(Playable(file.absolutePath, s.quality, s.codec, true, subtitles = s.subtitles))
                trim(file)
                scope.launch { cacheFirstFrame(vid, file.absolutePath) }
                done.tryEmit(vid)
            }
        }
        return Playable("$CENC_SCHEME://$id", s.quality, s.codec, true, kind = MediaKind.Progressive, subtitles = s.subtitles)
    }

    /** Remembers what the player opened, so coming back to the episode is instant. */
    fun remember(vid: String, p: Playable) { if (!p.live) ready[vid] = Stamped(p) }

    /** A finished user download joins the lookup: downloaded episodes play with no
     *  network and no re-resolve. Clear mp4s stay out of [disk] (that map's fallback
     *  is built for decrypted CENC files); only encrypted ones register there.
     *  Downloaded DASH manifests register with the playlists: they are permanent
     *  local files, so the short cache-MPD lifetime in [peek] must not expire them. */
    fun registerLocalDownload(vid: String, p: Playable) {
        if (p.live) return
        downloaded[vid] = p
        if (p.hls || p.kind == MediaKind.Dash) {
            localPlaylists[vid] = p
            ready[vid] = Stamped(p)
        } else {
            ready[vid] = Stamped(p)
            if (p.encrypted && p.uri.startsWith("/")) disk[safeName(vid)] = File(p.uri)
        }
    }
    /** The completed-download registration for [vid], whatever the preferred-quality label:
     *  the file the user downloaded is what plays offline. Self-evicts when the file is gone
     *  (task deleted elsewhere, storage cleaned). No TTL: a downloaded manifest never expires. */
    fun peekDownloaded(vid: String): Playable? {
        val p = downloaded[vid] ?: return null
        val f = File(p.uri)
        if (f.isFile && f.length() > 0) return p
        downloaded.remove(vid, p)
        return null
    }

    /** True when [p] is the completed-download registration for [vid]. */
    fun isDownloaded(vid: String, p: Playable): Boolean = downloaded[vid]?.uri == p.uri

    /** Zero-latency player lookup for [vid]. A completed download hits even when its quality
     *  label differs from the series preference (the label froze at download time; the
     *  preference may have moved since, or the download took a fallback stream), while a
     *  transient remote cache entry still has to match the preference. */
    fun quickHit(vid: String, prefer: String?): Playable? =
        peek(vid)?.takeIf { prefer == null || it.quality == prefer || isDownloaded(vid, it) }

    /** A deleted download task leaves the lookup at once; its files go with the task. */
    fun unregisterDownload(vid: String) {
        downloaded.remove(vid)
        localPlaylists.remove(vid)
        ready.remove(vid)
        disk.remove(safeName(vid))
    }

    fun forget(ep: HGEpisode) {
        // Deliberately NOT downloaded[ep.vid]: a completed download stays payable offline
        // after a failed refresh. A genuinely broken local file is bounded by the caller's
        // one-shot refresh guard (it falls through to failover/fail), not by eviction here.
        localPlaylists.remove(ep.vid)
        val prev = ready.remove(ep.vid)?.value
        if (prev != null && prev.uri.startsWith("$CENC_SCHEME://")) {
            CencStore.remove(prev.uri.removePrefix("$CENC_SCHEME://"))
        }
        resolved.remove(key(ep))
        synchronized(inflight) { inflight.remove(ep.vid)?.cancel() }
        synchronized(resolving) { resolving.remove(key(ep))?.task?.cancel() }
    }

    /** A cached file that does not play: download it again next time. */
    fun discard(ep: HGEpisode, path: String) {
        forget(ep)
        disk.remove(safeName(ep.vid))
        scope.launch { runCatching { File(path).takeIf { it.parentFile == dir() }?.delete() } }
    }

    // ── warm-up ─────────────────────────────────────────────────────────────────────────────────────────

    /** Resolve + best stream + open, shared by everyone asking for the same episode. */
    fun get(ep: HGEpisode, prefer: String? = null): Deferred<Playable> = synchronized(inflight) {
        quickHit(ep.vid, prefer)?.let { return@synchronized CompletableDeferred(it) }
        inflight[ep.vid]?.takeIf { it.isActive } ?: scope.async(start = CoroutineStart.LAZY) {
            val r = resolve(ep).await()
            val s = DecoderCaps.pick(r.streams, prefer) ?: throw Exception(r.err ?: "无可用流")
            open(ep.vid, s, candidateIndex = candidateIndexOf(r.streams, s), expiresAt = r.expiresAt).also { p ->
                remember(ep.vid, p)
                if (p.uri.startsWith("$CENC_SCHEME://")) CencStore.get(p.uri.removePrefix("$CENC_SCHEME://"))?.prefetch(CENC_WARM_BYTES)
                else if (p.uri.startsWith("/") && !p.hls) scope.launch { cacheFirstFrame(ep.vid, p.uri) }
            }
        }.also { task ->
            inflight[ep.vid] = task
            task.invokeOnCompletion { inflight.remove(ep.vid, task) }
            task.start()
        }
    }

    /** Next-episode warm-up: resolved, opened, and its first bytes local. Cancelling stops the byte prefetch. */
    suspend fun warm(ep: HGEpisode, prefer: String? = null) {
        val p = try { get(ep, prefer).await() } catch (e: CancellationException) { throw e } catch (e: Exception) { return }
        val ctx = IdjApp.instance
        when {
            p.live || p.uri.startsWith("$CENC_SCHEME://") -> Unit
            p.hls && p.uri.startsWith("/") -> firstSegments(p.uri).forEach { MediaHeadCache.warm(ctx, it, p.headers, 0L) }
            p.kind == MediaKind.Progressive -> MediaHeadCache.warm(ctx, p.uri, p.headers, WARM_BYTES)
        }
    }

    /** [warm], then the whole file for encrypted episodes (short dramas are small; the swipe preview needs a frame). */
    suspend fun preload(ep: HGEpisode, prefer: String? = null) {
        warm(ep, prefer)
        val p = peek(ep.vid) ?: return
        if (p.uri.startsWith("$CENC_SCHEME://")) CencStore.get(p.uri.removePrefix("$CENC_SCHEME://"))?.prefetch(Long.MAX_VALUE)
    }

    /** init segment + the first media segment of a local playlist. */
    private fun firstSegments(path: String): List<String> = runCatching {
        val out = ArrayList<String>(3)
        File(path).useLines { lines ->
            for (l in lines) {
                val t = l.trim()
                if (t.startsWith("#EXT-X-MAP:") || t.startsWith("#EXT-X-KEY:")) Regex("URI=\"([^\"]+)\"").find(t)?.let { out.add(it.groupValues[1]) }
                else if (t.startsWith("#EXT-X-BYTERANGE")) return@useLines
                else if (t.isNotEmpty() && !t.startsWith("#")) { out.add(t); return@useLines }
            }
        }
        out.filter { it.startsWith("http", true) }
    }.getOrDefault(emptyList())

    /** Preserve the file returned to the player even when it alone exceeds the budget. */
    private fun trim(keep: File) {
        val files = dir().listFiles()?.filter { it != keep && !it.name.endsWith(".part") }?.sortedBy { it.lastModified() } ?: return
        var total = files.sumOf { it.length() } + keep.length()
        val budget = IdjApp.instance.settings.playbackCacheMB.toLong() shl 20
        for (f in files) {
            if (total < budget) break
            total -= f.length()
            if (f.delete()) disk.remove(f.name.substringBefore('.'), f)
        }
    }
}
