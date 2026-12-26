package app.iduanju.ui.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.iduanju.core.hongguo.HGEpisode
import app.iduanju.core.hongguo.HGStream
import app.iduanju.core.hongguo.HGStreamKind
import app.iduanju.IdjApp
import app.iduanju.data.DownloadParallelPrefs
import app.iduanju.data.HomeFolderPlaybackOrigin
import app.iduanju.data.VideoDownloadState
import app.iduanju.data.VideoDownloadStore
import app.iduanju.data.VideoDownloadTask
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/** Offline video downloads, phase 1: app-private folder, raw streams kept as-is
 *  (direct mp4 / decrypted CENC mp4 / HLS folder with a local playlist), up to the
 *  configured number of episodes at once under a dataSync foreground service
 *  (default 5; HLS segments fetch with the configured per-episode thread count,
 *  default 16 - direct/CENC episodes stay single-stream each). DASH and live are rejected at
 *  create time. Signed addresses are re-resolved per run; only episode identity
 *  (sid/vid/ep/page/media) is persisted. */
object VideoDownloads {
    // Parallel engine (1.1.6): episode concurrency is decided by
    // DownloadParallelPrefs / the settings value, not by serialising the scope.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = ConcurrentHashMap<String, Job>()
    private val cencFiles = ConcurrentHashMap<String, CencFile>()

    fun downloadsDir(ctx: Context): File = File(ctx.filesDir, "downloads").apply { mkdirs() }

    private fun md5(s: String): String =
        java.security.MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    private fun safeName(vid: String): String =
        vid.replace(Regex("[^A-Za-z0-9_-]"), "_").let { if (it.length <= 80) it else it.take(47) + "-" + md5(vid) }
    private fun safePart(s: String?): String =
        s.orEmpty().replace(Regex("[^A-Za-z0-9_-]"), "").take(24).ifEmpty { "q" }

    fun relPathFor(vid: String, quality: String?, codec: String, kind: HGStreamKind): String {
        val stem = "${safeName(vid)}.${safePart(quality)}.${safePart(codec)}"
        return if (kind == HGStreamKind.hls) "$stem.hls" else "$stem.mp4"
    }

    /** Resolve every selected episode, keep the playable non-DASH ones queued. Returns the user-facing result. */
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
                if (picked.kind == HGStreamKind.dash) { dashRejected++; continue }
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
        if (dashRejected > 0) parts += "$dashRejected 集是 DASH 双轨格式，一期暂不支持下载"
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
        if (t != null) scope.launch { deleteFiles(ctx, t) }
    }

    /** Whole-series delete: stop this series' tasks, then remove its records and files.
     *  Playback history and other series are untouched. Mirrors single [delete] exactly. */
    fun deleteSeries(ctx: Context, ids: Collection<String>) {
        if (ids.isEmpty()) return
        val targets = ids.mapNotNull { VideoDownloadStore.task(it) }
        if (targets.isEmpty()) return
        targets.forEach { t ->
            jobs[t.id]?.cancel()
            cencFiles.remove(t.id)?.let { runCatching { it.shutdown() } }
        }
        VideoDownloadStore.removeAll(targets.map { it.id })
        scope.launch { targets.forEach { deleteFiles(ctx, it) } }
    }

    private fun deleteFiles(ctx: Context, task: VideoDownloadTask) {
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
    }

    private fun playableFor(task: VideoDownloadTask, root: File): Playable? = when (task.kind) {
        HGStreamKind.hls.name -> File(root, "index.m3u8").takeIf { it.isFile && it.length() > 0 }?.let { idx ->
            Playable(idx.absolutePath, task.quality, task.codec, false, hls = true, kind = MediaKind.Hls)
        }
        HGStreamKind.mp4Cenc.name -> root.takeIf { it.isFile && it.length() > 0 }?.let { f ->
            Playable(f.absolutePath, task.quality, task.codec, true, kind = MediaKind.Progressive)
        }
        else -> root.takeIf { it.isFile && it.length() > 0 }?.let { f ->
            Playable(f.absolutePath, task.quality, task.codec, false, kind = MediaKind.Progressive)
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
            if (picked.kind == HGStreamKind.dash)
                throw IOException("该集是 DASH 双轨格式，一期暂不支持下载")
            if (picked.kind.name != cur.kind)
                throw IOException("片源格式已变化，请删除该任务重新下载")
            val root = File(downloadsDir(ctx), cur.relPath)
            when (picked.kind) {
                HGStreamKind.mp4Clear -> downloadDirectTask(ctx, cur, picked, report)
                HGStreamKind.mp4Cenc -> downloadCencTask(ctx, cur, picked, report)
                HGStreamKind.hls -> downloadHlsTask(ctx, cur, picked, report, threadsPerEpisode())
                HGStreamKind.dash -> throw IOException("该集是 DASH 双轨格式，一期暂不支持下载")
            }
            val probe = if (cur.kind == HGStreamKind.hls.name) File(root, "index.m3u8") else root
            if (!probe.exists() || probe.length() == 0L) throw IOException("下载文件为空")
            val done = VideoDownloadStore.update(cur.id) {
                it.copy(
                    state = VideoDownloadState.COMPLETED, error = "",
                    downloaded = if (it.kind == HGStreamKind.hls.name) it.downloaded else probe.length(),
                    total = if (it.kind == HGStreamKind.hls.name) it.total else probe.length(),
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
        downloadHlsPlaylist(
            client = client, playlistText = playlist, baseUrl = stream.url,
            headers = stream.headers, keyBytes = decodeHex16(stream.key), outDir = outDir,
            segmentParallelism = threadsPerEpisode,
        ) { doneSegs, totalSegs, totalBytes ->
            bytes = totalBytes
            report(task.copy(downloaded = totalBytes, segmentsDone = doneSegs, segmentsTotal = totalSegs))
        }
        if (bytes == 0L) report(task.copy(downloaded = 0L))
    }

    private suspend fun fetchPlaylist(client: OkHttpClient, stream: HGStream): String =
        withContext(Dispatchers.IO) {
            val req = Request.Builder().url(stream.url)
                .apply { PlayerHttp.safe(stream.headers).forEach { (k, v) -> header(k, v) } }.build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("播放列表 HTTP ${resp.code}")
                PlayerHttp.playlist(resp)
            }
        }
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

/** Why this playlist cannot be downloaded whole in phase 1, or null when it can. */
internal fun hlsUnsupportedReason(playlist: String): String? = when {
    "#EXT-X-STREAM-INF" in playlist -> "这是多码率主清单，一期不支持离线下载"
    Regex("#EXT-X-MEDIA:[^\n]*TYPE=AUDIO").containsMatchIn(playlist) ->
        "含独立音轨的清单一期不支持离线下载"
    "#EXT-X-BYTERANGE" in playlist -> "分片使用字节范围，一期不支持离线下载"
    !playlist.trimStart('﻿').startsWith("#EXTM3U") -> "不是有效的 HLS 播放列表"
    else -> null
}

internal fun hlsSegmentLines(playlist: String): List<String> =
    playlist.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }

internal fun segmentLocalName(index: Int, urlLine: String): String {
    val path = runCatching { URI(urlLine).path }.getOrNull().orEmpty()
    val ext = path.substringAfterLast('.', "").lowercase().takeIf { it.length in 2..4 && it.all { c -> c.isLetterOrDigit() } }
    return "seg_%04d".format(index) + "." + (ext ?: "ts")
}

internal fun resolveMediaUrl(baseUrl: String, ref: String): String =
    runCatching { URI(baseUrl).resolve(ref.trim()).toString() }.getOrElse { ref.trim() }

internal fun rewriteHlsPlaylist(
    playlist: String,
    localNames: List<String>,
    keyLocalName: String?,
    mapLocalName: String?,
): String {
    var segIndex = 0
    val uriRe = Regex("""URI\s*=\s*"[^"]+"""", RegexOption.IGNORE_CASE)
    return playlist.lines().joinToString("\n") { line ->
        val t = line.trim()
        when {
            t.startsWith("#EXT-X-KEY:") && keyLocalName != null ->
                uriRe.replace(line, "URI=\"$keyLocalName\"")
            t.startsWith("#EXT-X-MAP:") && mapLocalName != null ->
                uriRe.replace(line, "URI=\"$mapLocalName\"")
            t.isNotEmpty() && !t.startsWith("#") -> localNames.getOrNull(segIndex++) ?: line
            else -> line
        }
    } + if (playlist.endsWith("\n")) "\n" else ""
}

/**
 * Downloads every segment (and the encryption key / init segment when referenced)
 * into [outDir] and writes a rewritten local `index.m3u8`. Already-complete
 * segment files are kept, so a paused task resumes by calling again.
 */
internal suspend fun downloadHlsPlaylist(
    client: OkHttpClient,
    playlistText: String,
    baseUrl: String,
    headers: Map<String, String>,
    keyBytes: ByteArray?,
    outDir: File,
    segmentParallelism: Int = DownloadParallelPrefs.DEFAULT_THREADS_PER_EPISODE,
    onProgress: (segmentsDone: Int, segmentsTotal: Int, bytesDownloaded: Long) -> Unit = { _, _, _ -> },
) {
    hlsUnsupportedReason(playlistText)?.let { throw IOException(it) }
    outDir.mkdirs()
    val keyUri = Regex("""#EXT-X-KEY:[^\n]*URI\s*=\s*"([^"]+)"""", RegexOption.IGNORE_CASE)
        .find(playlistText)?.groupValues?.getOrNull(1)
    var keyLocalName: String? = null
    if (keyBytes != null && keyBytes.size == 16) {
        File(outDir, "key.bin").writeBytes(keyBytes)
        keyLocalName = "key.bin"
    } else if (keyUri != null) {
        downloadBytesToFile(client, resolveMediaUrl(baseUrl, keyUri), headers, File(outDir, "key.bin"))
        keyLocalName = "key.bin"
    }
    val mapUri = Regex("""#EXT-X-MAP:[^\n]*URI\s*=\s*"([^"]+)"""", RegexOption.IGNORE_CASE)
        .find(playlistText)?.groupValues?.getOrNull(1)
    var mapLocalName: String? = null
    if (mapUri != null) {
        val name = "init." + (segmentLocalName(0, resolveMediaUrl(baseUrl, mapUri)).substringAfterLast('.'))
        downloadBytesToFile(client, resolveMediaUrl(baseUrl, mapUri), headers, File(outDir, name))
        mapLocalName = name
    }
    val segments = hlsSegmentLines(playlistText)
    if (segments.isEmpty()) throw IOException("播放列表没有分片")
    val localNames = segments.mapIndexed { i, line -> segmentLocalName(i, line) }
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
        segments.mapIndexed { i, line ->
            async(Dispatchers.IO) {
                gate.withPermit {
                    currentCoroutineContext().ensureActive()
                    val target = File(outDir, localNames[i])
                    val n = downloadBytesToFile(client, resolveMediaUrl(baseUrl, line), headers, target)
                    val done = doneCount.incrementAndGet()
                    val bytes = totalBytes.addAndGet(n)
                    maybeReport(done, bytes)
                    n
                }
            }
        }.awaitAll()
    }
    onProgress(segments.size, segments.size, totalBytes.get())
    File(outDir, "index.m3u8").writeText(rewriteHlsPlaylist(playlistText, localNames, keyLocalName, mapLocalName))
}
