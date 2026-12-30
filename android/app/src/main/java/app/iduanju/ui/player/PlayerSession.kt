@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package app.iduanju.ui.player

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import app.iduanju.BuildConfig
import app.iduanju.IdjApp
import app.iduanju.core.hongguo.HGEpisode
import app.iduanju.core.hongguo.HGPlayLine
import app.iduanju.core.hongguo.HGSeriesDetail
import app.iduanju.core.hongguo.HGStream
import app.iduanju.core.tvbox.Programme
import app.iduanju.data.HomeFolder
import app.iduanju.data.LibraryStore
import app.iduanju.data.WatchProgress
import app.iduanju.data.HomeFolderPlaybackOrigin
import app.iduanju.data.withHomeFolderOrigin
import app.iduanju.ui.home.HomeAdultAccess
import app.iduanju.ui.home.misattributedOrdinaryHistoryFolderIds
import app.iduanju.ui.home.playbackOriginForHistoryWrite
import app.iduanju.ui.home.progressForHomeFolder
import app.iduanju.ui.UiEvidence
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext

/** The exact persistence path used by PlayerSession.recordProgress and integration tests. */
internal fun persistPlaybackProgress(
    library: LibraryStore,
    progress: WatchProgress,
    origin: HomeFolderPlaybackOrigin?,
    adultUnlocked: Boolean,
    folders: List<HomeFolder>? = null,
): Boolean {
    if (origin?.adult == true && !adultUnlocked) return false
    var resolved = progress.withHomeFolderOrigin(origin)
    if (resolved.homeGroupId.isBlank()) {
        // History-entry rewatch reaches the player without an explicit origin, and
        // sid-based folder resolution can fail for legacy/unconfirmed sources. Fall
        // back to the stored row's own attribution so the rewrite does not turn a
        // folder-owned record into an unassigned one (which would survive the folder
        // being hidden again). Adult partitions are only consulted while unlocked;
        // a stored adult attribution still drops the write while locked.
        val sid = LibraryStore.normalizePortableSid(resolved.seriesId)
        val existing = if (adultUnlocked) {
            // Prefer an adult-partition row over an ordinary duplicate of the same
            // sid: the adult attribution is the record's real owner, and erring
            // toward it keeps the locked gate hiding the record.
            val candidates = library.exportHistoryWithAdults()
                .filter { LibraryStore.normalizePortableSid(it.seriesId) == sid && it.homeGroupId.isNotBlank() }
            candidates.firstOrNull { it.homeGroupAdult } ?: candidates.firstOrNull()
        } else {
            library.progress(sid)
                ?: library.history.firstOrNull { LibraryStore.normalizePortableSid(it.seriesId) == sid }
        }
        if (existing?.homeGroupId?.isNotBlank() == true) {
            if (existing.homeGroupAdult && !adultUnlocked) return false
            resolved = resolved.copy(homeGroupId = existing.homeGroupId, homeGroupAdult = existing.homeGroupAdult)
        }
    }
    if (resolved.homeGroupAdult && resolved.homeGroupId.isNotBlank() && !adultUnlocked) return false
    library.record(resolved)
    if (resolved.homeGroupAdult && resolved.homeGroupId.isNotBlank() && folders != null) {
        // Clear any ordinary-history duplicate of this sid that an earlier
        // misattributed rewrite attributed to a folder not owning this source;
        // it would otherwise survive the adult gate locking and stay visible.
        // Rows attributed to folders that do own the source are legitimate
        // parallel watches and stay untouched.
        val misattributed = misattributedOrdinaryHistoryFolderIds(folders, resolved.seriesId) -
            resolved.homeGroupId
        if (misattributed.isNotEmpty()) {
            library.removeOrdinaryHistoryRowsForFolders(resolved.seriesId, misattributed)
        }
    }
    return true
}

/**
 * Whether playback should (re)start when the screen comes to the foreground.
 *
 * A fresh episode load records playback intent even when the stream resolves before the screen is
 * RESUMED (the cached-episode path), so PlayerSession.syncPlayingState can start it once the
 * screen is actually in the foreground. A manual pause, a background pause, a music takeover or a
 * sleep-timer pause clears the intent, so returning to the screen never resurrects a stopped player.
 */
internal object AutoplayIntent {
    fun shouldPlayOnResume(intent: Boolean, mediaReady: Boolean, inForeground: Boolean): Boolean =
        intent && mediaReady && inForeground

    /**
     * Whether a freshly prepared episode starts playing immediately. With
     * background play enabled the screen being covered must not strand the
     * next episode prepared-but-paused: auto-advance is the whole point of
     * listening with the screen off. Without background play each load waits
     * for the foreground resume path (shouldPlayOnResume).
     */
    fun shouldPlayNow(inForeground: Boolean, backgroundPlay: Boolean): Boolean =
        inForeground || backgroundPlay
}

/**
 * 开播时选哪条线：显式 startLineId（电视端选集器选中的线、详情页已恢复好的请求线）优先，
 * 其次上次记住的 preferredLine（手动点选或自动切线成功后写入），都没有时第一条；
 * 电视端两者都对不上则落到第一条有集内容的线，手机端直接第一条。
 * 纯函数：线 id 列表 + 每条线是否有集 + 两个候选 id → 下标。
 */
internal object StartLinePlanner {
    fun chooseIndex(
        lines: List<Pair<String, Boolean>>,
        startLineId: String?,
        preferredLineId: String?,
        tvFallback: Boolean,
    ): Int {
        val found = sequenceOf(startLineId, preferredLineId).filterNotNull()
            .map { id -> lines.indexOfFirst { it.first == id && it.second } }
            .firstOrNull { it >= 0 }
        if (found != null) return found
        if (tvFallback) {
            val first = lines.indexOfFirst { it.second }
            if (first >= 0) return first
        }
        return 0
    }
}

/**
 * 纯自动切换计划：当前流失败后先试同线未试过且能播的流，再试下一条未试过且有本集的线，
 * 都没有（或本集自动切换次数已用完）就停（None = 走失败态）。
 * PlayerSession.failover 只按这个结果落状态：切流同步选中态并记住画质，切线同步当前线并记住线路。
 */
/**
 * Pure stall accounting for the VOD buffering watchdog.
 *
 * Two independent clocks, both advanced by tick milliseconds:
 * - no-progress: bufferedPosition stopped advancing (the original 15s rule);
 * - playhead-stuck: the playhead did not advance for 30s while playback was
 *   wanted. A trickle feed keeps nudging bufferedPosition forward and used
 *   to reset the first clock forever, leaving a frozen frame that never
 *   recovered; the second clock bounds that case.
 *
 * Ticks while the user has paused (playWhenReady == false) or the user just
 * seeked (seek hold active) reset both clocks instead of counting: neither
 * is a stall the watchdog may act on.
 */
internal class StallProgressTracker(
    private val noProgressLimitMs: Long = 15_000L,
    private val playheadStuckLimitMs: Long = 30_000L,
    private val progressEpsilonMs: Long = 1_500L,
) {
    private var seeded = false
    private var lastBufferedMs = 0L
    private var lastPositionMs = 0L
    private var noProgressMs = 0L
    private var playheadStuckMs = 0L

    /** Returns true once the stall is long enough to trigger recovery. */
    fun tick(
        bufferedMs: Long,
        positionMs: Long,
        playWhenReady: Boolean,
        seekHoldActive: Boolean,
        dtMs: Long = 1_000L,
    ): Boolean {
        if (!seeded || !playWhenReady || seekHoldActive) {
            seeded = true
            lastBufferedMs = bufferedMs
            lastPositionMs = positionMs
            noProgressMs = 0L
            playheadStuckMs = 0L
            return false
        }
        if (positionMs > lastPositionMs + progressEpsilonMs) {
            lastPositionMs = positionMs
            lastBufferedMs = bufferedMs
            noProgressMs = 0L
            playheadStuckMs = 0L
            return false
        }
        if (bufferedMs > lastBufferedMs + progressEpsilonMs) {
            lastBufferedMs = bufferedMs
            noProgressMs = 0L
        } else {
            noProgressMs += dtMs
        }
        playheadStuckMs += dtMs
        return noProgressMs >= noProgressLimitMs || playheadStuckMs >= playheadStuckLimitMs
    }
}

internal object FailoverPlanner {
    sealed interface Next {
        data class Stream(val index: Int) : Next
        data class Line(val index: Int) : Next
        object None : Next
    }

    fun next(
        autoSwitches: Int,
        maxAutoSwitches: Int,
        streamKeys: List<String>,
        triedStreamKeys: Set<String>,
        canPlay: List<Boolean>,
        currentLine: Int,
        triedLines: Set<Int>,
        lineHasEpisode: List<Boolean>,
    ): Next {
        if (autoSwitches >= maxAutoSwitches) return Next.None
        val untried = streamKeys.indices.filter { streamKeys[it] !in triedStreamKeys }
        val stream = untried.firstOrNull { canPlay.getOrElse(it) { false } } ?: untried.firstOrNull()
        if (stream != null) return Next.Stream(stream)
        val allTriedLines = triedLines + currentLine
        val line = lineHasEpisode.indices.firstOrNull { it !in allTriedLines && lineHasEpisode[it] }
        return if (line != null) Next.Line(line) else Next.None
    }
}

/** A resolved video queue whose owner manages chapter loading and the player lifetime. */
class VideoQueueSession(val player: ExoPlayer, val detail: HGSeriesDetail, val index: Int,
    val loading: Boolean, val failure: String?, val select: (Int) -> Unit)

/** High-frequency playback state. Read it in lambdas / draw blocks only, never in a screen's composition. */
@Stable
class PlaybackClock {
    var pos by mutableLongStateOf(0L)
        internal set
    var dur by mutableLongStateOf(0L)
        internal set
    var buffered by mutableLongStateOf(0L)
        internal set

    private var seekHoldTargetMs: Long = -1L
    private var seekHoldSoftUntilMs: Long = 0L
    private var seekHoldHardUntilMs: Long = 0L

    internal fun activeSeekTargetMs(nowMs: Long = android.os.SystemClock.elapsedRealtime()): Long? =
        if (seekHoldTargetMs >= 0L && nowMs < seekHoldHardUntilMs) seekHoldTargetMs else null

    internal fun beginSeekHold(
        targetMs: Long,
        nowMs: Long = android.os.SystemClock.elapsedRealtime(),
        softWindowMs: Long = 3_000L,
        hardWindowMs: Long = 10_000L,
    ) {
        val clamped = targetMs.coerceAtLeast(0L)
        seekHoldTargetMs = clamped
        seekHoldSoftUntilMs = nowMs + softWindowMs
        seekHoldHardUntilMs = nowMs + hardWindowMs
        pos = clamped
    }

    internal fun clearSeekHold() {
        seekHoldTargetMs = -1L
        seekHoldSoftUntilMs = 0L
        seekHoldHardUntilMs = 0L
    }

    /**
     * Applies a player clock sample without snapping the scrubber back to 0 during long-video seeks:
     * - keeps the seek target while buffering/seeking until the engine settles near the target (or hard timeout);
     * - preserves a previously known positive duration when ExoPlayer transiently reports `C.TIME_UNSET` (`<= 0`).
     */
    internal fun updateFromPlayer(
        rawPosMs: Long,
        rawDurMs: Long,
        rawBufferedMs: Long,
        live: Boolean,
        buffering: Boolean,
        nowMs: Long = android.os.SystemClock.elapsedRealtime(),
    ) {
        val safePos = rawPosMs.coerceAtLeast(0L)
        val shownPos = if (seekHoldTargetMs >= 0L) {
            val settled = !buffering && (kotlin.math.abs(safePos - seekHoldTargetMs) <= 1_500L || nowMs >= seekHoldSoftUntilMs)
            if (settled || nowMs >= seekHoldHardUntilMs) {
                clearSeekHold()
                safePos
            } else {
                seekHoldTargetMs
            }
        } else {
            safePos
        }
        pos = shownPos
        if (live) {
            dur = 0L
        } else if (rawDurMs > 0L) {
            dur = rawDurMs
        }
        buffered = rawBufferedMs.coerceAtLeast(0L)
    }

    internal fun reset() {
        clearSeekHold()
        pos = 0L
        dur = 0L
        buffered = 0L
    }
}

/** One selectable audio / subtitle track. */
@Stable
class TrackChoice(val label: String, val detail: String, val selected: Boolean, internal val group: Tracks.Group, internal val index: Int, val languageTag: String? = null, val supported: Boolean = true)

/**
 * Everything the one player knows, for every source: short drama, long video, TVBox VOD, TVBox live, novel video
 * books. It owns loading (resolve → open → first frame), lines and qualities, the first-frame watchdog with automatic
 * switching, progress and the sleep timer; the composables only read it and call it. Main thread only.
 */
@Stable
class PlayerSession internal constructor(
    private val ctx: Context,
    val seriesId: String,
    private val startEp: Int,
    queue: VideoQueueSession?,
    private val scope: CoroutineScope,
    private val startLineId: String? = null,
    private val tvPlayback: Boolean = false,
    private val homeFolderOrigin: HomeFolderPlaybackOrigin? = null,
) {
    private val lib = IdjApp.instance.library
    val fixture = BuildConfig.DEBUG && PlayerFixture.isFixture(seriesId)
    /** Chapters of a video book: the owner loads them and keeps the player. */
    val queued = queue != null
    private var queue: VideoQueueSession? = queue
    val player: ExoPlayer = queue?.player ?: PlayerFactory.create(ctx).also { it.playWhenReady = true }
    val clock = PlaybackClock()
    val seekExtractor = SeekPreviewExtractor()

    // ── what is playing ─────────────────────────────────────────────────────────────────────────────────

    var detail by mutableStateOf<HGSeriesDetail?>(null)
        private set
    var epIndex by mutableIntStateOf(-1)
        private set
    private var lineIndex by mutableIntStateOf(0)
    val lines: List<HGPlayLine> get() = detail?.lines.orEmpty()
    val multiLine: Boolean get() = lines.size > 1
    val line: HGPlayLine? get() = lines.getOrNull(lineIndex)
    val currentLineIndex: Int get() = lineIndex
    /** Episodes of the current line (the default line's when the title has one). */
    val episodes: List<HGEpisode> get() = line?.episodes?.takeIf { it.isNotEmpty() } ?: detail?.episodes.orEmpty()
    val episode: HGEpisode? get() = episodes.getOrNull(epIndex)
    /** Folder ownership for a download started from here: same resolution as history writes,
     *  so an adult-folder episode's task stays sealed while the folder is locked. */
    val downloadOrigin: HomeFolderPlaybackOrigin?
        get() = playbackOriginForHistoryWrite(IdjApp.instance.settings.homeFolders, seriesId, homeFolderOrigin)
    /** The player's own quality preference, which download tasks follow by default. */
    val downloadPreferQuality: String? get() = lib.preferredQuality(seriesId)
    private val livePlugin: Boolean = app.iduanju.core.plugin.PluginVideo.pluginId(seriesId)?.let { pid ->
        val store = IdjApp.instance.plugins
        store.plugins.firstOrNull { it.id == pid }?.type == "live" ||
            store.manifest(pid)?.type == app.iduanju.core.plugin.PluginType.live
    } == true
    /** A live channel list: episodes are channels, navigation wraps around, nothing is resumed. */
    val channelList: Boolean get() = detail?.isLive == true || livePlugin
    /** 回看: the finished programme being played instead of the live signal. */
    var replay by mutableStateOf<Programme?>(null)
        private set
    /** Playing the live signal: no time line, speed or seeking. */
    val live: Boolean get() = channelList && replay == null
    val hasPrev: Boolean get() = if (channelList) episodes.size > 1 else epIndex > 0
    val hasNext: Boolean get() = if (channelList) episodes.size > 1 else epIndex >= 0 && epIndex + 1 < episodes.size
    /** Official 红果 comments, or the address a TVBox source delivered with the stream. */
    var danmakuUrl by mutableStateOf<String?>(null)
    var danmakuItems by mutableStateOf<List<app.iduanju.core.hongguo.HGDanmaku>?>(null)
    var danmakuHeaders by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    val danmakuCapable: Boolean get() = seriesId.all { it.isDigit() } || danmakuUrl != null || danmakuItems != null || PluginDanmaku.capable(seriesId)

    var streams by mutableStateOf<List<HGStream>>(emptyList())
        private set
    var stream by mutableStateOf<HGStream?>(null)
        private set
    var quality by mutableStateOf<String?>(null)
        private set
    private var playable: Playable? = null

    // ── state shown by the chrome ───────────────────────────────────────────────────────────────────────

    /** Text while something is prepared ("取流中…"); empty = media handed to the player. */
    var status by mutableStateOf("加载中…")
        private set
    var error by mutableStateOf<String?>(null)
        private set
    /** The error card offers another line / quality / source. */
    var canSwitchSource by mutableStateOf(false)
        private set
    /** Short centred hint ("+10s", "已锁定屏幕", automatic-switch notices); cleared by the screen. */
    var hint by mutableStateOf<String?>(null)
    var playing by mutableStateOf(false)
        private set
    var buffering by mutableStateOf(false)
        private set
    var firstFrame by mutableStateOf(false)
        private set
    var tags by mutableStateOf(TechTags())
        private set
    var videoAspect by mutableFloatStateOf(0f)
        private set
    val nativeHdr: Boolean by derivedStateOf { tags.range != null && tags.range != "SDR" }
    /** First-frame picture carried over a swipe / auto-next until the new episode renders. */
    var handoff by mutableStateOf<android.graphics.Bitmap?>(null)
    /** Hides the previous episode's last frame while the next one loads. */
    var shade by mutableStateOf(false)
        private set
    var seekTick by mutableIntStateOf(0)
        private set
    var speed by mutableFloatStateOf(PlayerPrefs.getSpeed(ctx))
        private set
    var holding by mutableStateOf(false)
        private set
    var holdSpeed by mutableFloatStateOf(2f)
        private set
    var holdLocked by mutableStateOf(false)
        private set
    var muted by mutableStateOf(false)
        private set
    var autoNext by mutableStateOf(PlayerPrefs.getAutoNext(ctx))
        private set
    /** 0 = off, -1 = after the current episode, > 0 = minutes. */
    var sleepMode by mutableIntStateOf(0)
        private set
    var sleepEndMs by mutableLongStateOf(0L)
        private set
    var audioTracks by mutableStateOf<List<TrackChoice>>(emptyList())
        private set
    var textTracks by mutableStateOf<List<TrackChoice>>(emptyList())
        private set
    /** Set when the final episode ends (播完连刷推荐). */
    var ended by mutableStateOf(false)
        internal set

    /** The video-effect pipeline failed: the screen turns enhancement off and returns true to resume in place. */
    internal var onEffectFailure: () -> Boolean = { false }
    /** Installs the GPU effects this media needs, right before it is prepared. */
    internal var beforePrepare: () -> Unit = {}
    /** False while the video has no surface (screen off, app in the background): no first frame can be rendered then. */
    internal var hasSurface: () -> Boolean = { true }
    /** False when the Activity is stopped (screen locked / backgrounded) and NOT in PiP: prevents ghost audio after resolve finishes. */
    internal var inForeground: () -> Boolean = { true }
    /** The last episode ended and nothing follows. */
    internal var onFinalEnded: () -> Unit = {}
    /** The centre transport stays hidden after an episode change until the user taps. */
    var centerSuppressed by mutableStateOf(false)

    private var loadJob: Job? = null
    private var watchJob: Job? = null
    private var stallJob: Job? = null
    private var prefetchJob: Job? = null
    private var streamsJob: Job? = null
    private var pollJob: Job? = null
    private var completedJob: Job? = null
    private var mediaReady = false
    /** Set by every fresh load; cleared by manual/background/music/sleep pauses. See [AutoplayIntent]. */
    private var autoplayIntent = true
    private var loadedAt = 0L
    /** When this stream began to be opened: the first-frame limit counts from here. */
    private var openedAt = 0L
    /** The address was resolved earlier (next-episode warm-up, the last few minutes) and may have expired since. */
    private var reused = false
    /** Where this load started, so a switch before the first frame keeps the position. */
    private var startedAt = 0L
    private val watchedMs = longArrayOf(0L)

    // Automatic switching, per episode.
    private var autoSwitches = 0
    private val triedStreams = HashSet<String>()
    private val triedLines = HashSet<Int>()
    private var refreshed = false
    private var resniffed = false
    private var liveRetries = 0
    /** Uninterrupted playback since the last load or stall. */
    private var steadyMs = 0L
    /** Where a stream broke off; stopping there again means its announced length is wrong. */
    private var cutAt = -1L
    private var renderedCount = 0L
    private var stillMs = 0L
    private val pollWake = MutableStateFlow(0)
    private fun wakePoll() { pollWake.value = pollWake.value + 1 }

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(state: Int) {
            buffering = state == Player.STATE_BUFFERING
            if (buffering) steadyMs = 0L
            if (state == Player.STATE_READY) {
                error = null
                stallJob?.cancel()
                if (mediaReady) {
                    clock.updateFromPlayer(
                        rawPosMs = player.currentPosition,
                        rawDurMs = player.duration,
                        rawBufferedMs = player.bufferedPosition,
                        live = live,
                        buffering = false,
                    )
                }
                // Radio channels and audio-only files never render a frame.
                if (player.currentTracks.groups.isNotEmpty() && !player.currentTracks.isTypeSelected(C.TRACK_TYPE_VIDEO)) frameShown("audio_only_ready")
            }
            if (state == Player.STATE_BUFFERING && firstFrame && mediaReady) watchStall()
            if (state == Player.STATE_ENDED && mediaReady) onEnded()
            else if (state == Player.STATE_READY || state == Player.STATE_BUFFERING) ended = false
            wakePoll()
        }
        override fun onPlayerError(e: PlaybackException) = onFailed(e)
        override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying; wakePoll() }
        override fun onTracksChanged(tracks: Tracks) {
            tags = TechTags.from(player, quality, preferMeasuredResolution = isBilibiliStructuredDash(), exactDimensions = preferExactDimensions(), declaredWidth = stream?.width ?: 0, declaredHeight = stream?.height ?: 0)
            audioTracks = choices(tracks, C.TRACK_TYPE_AUDIO)
            textTracks = choices(tracks, C.TRACK_TYPE_TEXT)
            recordDashDiagnostic("track_selection")
            reapplySubtitlePref()
        }
        // videoFormat / audioFormat are populated once the renderers start, after onTracksChanged
        override fun onRenderedFirstFrame() = frameShown("rendered_first_frame")
        override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
            if (mediaReady) {
                clock.updateFromPlayer(
                    rawPosMs = player.currentPosition,
                    rawDurMs = player.duration,
                    rawBufferedMs = player.bufferedPosition,
                    live = live,
                    buffering = player.playbackState == Player.STATE_BUFFERING,
                )
            }
            if (reason == Player.DISCONTINUITY_REASON_SEEK || reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT) seekTick++
            wakePoll()
        }
        override fun onVideoSizeChanged(size: VideoSize) {
            tags = TechTags.from(player, quality, preferMeasuredResolution = isBilibiliStructuredDash(), exactDimensions = preferExactDimensions(), declaredWidth = stream?.width ?: 0, declaredHeight = stream?.height ?: 0)
            if (size.width > 0 && size.height > 0) {
                videoAspect = size.width * size.pixelWidthHeightRatio / size.height.toFloat()
            }
        }
    }

    internal fun start() {
        current = this
        app.iduanju.music.AppAudioArbiter.videoHooks = object : app.iduanju.music.AppAudioArbiter.VideoHooks {
            override fun pauseForMusicTakeover() {
                autoplayIntent = false
                player.playWhenReady = false
            }
        }
        app.iduanju.music.AppAudioArbiter.claim(app.iduanju.music.AppAudioArbiter.Owner.VIDEO)
        player.addListener(listener)
        if (!queued) loadDetail()
        pollJob = scope.launch { poll() }
        scope.launch(Dispatchers.IO) { EpisodeCache.index() }
        completedJob = scope.launch {
            EpisodeCache.completed.collect { vid ->
                if (vid == episode?.vid && mediaReady) EpisodeCache.peek(vid)?.takeIf { it.uri.startsWith("/") }?.let { seekExtractor.setSource(it.uri, it.headers, it.hls) }
            }
        }
    }

    internal fun release() {
        recordProgress(force = true)
        listOf(loadJob, watchJob, stallJob, prefetchJob, streamsJob, pollJob, completedJob).forEach { it?.cancel() }
        player.removeListener(listener)
        seekExtractor.release()
        // the next player may be loading already
        if (current === this) {
            current = null
            CencStore.focus(null)
            EpisodeCache.abandon(null)
            app.iduanju.music.AppAudioArbiter.release(app.iduanju.music.AppAudioArbiter.Owner.VIDEO)
        }
        if (!queued) player.release()
    }

    /** The queue owner published a new chapter / state. */
    internal fun onQueue(q: VideoQueueSession) {
        queue = q
        val changed = epIndex != q.index
        detail = q.detail
        epIndex = q.index
        if (changed) { firstFrame = false; clock.reset() }
        error = q.failure
        canSwitchSource = false
        status = if (q.loading) "正在打开章节…" else ""
        mediaReady = !q.loading && q.failure == null
    }

    // ── detail ──────────────────────────────────────────────────────────────────────────────────────────

    /** Completed-download detail whose episode list contains the starting episode,
     *  or null when this playback must go online first (TV/live, or nothing downloaded). */
    private fun localDetailIfStartPlayable(): HGSeriesDetail? {
        if (tvPlayback || livePlugin) return null
        val local = runCatching { VideoDownloads.completedDetailFor(ctx, seriesId) }.getOrNull() ?: return null
        return local.takeIf { d -> d.episodes.any { it.ep == startEp } }
    }

    private fun applyLocalCompletedDetail(local: HGSeriesDetail): Boolean {
        if (local.episodes.isEmpty()) return false
        detail = local
        chooseStartLine(local)
        val at = episodes.indexOfFirst { it.ep == startEp }.takeIf { it >= 0 }
            ?: lib.progressForHomeFolder(seriesId, homeFolderOrigin)?.episodeIndex?.takeIf { it in episodes.indices }
            ?: 0
        moveTo(at)
        return true
    }

    /** True only when the device reports an internet-capable, validated network;
     *  unknown/exceptional states keep the online-first path. */
    private fun hasValidatedInternet(): Boolean {
        return try {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
            val net = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(net) ?: return true
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        } catch (_: Exception) {
            true
        }
    }

    private fun loadDetail() {
        error = null; status = "加载中…"
        loadJob?.cancel()
        loadJob = scope.launch {
            if (fixture) {
                detail = PlayerFixture.detailProvider?.invoke(seriesId) ?: HGSeriesDetail(seriesId = seriesId, title = "本地彩条测试 · 非真实片源", totalEps = 48, source = "本地测试",
                    episodes = (1..48).map { HGEpisode(it, "fixture-$it", 60, "彩条第 $it 段") })
                if (tvPlayback) chooseStartLine(requireNotNull(detail))
                moveTo(fixtureStartIndex(startEp))
                return@launch
            }
            try {
                // 播完连刷推荐 may have warmed this drama's detail while the previous one was on its last episodes.
                val warmed = PlayerNextDrama.takeDetail(seriesId)
                // Offline cold start from a completed download: go straight to the local
                // detail instead of first waiting for the online detail fetch to time out
                // (the "加载中…" spin while the file was already on disk). When online but
                // the starting episode is downloaded, cap that wait: a dead node/plugin
                // must not spin until its own timeout before the local fallback may play.
                // Manual forced source/resolve still bypasses the download hit in load().
                val localStart = if (warmed == null) localDetailIfStartPlayable() else null
                if (localStart != null && !hasValidatedInternet() && applyLocalCompletedDetail(localStart)) {
                    return@launch
                }
                val d = warmed ?: if (localStart != null) {
                    val online = withTimeoutOrNull(LOCAL_DETAIL_RACE_TIMEOUT_MS) { app.iduanju.data.Catalog.load(seriesId) }
                    if (online != null) online
                    else if (applyLocalCompletedDetail(localStart)) return@launch
                    else app.iduanju.data.Catalog.load(seriesId)
                } else app.iduanju.data.Catalog.load(seriesId)
                if (d.episodes.isEmpty() && (!tvPlayback || d.lines.none { it.episodes.isNotEmpty() })) throw IllegalStateException("empty")
                detail = d
                chooseStartLine(d)
                val at = if (d.isLive) {
                    app.iduanju.data.Catalog.channel(seriesId, startEp).find(episodes)
                } else {
                    val byEp = episodes.indexOfFirst { it.ep == startEp }
                    if (byEp >= 0) byEp
                    else if (tvPlayback) {
                        val fallback = lines.indexOfFirst { line -> line.episodes.any { it.ep == startEp } }
                        if (fallback < 0) 0 else {
                            lineIndex = fallback
                            episodes.indexOfFirst { it.ep == startEp }
                        }
                    } else lib.progressForHomeFolder(seriesId, homeFolderOrigin)?.episodeIndex?.takeIf { it in episodes.indices } ?: 0
                }
                moveTo(at.takeIf { it >= 0 } ?: 0)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                android.util.Log.w("IDJ", "Player detail load failed", e)
                // Offline cold start (e.g. from Download Management after a restart, when
                // no detail is cached): the detail fetch failed, but a completed download
                // of this series may still sit on disk. Play from that instead of
                // surfacing the plugin/network error over a playable local file.
                val local = if (!tvPlayback) runCatching { VideoDownloads.completedDetailFor(ctx, seriesId) }.getOrNull() else null
                if (local != null && applyLocalCompletedDetail(local)) {
                    // local detail applied
                } else {
                    status = ""; canSwitchSource = false
                    error = (e as? app.iduanju.core.util.ProviderException)?.message?.takeIf { it.isNotBlank() } ?: "无法加载节目详情"
                }
            }
        }
    }

    private fun chooseStartLine(d: HGSeriesDetail) {
        lineIndex = StartLinePlanner.chooseIndex(
            d.lines.map { it.id to it.episodes.isNotEmpty() }, startLineId, lib.preferredLine(seriesId), tvPlayback,
        )
    }

    // ── navigation ──────────────────────────────────────────────────────────────────────────────────────

    fun select(index: Int) {
        val q = queue
        if (q != null) { q.select(index); return }
        if (index == epIndex && replay != null) { backToLive(); return }
        if (index == epIndex && error == null && mediaReady) return
        if (index !in episodes.indices) return
        recordProgress(force = true)
        moveTo(index)
    }

    /** Live lists wrap around. */
    fun neighbour(step: Int): Int? {
        val n = episodes.size
        if (n == 0 || epIndex < 0) return null
        val t = epIndex + step
        return if (channelList) ((t % n) + n) % n else t.takeIf { it in 0 until n }
    }

    fun next() { neighbour(1)?.let { select(it) } }
    fun prev() { neighbour(-1)?.let { select(it) } }

    /** 彩条夹具沿用「startEp 即下标」的旧约定；电视端夹具按集号定位。 */
    private fun fixtureStartIndex(startEp: Int): Int =
        if (seriesId.startsWith(PlayerFixture.TV_PREFIX)) episodes.indexOfFirst { it.ep == startEp }.coerceAtLeast(0) else startEp.coerceIn(0, 47)

    private fun moveTo(index: Int, positionMs: Long? = null) {
        if (epIndex >= 0 && epIndex != index) centerSuppressed = true
        val switching = epIndex >= 0
        epIndex = index
        watchedMs[0] = 0L
        resetAttempts()
        cutAt = -1L
        streams = emptyList(); stream = null; danmakuUrl = null; danmakuItems = null; danmakuHeaders = emptyMap()
        ended = false
        replay = null
        holding = false
        holdLocked = false
        load(positionMs = positionMs, switching = switching)
    }

    // ── 回看 ────────────────────────────────────────────────────────────────────────────────────────────

    /** Programmes of the current channel on the day of [at]. */
    suspend fun programmes(at: Long): List<Programme> {
        val ep = episode?.takeIf { channelList } ?: return emptyList()
        return IdjApp.instance.tvbox.guide(ep, at)
    }

    fun canReplay(p: Programme): Boolean = episode?.takeIf { channelList }?.let { IdjApp.instance.tvbox.catchup(it, p) } != null

    fun playReplay(p: Programme) {
        if (!channelList || !canReplay(p)) { hint = "这个频道不支持回看"; return }
        replay = p
        resetAttempts()
        streams = emptyList(); stream = null
        hint = "回看：${p.title}"
        load(positionMs = null, switching = true)
    }

    fun backToLive() {
        if (replay == null) return
        replay = null
        holding = false
        holdLocked = false
        resetAttempts()
        streams = emptyList(); stream = null
        hint = "已返回直播"
        load(positionMs = null, switching = true)
    }

    private fun resetAttempts() {
        autoSwitches = 0; triedStreams.clear(); triedLines.clear(); refreshed = false; resniffed = false; liveRetries = 0
    }

    // ── lines / qualities ───────────────────────────────────────────────────────────────────────────────

    /** From the TV picker: switch directly to the requested episode on the selected line. */
    internal fun selectTvEpisode(lineId: String, episodeNumber: Int) {
        val index = lines.indexOfFirst { it.id == lineId && it.episodes.isNotEmpty() }
        if (index < 0 || index == lineIndex) {
            episodes.indexOfFirst { it.ep == episodeNumber }.takeIf { it >= 0 }?.let(::select)
            return
        }
        val target = lines[index]
        val next = target.episodes.indexOfFirst { it.ep == episodeNumber }
        if (next < 0) return
        val at = if (episode?.ep == episodeNumber) resumeAnchor() else null
        recordProgress(force = true)
        lib.setPreferredLine(seriesId, target.id)
        lineIndex = index
        hint = "线路：${target.name}"
        moveTo(next, at ?: 0L)
    }

    /** Keeps the episode index and the position; remembered for the series. */
    fun selectLine(index: Int) {
        if (index == lineIndex && error == null) return
        val target = lines.getOrNull(index)?.takeIf { it.episodes.isNotEmpty() } ?: return
        lib.setPreferredLine(seriesId, target.id)
        val at = resumeAnchor()
        val before = epIndex
        val beforeNumber = episode?.ep
        switchLine(index)
        hint = "线路：${target.name}"
        autoSwitches = 0; triedLines.clear(); triedStreams.clear(); refreshed = false
        // A shorter line may not have this episode: its last one then starts from its own progress.
        load(positionMs = at.takeIf { if (tvPlayback) episode?.ep == beforeNumber else epIndex == before })
    }

    private fun switchLine(index: Int) {
        val number = episode?.ep
        lineIndex = index
        epIndex = episodeIndexOnLine(index, number).takeIf { it >= 0 }
            ?: epIndex.coerceIn(0, (episodes.size - 1).coerceAtLeast(0))
        streams = emptyList(); stream = null; danmakuUrl = null; danmakuItems = null; danmakuHeaders = emptyMap()
        refreshed = false; resniffed = false
    }

    private fun episodeIndexOnLine(index: Int, number: Int?): Int {
        val eps = lines[index].episodes
        return if (tvPlayback) eps.indexOfFirst { it.ep == number } else epIndex.takeIf { it in eps.indices } ?: -1
    }

    fun selectStream(s: HGStream) {
        if (s.streamId == stream?.streamId && error == null) return
        if (!channelList) lib.setPreferredQuality(seriesId, s.quality)
        autoSwitches = 0; triedStreams.clear(); triedLines.clear(); refreshed = false
        hint = if (channelList) "线路：${liveLineName(s)}" else "画质：${s.quality ?: "自动"}"
        load(positionMs = resumeAnchor(), forced = s)
    }

    /** "线路 2" unless the list names its sources. */
    fun liveLineName(s: HGStream): String = s.quality?.takeIf { it.isNotBlank() } ?: "线路 ${streams.indexOfFirst { it.streamId == s.streamId } + 1}"

    /** 画质 list for an episode that started from the local cache. */
    fun ensureStreams() {
        if (queued || fixture || streams.isNotEmpty() || streamsJob?.isActive == true) return
        val ep = episode ?: return
        streamsJob = scope.launch {
            val r = try { EpisodeCache.resolve(ep).await() } catch (e: CancellationException) { currentCoroutineContext().ensureActive(); return@launch } catch (e: Exception) { return@launch }
            if (episode?.vid == ep.vid && streams.isEmpty()) {
                streams = r.streams
                if (stream == null) stream = r.streams.firstOrNull { it.quality == quality }
            }
        }
    }

    // ── loading ─────────────────────────────────────────────────────────────────────────────────────────

    /** The stream now playing is a completed download served from local files. */
    private fun playingDownloaded(): Boolean {
        val p = playable ?: return false
        val ep = episode ?: return false
        return EpisodeCache.isDownloaded(ep.vid, p)
    }

    private fun resumeAnchor(): Long? = if (live) null else (if (mediaReady && firstFrame) clock.pos else startedAt).takeIf { it > 0L }

    private fun resumeFor(index: Int): Long {
        val r = lib.progressForHomeFolder(seriesId, homeFolderOrigin) ?: return 0L
        val sameEpisode = if (tvPlayback) episodes.getOrNull(index)?.ep == r.episodeNumber else r.episodeIndex == index
        return if (sameEpisode && r.seconds > 3 && r.fraction < 0.95f) (r.seconds * 1000).toLong() else 0L
    }

    private fun load(positionMs: Long?, forced: HGStream? = null, forceResolve: Boolean = false, forceSniff: Boolean = false, switching: Boolean = false) {
        loadJob?.cancel(); watchJob?.cancel(); stallJob?.cancel(); prefetchJob?.cancel(); streamsJob?.cancel()
        val ep = episode ?: return
        EpisodeCache.abandon(ep.vid)
        mediaReady = false
        steadyMs = 0L; stillMs = 0L
        error = null
        firstFrame = false
        if (switching) shade = true
        clock.reset()
        seekExtractor.setSource(null)
        // Pause instead of stop(): the decoder stays allocated and is reused for the next media.
        player.pause()
        val startAt = if (channelList) positionMs?.takeIf { !live } ?: 0L else positionMs ?: resumeFor(epIndex)
        startedAt = startAt
        loadJob = scope.launch {
            // Flipping through channels: only the one the user stops at is opened.
            if (live && switching) delay(220)
            var quickWasDownloaded = false
            try {
                if (fixture) { playFixture(); return@launch }
                val prefer = if (channelList) null else lib.preferredQuality(seriesId)
                val useVidCache = !tvPlayback || !multiLine // Ready/prepared entries are keyed only by video ID.
                val quick = if (useVidCache && forced == null && !forceResolve && !forceSniff && !channelList)
                    EpisodeCache.quickHit(ep.vid, prefer) else null
                quickWasDownloaded = quick != null && EpisodeCache.isDownloaded(ep.vid, quick)
                if (quick != null) {
                    EpisodeCache.peekResolved(ep)?.let { r ->
                        streams = r.streams; danmakuUrl = r.danmaku; danmakuItems = r.danmakuItems; danmakuHeaders = r.danmakuHeaders
                        stream = r.streams.firstOrNull { it.quality == quick.quality && it.codec == quick.codec }
                    }
                    reused = quick.hls || !quick.uri.startsWith("/")
                    openedAt = System.currentTimeMillis()
                    play(ep, quick, startAt)
                    return@launch
                }
                status = if (live) "正在连接…" else "取流中…"
                // Episode 1 of a 播完连刷推荐 drama is usually already prepared; fall back to a fresh resolve on any failure.
                val prepared = if (useVidCache && forced == null && !forceResolve && !channelList) PlayerNextDrama.takePrepared(ep.vid)?.let { pre ->
                    try { pre.await().takeUnless { isExpired(it.expiresAt) } } catch (e: Exception) { currentCoroutineContext().ensureActive(); null }
                } else null
                val program = replay
                reused = prepared != null || !forceResolve && EpisodeCache.peekResolved(ep) != null
                val r = if (program != null) withContext(Dispatchers.IO) { IdjApp.instance.tvbox.catchup(ep, program) } ?: throw IllegalStateException("这个频道不支持回看")
                    else EpisodeCache.peekResolved(ep)?.takeIf { prepared != null && !forceResolve } ?: EpisodeCache.resolve(ep, forceResolve).await()
                streams = r.streams
                danmakuUrl = r.danmaku
                danmakuItems = r.danmakuItems
                danmakuHeaders = r.danmakuHeaders
                val s = forced?.let { f -> r.streams.firstOrNull { it.streamId == f.streamId } ?: r.streams.firstOrNull { it.quality == f.quality } }
                    ?: withContext(Dispatchers.Default) { DecoderCaps.pick(r.streams, prefer) } ?: throw IllegalStateException(r.err ?: "无可用流")
                stream = s
                openedAt = System.currentTimeMillis()
                val p = prepared?.takeIf { it.quality == s.quality } ?: EpisodeCache.open(
                    ep.vid, s, channelList, forceSniff,
                    candidateIndex = EpisodeCache.candidateIndexOf(r.streams, s), expiresAt = r.expiresAt,
                ) { status = it }
                if (!channelList && useVidCache) EpisodeCache.remember(ep.vid, p)
                play(ep, p, startAt)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                val attempted = stream?.takeIf { EpisodeCache.usesStructuredDashPipeline(ep.vid, it) }
                if (PlayerDashDiagnostics.isBilibiliEpisode(ep.vid)) {
                    val dash = attempted?.dash
                    val candidate = dash?.let {
                        PlayerDashDiagnostics.candidate(
                            EpisodeCache.candidateIndexOf(streams, attempted),
                            it.video.id, it.audio.id, it.video.width ?: 0, it.video.height ?: 0,
                        )
                    }
                    PlayerDashDiagnostics.warn(
                        PlayerDashDiagnostics.event("player_load_failed", candidate, null, null, resolveId = attempted?.dashResolveId) +
                            " phase=media_load",
                    )
                } else if (attempted != null) {
                    android.util.Log.w("IDJ", "structured DASH media load failed")
                } else {
                    android.util.Log.w("IDJ", "Player media load failed", e)
                }
                // Completed-download fallback: the online resolve/open failed (offline, or the
                // source is unreachable — surfacing that plugin/network error while the file sits
                // on disk is the bug this guards). Play the downloaded file first: by vid, then
                // by (series, episode) in case this entry rebuilt the vid differently. Skipped
                // when this very load already played the downloaded file and it failed, so a
                // corrupt file cannot loop.
                if (!channelList && !quickWasDownloaded) {
                    val local = EpisodeCache.peekDownloaded(ep.vid)
                        ?: VideoDownloads.completedPlayableForEpisode(ctx, seriesId, ep.ep, ep.vid)
                    if (local != null && runCatching { play(ep, local, startAt) }.isSuccess) return@launch
                }
                if (!refreshed && !channelList && (reused || app.iduanju.data.Catalog.isHongguo(seriesId))) {
                    refreshed = true
                    EpisodeCache.forget(ep)
                    status = "重新取流中…"
                    delay(350L)
                    load(positionMs = startAt.takeIf { it > 0L }, forced = null, forceResolve = true)
                    return@launch
                }
                status = ""
                val reason = (e as? app.iduanju.core.util.ProviderException)?.message?.takeIf { it.isNotBlank() }
                    ?: (e as? IllegalStateException)?.message?.takeIf { it.isNotBlank() && it.any { c -> c.code > 0x2e80 } }
                if (!failover("当前线路取流失败")) fail(reason ?: "无法打开这条播放线路")
            }
        }
    }

    private fun play(ep: HGEpisode, p: Playable, startAt: Long) {
        playable = p
        quality = p.quality
        status = ""
        loadedAt = System.currentTimeMillis()
        if (!p.uri.startsWith("$CENC_SCHEME://")) seekExtractor.setSource(p.uri, p.headers, p.hls || channelList)
        p.note?.let { android.util.Log.i("IDJ", "hls: $it") }
        CencStore.focus(p.uri.takeIf { it.startsWith("$CENC_SCHEME://") }?.removePrefix("$CENC_SCHEME://"))
        val source = PlayerSources.create(ctx, p)
        if (startAt > 0L) player.setMediaSource(source, startAt) else player.setMediaSource(source)
        mediaReady = true
        player.setPlaybackSpeed(if (live) 1f else if (holding || holdLocked) holdSpeed else speed)
        beforePrepare()
        player.prepare()
        // A cached stream can resolve before the screen is RESUMED; keep the intent so
        // syncPlayingState can start playback once the screen is in the foreground.
        autoplayIntent = true
        if (AutoplayIntent.shouldPlayNow(inForeground(), PlayerPrefs.getBackgroundPlay(ctx))) player.play() else player.playWhenReady = false
        watchFirstFrame()
        prefetch(ep)
        if (channelList) recordProgress(force = true)
    }

    private suspend fun playFixture() {
        // 缓存文件名跟随资产名，换夹具视频后不会复用旧文件
        val local = java.io.File(ctx.cacheDir, PlayerFixture.videoAsset)
        if (!local.exists()) withContext(Dispatchers.IO) { ctx.assets.open(PlayerFixture.videoAsset).use { input -> local.outputStream().use { input.copyTo(it) } } }
        playable = Playable(local.absolutePath, null, "", false)
        // 电视端夹具从记录的位置续播（startedAt 由 load 按续播规则算出）
        val source = PlayerSources.create(ctx, playable!!)
        if (startedAt > 0L) player.setMediaSource(source, startedAt) else player.setMediaSource(source)
        seekExtractor.setSource(local.absolutePath)
        mediaReady = true
        beforePrepare()
        status = ""
        player.prepare()
        autoplayIntent = true
        player.play()
    }

    private fun frameShown(origin: String) {
        handoff = null
        val becameFirstFrame = !firstFrame
        firstFrame = true
        // Touch local progress at playback start so even a brief peek makes this the
        // latest-watched season (the periodic poll would otherwise be the first write, ~5s in).
        // Local only: no upstream progress report for a just-opened episode.
        if (becameFirstFrame) recordProgress(force = false, localOnly = true)
        shade = false
        buffering = false
        error = null
        watchJob?.cancel()
        liveRetries = 0
        tags = TechTags.from(player, quality, preferMeasuredResolution = isBilibiliStructuredDash(), exactDimensions = preferExactDimensions(), declaredWidth = stream?.width ?: 0, declaredHeight = stream?.height ?: 0)
        recordDashDiagnostic("first_frame", origin)
    }

    private fun preferExactDimensions(): Boolean {
        val vid = episode?.vid ?: return false
        return app.iduanju.core.plugin.PluginVideo.isPlugin(vid) && !isBilibiliStructuredDash()
    }

    private fun isBilibiliStructuredDash(): Boolean {
        val vid = episode?.vid ?: return false
        return PlayerDashDiagnostics.isBilibiliEpisode(vid) && playable?.kind == MediaKind.Dash
    }

    /** Log only numeric IDs, bounded dimensions, and whitelisted codec/MIME tokens for the selected DASH candidate. */
    private fun recordDashDiagnostic(event: String, frameOrigin: String? = null, errorCode: Int? = null) {
        if (!mediaReady) return
        val vid = episode?.vid ?: return
        if (!PlayerDashDiagnostics.isBilibiliEpisode(vid)) return
        val opened = playable?.takeIf { it.kind == MediaKind.Dash } ?: return
        val videoRepresentationId = opened.dashVideoRepresentationId ?: return
        val audioRepresentationId = opened.dashAudioRepresentationId ?: return
        val candidate = PlayerDashDiagnostics.candidate(
            streamIndex = opened.dashStreamIndex ?: -1,
            videoRepresentationId = videoRepresentationId,
            audioRepresentationId = audioRepresentationId,
            videoWidth = opened.dashVideoWidth ?: 0,
            videoHeight = opened.dashVideoHeight ?: 0,
        )
        val video = player.videoFormat?.let {
            PlayerDashDiagnostics.ActualFormat(it.id, it.sampleMimeType, it.codecs, it.width, it.height)
        }
        val audio = player.audioFormat?.let {
            PlayerDashDiagnostics.ActualFormat(it.id, it.sampleMimeType, it.codecs, channelCount = it.channelCount, sampleRate = it.sampleRate)
        }
        val line = PlayerDashDiagnostics.event(
                event, candidate, video, audio,
                frameOrigin = frameOrigin,
                displayedBadge = tags.res,
                resolveId = opened.dashResolveId,
            ) + errorCode?.let { " error_code=${it}" }.orEmpty()
        if (errorCode != null) PlayerDashDiagnostics.warn(line) else PlayerDashDiagnostics.info(line)
    }

    /** Next episodes: resolved, opened and their first bytes local, without a second player or decoder. */
    private fun prefetch(ep: HGEpisode) {
        // resolving a TVBox episode may open a hidden page or run scripts: not while another one plays
        if (channelList || queued || fixture || (tvPlayback && multiLine) || app.iduanju.data.Catalog.isTVBox(seriesId) || !IdjApp.instance.settings.prefetchEnabled) return
        val index = epIndex
        prefetchJob = scope.launch {
            delay(3_000)
            while (!firstFrame) delay(500)
            val long = clock.dur > 15 * 60_000L
            // Long titles: only near the end, so a signed address does not expire before it is used.
            while (long && clock.dur - clock.pos > 90_000L) delay(2_000)
            val prefer = lib.preferredQuality(seriesId)
            episodes.getOrNull(index + 1)?.let { EpisodeCache.preload(it, prefer) }
            if (!long && seriesId.all { it.isDigit() }) {
                delay(4_500)
                if (epIndex == index) episodes.getOrNull(index + 2)?.let { EpisodeCache.warm(it, prefer) }
            }
        }
    }

    // ── watchdog / failover ─────────────────────────────────────────────────────────────────────────────

    private fun watchFirstFrame() {
        watchJob?.cancel()
        if (queued || fixture) return
        watchJob = scope.launch {
            // opening (container check, playlist) is part of the limit
            delay(((if (live) LIVE_FIRST_FRAME_MS else FIRST_FRAME_MS) - (System.currentTimeMillis() - openedAt)).coerceAtLeast(MIN_FIRST_FRAME_MS))
            if (firstFrame || !mediaReady || playsUnseen()) return@launch
            // Some OEM codecs reuse the surface across back-to-back episodes without firing onRenderedFirstFrame again.
            if (player.playbackState == Player.STATE_READY && player.isPlaying && player.currentPosition > startedAt + 400L) {
                frameShown("watchdog_fallback")
                return@launch
            }
            if (!refreshed && !channelList && !playingDownloaded()) {
                refreshed = true
                episode?.let { ep ->
                    val cur = playable
                    if (cur != null && cur.encrypted && cur.uri.startsWith("/")) EpisodeCache.discard(ep, cur.uri) else EpisodeCache.forget(ep)
                }
                hint = "加载较慢，正在重新取流…"
                load(resumeAnchor(), forced = null, forceResolve = true)
                return@launch
            }
            if (failover(if (live) "信号较慢" else "加载较慢")) return@launch
            // Nothing else to try: give the only source more time before giving up.
            delay(LAST_CHANCE_MS)
            if (!firstFrame && mediaReady && !playsUnseen()) {
                player.pause()
                fail(when {
                    playingDownloaded() -> "已下载的文件加载失败，请重新下载这一集"
                    live -> "信号源暂时不可用"
                    streams.size > 1 || multiLine -> "长时间没有画面，请换一个画质或线路"
                    else -> "加载超时，请检查网络后重试"
                })
            }
        }
    }

    /** Playing on without a surface: nothing will ever render, and nothing is wrong. */
    private fun playsUnseen(): Boolean = !hasSurface() && player.playbackState == Player.STATE_READY

    private fun watchStall() {
        if (stallJob?.isActive == true || queued || fixture) return
        stallJob = scope.launch {
            if (live) {
                delay(8_000)
                if (player.playbackState != Player.STATE_BUFFERING || !mediaReady) return@launch
                if (!failover("信号中断")) reconnect()
                return@launch
            }
            // VOD stall watchdog: recover when buffering makes no progress for 15s, or when the
            // playhead stays stuck for 30s even though bufferedPosition creeps forward. The old
            // buffered-only timer was reset forever by trickle feeds and never recovered.
            val tracker = StallProgressTracker()
            while (true) {
                delay(1_000L)
                if (player.playbackState != Player.STATE_BUFFERING || !mediaReady) return@launch
                if (tracker.tick(
                        bufferedMs = player.bufferedPosition.coerceAtLeast(0L),
                        positionMs = player.currentPosition.coerceAtLeast(0L),
                        playWhenReady = player.playWhenReady,
                        seekHoldActive = clock.activeSeekTargetMs() != null,
                    )) break
            }
            if (player.playbackState != Player.STATE_BUFFERING || !mediaReady) return@launch
            if (playingDownloaded()) {
                if (!refreshed) {
                    refreshed = true
                    hint = "缓冲超时，正在从下载文件恢复…"
                    load(resumeAnchor())
                } else {
                    player.pause()
                    fail("已下载的文件播放失败，请重新下载这一集")
                }
                return@launch
            }
            if (failover("缓冲超时")) return@launch
            if (autoSwitches < MAX_AUTO_SWITCHES) {
                autoSwitches++
                hint = "缓冲超时，正在重新连接…"
                episode?.let { EpisodeCache.forget(it) }
                load(resumeAnchor(), forced = stream, forceResolve = true)
            } else {
                player.pause()
                fail("缓冲超时，请检查网络或切换线路后重试")
            }
        }
    }

    /** Live only: the same address again, at the live edge. */
    private fun reconnect() {
        if (liveRetries >= 3) { fail("信号源暂时不可用"); return }
        liveRetries++
        hint = "正在重新连接…"
        load(null, forced = stream)
    }

    /** Next quality of this line, then the next line; at most three automatic switches per episode. */
    private fun failover(reason: String): Boolean {
        if (queued || fixture || autoSwitches >= MAX_AUTO_SWITCHES || playingDownloaded()) return false
        val at = resumeAnchor()
        stream?.let { triedStreams.add(streamKey(it)) }
        return when (val next = FailoverPlanner.next(
            autoSwitches = autoSwitches,
            maxAutoSwitches = MAX_AUTO_SWITCHES,
            streamKeys = streams.map { streamKey(it) },
            triedStreamKeys = triedStreams,
            canPlay = streams.map { DecoderCaps.canPlay(it) },
            currentLine = lineIndex,
            triedLines = triedLines,
            lineHasEpisode = lines.indices.map { episodeIndexOnLine(it, episode?.ep) >= 0 },
        )) {
            is FailoverPlanner.Next.Stream -> {
                val candidate = streams[next.index]
                autoSwitches++
                // 选中态同步到自动切到的流（画质面板立刻跟随），并记住这个画质；
                // 随后 load 仍按 streamId 与新取到的流核对，核对不上以新流为准。
                stream = candidate
                if (!channelList) lib.setPreferredQuality(seriesId, candidate.quality)
                hint = "$reason，已切换到「${if (channelList) liveLineName(candidate) else candidate.quality?.ifBlank { null } ?: "其他画质"}」"
                load(at, forced = candidate)
                true
            }
            is FailoverPlanner.Next.Line -> {
                triedLines.add(lineIndex)
                autoSwitches++
                val failed = line?.name.orEmpty()
                val target = lines[next.index]
                switchLine(next.index)
                // 记住真正播上的线：重新打开播放页/详情页默认就选它，不再选回已失败的旧线；
                // 老板之后手动点旧线仍照常切换重试。
                lib.setPreferredLine(seriesId, target.id)
                hint = "「$failed」不可用，已切换到「${target.name}」"
                load(at)
                true
            }
            FailoverPlanner.Next.None -> false
        }
    }

    /**
     * A server that closes early leaves a still picture under a running clock: nothing is rendered any more, far from the
     * announced end. Not the next episode: the rest is fetched again, from a fresh address.
     */
    private fun brokeOff(): Boolean {
        if (live || queued || fixture || !mediaReady) return false
        val pos = player.currentPosition
        val dur = player.duration
        if (dur <= 0 || dur - pos < maxOf(15_000L, dur / 20) || autoSwitches >= MAX_AUTO_SWITCHES) return false
        val at = (pos - stillMs).coerceAtLeast(0L)
        if (cutAt >= 0 && kotlin.math.abs(at - cutAt) < 4_000) return false
        cutAt = at
        autoSwitches++
        hint = "播放中断，正在恢复…"
        if (playingDownloaded()) {
            load(at)
        } else {
            episode?.let { EpisodeCache.forget(it) }
            load(at, forced = stream, forceResolve = true)
        }
        return true
    }

    /**
     * Every 250 ms while playing. A still frame counts even while the player
     * is loading ahead: isLoading used to exempt exactly the frozen-picture
     * case brokeOff() exists for, so a slow trickle feed froze forever.
     */
    private fun watchRendering() {
        val counters = listOfNotNull(player.videoDecoderCounters, player.audioDecoderCounters)
        if (counters.isEmpty() || !firstFrame || !mediaReady) return
        val n = counters.sumOf { it.ensureUpdated(); it.renderedOutputBufferCount.toLong() + it.skippedOutputBufferCount + it.droppedBufferCount }
        if (n != renderedCount) { renderedCount = n; stillMs = 0L } else if (player.playWhenReady) { stillMs += 250L; if (stillMs == 5_000L) brokeOff() }
    }

    /** After a minute without trouble the next failure starts with all its options again. */
    private fun refill() {
        steadyMs += 250L
        if (steadyMs != 60_000L) return
        autoSwitches = 0; triedStreams.clear(); triedLines.clear(); refreshed = false; resniffed = false; liveRetries = 0
    }

    private fun streamKey(s: HGStream) = "$lineIndex|${s.streamId}|${s.url.hashCode()}"

    private fun fail(message: String) {
        watchJob?.cancel(); stallJob?.cancel()
        handoff = null
        shade = false
        status = ""
        canSwitchSource = streams.size > 1 || if (tvPlayback) {
            lines.indices.any { it != lineIndex && episodeIndexOnLine(it, episode?.ep) >= 0 }
        } else multiLine
        error = message
    }

    /** 重试: a fresh address for the same episode, from where it stopped. */
    fun retry() {
        val q = queue
        if (q != null) { q.select(epIndex); return }
        if (detail == null) { loadDetail(); return }
        resetAttempts()
        load(resumeAnchor(), forced = stream, forceResolve = true)
    }

    /** 换线路 on the error card: the next line / quality by hand. */
    fun switchSource() {
        val n = streams.size
        if (n > 1) {
            val i = streams.indexOfFirst { it.streamId == stream?.streamId }
            val next = streams[(i + 1).mod(n)]
            if (!multiLine || i + 1 < n) { autoSwitches = 0; triedStreams.clear(); load(resumeAnchor(), forced = next); return }
        }
        if (tvPlayback && multiLine) {
            val next = (1 until lines.size).asSequence().map { (lineIndex + it).mod(lines.size) }
                .firstOrNull { episodeIndexOnLine(it, episode?.ep) >= 0 }
            if (next != null) selectLine(next) else if (n > 1) selectStream(streams.first()) else retry()
        } else if (multiLine) selectLine((lineIndex + 1).mod(lines.size)) else retry()
    }

    private fun onFailed(e: PlaybackException) {
        if (e.errorCode in 7000..7009 && onEffectFailure()) {
            val at = player.currentPosition.coerceAtLeast(0L)
            val go = player.playWhenReady
            if (at > 0L && !live) player.seekTo(at)
            player.prepare()
            player.playWhenReady = go
            hint = "当前设备不支持 GPU 画质增强，已自动回退"
            return
        }
        // A late error of the previous episode while the next one is still being resolved.
        if (queued || !mediaReady) return
        if (isBilibiliStructuredDash()) {
            recordDashDiagnostic("playback_error", errorCode = e.errorCode)
        } else if (playable?.let { it.kind == MediaKind.Dash && it.strictDash } == true) {
            android.util.Log.w("IDJ", "structured DASH playback error ${e.errorCodeName}")
        } else {
            android.util.Log.w("IDJ", "playback error ${e.errorCodeName}", e)
        }
        if (live && e.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
            player.seekToDefaultPosition(); player.prepare(); return
        }
        // A completed download failing mid-playback (missing/corrupt later segment, or a
        // wrong key/init after playlist rotation): going online here only masks the local
        // failure behind a plugin/network error while offline. Reload the local file once
        // from the current position; a second failure is reported as what it is.
        if (playingDownloaded()) {
            if (e.errorCode in 4000..4999) {
                fail("设备无法解码这个视频")
            } else if (!refreshed) {
                refreshed = true
                hint = "播放中断，正在从下载文件恢复…"
                load(resumeAnchor())
            } else {
                fail("已下载的文件播放失败，请重新下载这一集")
            }
            return
        }
        val http = generateSequence<Throwable>(e) { it.cause }.filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()?.responseCode
        // A signed address that outlived its validity: resolve again once before blaming the source.
        val expired = if (reused) http != null && http in 400..499 else (http == 401 || http == 403 || http == 404 || http == 410) && System.currentTimeMillis() - loadedAt > 30_000L
        if (!refreshed && expired && !channelList) {
            refreshed = true
            episode?.let { EpisodeCache.forget(it) }
            load(resumeAnchor(), forced = stream, forceResolve = true)
            return
        }
        val current = playable
        val ep = episode
        if (!refreshed && current != null && ep != null && current.encrypted) {
            // A damaged cache file, or a download whose address ran out half way: start over with a fresh one.
            refreshed = true
            if (current.uri.startsWith("/")) EpisodeCache.discard(ep, current.uri) else EpisodeCache.forget(ep)
            load(resumeAnchor(), forced = stream, forceResolve = true)
            return
        }
        // The address looked like one container and is another.
        if (!resniffed && playable?.sniffed == false && playable?.encrypted == false &&
            (e.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED || e.errorCode == PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED ||
                e.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED)) {
            resniffed = true
            load(resumeAnchor(), forced = stream, forceSniff = true)
            return
        }
        val reason = when {
            e.errorCode in 4000..4999 -> "当前画质无法解码"
            http != null -> "播放地址失效（$http）"
            live -> "信号中断"
            else -> "播放失败"
        }
        if (failover(reason)) return
        if (live && firstFrame) { reconnect(); return }
        fail(
            when {
                e.errorCode in 4000..4999 -> "设备无法解码这个视频"
                e.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED || e.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "网络连接失败，请检查网络后重试"
                http != null -> "播放地址失效（HTTP $http）"
                e.errorCode in 2000..2999 -> "视频加载失败，请重试"
                e.errorCode in 3000..3999 -> "无法识别这个视频的格式"
                live -> "信号源暂时不可用"
                else -> "播放失败：${e.errorCodeName.removePrefix("ERROR_CODE_")}"
            },
        )
    }

    private fun onEnded() {
        if (brokeOff()) return
        if (sleepMode == -1) {
            setSleep(0, quiet = true)
            autoplayIntent = false
            player.pause()
            hint = "本集已播完，定时暂停"
            return
        }
        if (queued) return
        if (replay != null) { backToLive(); return }
        if (live) { reconnect(); return }
        val n = episodes.size
        if (epIndex + 1 < n) {
            if (autoNext) {
                handoff = episodes.getOrNull(epIndex + 1)?.vid?.let { EpisodeCache.peekFirstFrame(it) }
                next()
            }
        } else if (n > 0) {
            ended = true
            onFinalEnded()
        }
    }

    // ── transport ───────────────────────────────────────────────────────────────────────────────────────

    fun togglePlay() {
        // what the player still holds is the previous episode
        if (!mediaReady) return
        if (player.isPlaying) {
            autoplayIntent = false
            player.pause()
        } else {
            autoplayIntent = true
            if (live && mediaReady && player.playbackState != Player.STATE_IDLE) player.seekToDefaultPosition()
            if (player.playbackState == Player.STATE_IDLE && mediaReady && error == null) player.prepare()
            player.play()
        }
    }

    fun seekBy(deltaMs: Long) {
        if (live) return
        val max = player.duration.takeIf { it > 0L } ?: clock.dur.takeIf { it > 0L } ?: Long.MAX_VALUE
        val base = clock.activeSeekTargetMs() ?: player.currentPosition.coerceAtLeast(0L)
        val t = (base + deltaMs).coerceIn(0L, max)
        if (mediaReady) clock.beginSeekHold(t)
        player.seekTo(t)
        hint = if (deltaMs < 0) "-${-deltaMs / 1000}s" else "+${deltaMs / 1000}s"
    }

    fun seekTo(ms: Long) {
        if (live) return
        val max = player.duration.takeIf { it > 0L } ?: clock.dur.coerceAtLeast(0L)
        val t = if (max > 0L) ms.coerceIn(0L, max) else ms.coerceAtLeast(0L)
        if (mediaReady) clock.beginSeekHold(t)
        player.seekTo(t)
    }

    fun applySpeed(value: Float) {
        speed = value
        holdLocked = false
        holding = false
        PlayerPrefs.setSpeed(ctx, value)
        if (!live) player.setPlaybackSpeed(value)
    }

    fun startHold(initial: Float = 2f) {
        if (live) return
        holding = true
        holdLocked = false
        holdSpeed = initial
        player.setPlaybackSpeed(initial)
    }

    fun updateHoldSpeed(value: Float) {
        if (live || (!holding && !holdLocked)) return
        holdSpeed = value
        player.setPlaybackSpeed(value)
    }

    fun lockHold() {
        if (live || !holding) return
        holdLocked = true
        holding = false
        player.setPlaybackSpeed(holdSpeed)
    }

    fun endHold(force: Boolean = false) {
        if (force) holdLocked = false
        if (!holding && !force) return
        holding = false
        if (!holdLocked && !live) player.setPlaybackSpeed(speed)
    }

    fun hold(on: Boolean) {
        if (on) startHold(2f) else endHold(force = false)
    }

    /**
     * 回桌面自动画中画的播放意愿：自动播意图还在（手动暂停／后台暂停／音乐接管／定时关闭会清掉它）、
     * 没有错误也没播完。不要求媒体已就绪：从「继续观看」点进来还在取流解析（mediaReady 为假）时回桌面，
     * 同样应当自动进画中画，取流继续在画中画里完成；续播跳转与缓冲时 isPlaying 为假也同理。
     */
    internal val autoPipWanted: Boolean
        get() = pipIntentWanted(autoplayIntent, error != null, ended, player.playbackState == Player.STATE_ENDED)

    /** 画中画尝试诊断快照（给播放设置里的上次记录看，不进聊天）。 */
    internal fun pipSnapshot(): String =
        "播=${player.isPlaying} 意愿=$autoplayIntent 就绪=$mediaReady 错=${error != null} 详=${detail != null} 态=${player.playbackState}"

    /** Background pause (screen covered, not PiP): stops playback and clears the autoplay intent. */
    internal fun pauseForBackground() {
        autoplayIntent = false
        player.playWhenReady = false
        player.pause()
    }

    /** Re-sync Compose playing state with ExoPlayer after Activity resume / PiP transition. */
    fun syncPlayingState() {
        // A cached episode can finish resolving before the screen reaches RESUMED and be left
        // paused by play(); start it now that the screen is in the foreground. Manual, background,
        // music-takeover and sleep pauses have cleared the intent and stay paused.
        if (
            AutoplayIntent.shouldPlayOnResume(autoplayIntent, mediaReady, inForeground()) &&
            !player.isPlaying && player.playbackState != Player.STATE_ENDED
        ) {
            if (player.playbackState == Player.STATE_IDLE && error == null) player.prepare()
            player.play()
        }
        playing = player.isPlaying
        wakePoll()
    }

    fun toggleMute() {
        muted = !muted
        player.volume = if (muted) 0f else 1f
        hint = if (muted) "已静音" else "已取消静音"
    }

    fun applyAutoNext(on: Boolean) { autoNext = on; PlayerPrefs.setAutoNext(ctx, on) }

    fun setSleep(mode: Int, quiet: Boolean = false) {
        sleepMode = mode
        sleepEndMs = if (mode > 0) System.currentTimeMillis() + mode * 60_000L else 0L
        wakePoll()
        if (!quiet) hint = when (mode) {
            0 -> "定时关闭：已取消"
            -1 -> "定时关闭：播完本集暂停"
            else -> "定时关闭：$mode 分钟后暂停"
        }
    }

    // ── tracks ──────────────────────────────────────────────────────────────────────────────────────────

    private fun choices(tracks: Tracks, type: Int): List<TrackChoice> {
        val out = ArrayList<TrackChoice>()
        for (g in tracks.groups) {
            if (g.type != type) continue
            for (i in 0 until g.length) {
                val supported = g.isTrackSupported(i)
                val f = g.getTrackFormat(i)
                val n = out.size + 1
                val languageTag = f.language?.takeIf { it.isNotBlank() && it != "und" }
                val lang = languageTag?.let { java.util.Locale.forLanguageTag(it).displayLanguage.ifBlank { it } }
                val label = f.label?.takeIf { it.isNotBlank() } ?: lang ?: if (type == C.TRACK_TYPE_AUDIO) "音轨 $n" else "字幕 $n"
                val detail = if (!supported) "不支持" else if (type == C.TRACK_TYPE_AUDIO) listOfNotNull(
                    lang?.takeIf { it != label }, TechTags.audioName(f.sampleMimeType), f.channelCount.takeIf { it > 0 }?.let { if (it == 6) "5.1" else if (it == 8) "7.1" else "$it.0" },
                ).joinToString(" · ") else lang?.takeIf { it != label }.orEmpty()
                out.add(TrackChoice(label, detail, supported && g.isTrackSelected(i), g, i, languageTag, supported))
            }
        }
        return out
    }

    fun selectAudio(t: TrackChoice) {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setOverrideForType(TrackSelectionOverride(t.group.mediaTrackGroup, t.index)).build()
    }

    /** null = subtitles off. The chosen preference is restored when tracks change. */
    fun selectText(t: TrackChoice?) {
        if (t != null && !t.supported) { hint = "该字幕暂不支持"; return }
        applyTextSelection(t, persist = true)
        hint = if (t == null) "字幕：关闭" else "字幕：${t.label}"
    }

    private fun applyTextSelection(t: TrackChoice?, persist: Boolean) {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, t == null)
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .apply { if (t != null) addOverride(TrackSelectionOverride(t.group.mediaTrackGroup, t.index)) }.build()
        if (persist) {
            PlayerPrefs.setSubtitleEnabled(ctx, t != null)
            PlayerPrefs.setSubtitleLang(ctx, t?.languageTag ?: t?.label)
        }
    }

    private fun reapplySubtitlePref() {
        if (!PlayerPrefs.getSubtitleEnabled(ctx)) {
            if (textTracks.any { it.selected }) applyTextSelection(null, persist = false)
            return
        }
        val pref = PlayerPrefs.getSubtitleLang(ctx) ?: return
        fun score(t: TrackChoice) = subtitlePreferenceScore(t.languageTag, t.label, pref)
        val match = textTracks.filter { it.supported }.maxByOrNull(::score) ?: return
        val current = textTracks.firstOrNull { it.selected && it.supported }
        if (score(match) > (current?.let(::score) ?: 0)) applyTextSelection(match, persist = false)
    }

    // ── clock / progress ────────────────────────────────────────────────────────────────────────────────

    private suspend fun poll() {
        var tick = 0
        while (currentCoroutineContext().isActive) {
            val isPlaying = player.isPlaying
            if (mediaReady) {
                clock.updateFromPlayer(
                    rawPosMs = player.currentPosition,
                    rawDurMs = player.duration,
                    rawBufferedMs = player.bufferedPosition,
                    live = live,
                    buffering = player.playbackState == Player.STATE_BUFFERING,
                )
            }
            playing = isPlaying
            if (isPlaying && !firstFrame && mediaReady && player.playbackState == Player.STATE_READY && clock.pos > startedAt + 500L && hasSurface()) {
                frameShown("poll_fallback")
            }
            if (isPlaying) { watchedMs[0] += 250L; if (firstFrame) { refill(); watchRendering() } }
            if (sleepMode > 0 && sleepEndMs > 0L && System.currentTimeMillis() >= sleepEndMs) {
                autoplayIntent = false
                player.pause()
                setSleep(0, quiet = true)
                hint = "定时关闭已暂停"
            }
            UiEvidence.playerPositionMs = clock.pos; UiEvidence.playerPlaying = isPlaying
            if (++tick % 20 == 0 && isPlaying && !channelList) recordProgress(force = false)
            if (isPlaying || player.playbackState == Player.STATE_BUFFERING) {
                delay(250)
            } else if (sleepMode > 0 && sleepEndMs > 0L) {
                delay(1000)
            } else {
                val snap = pollWake.value
                pollWake.first { it != snap }
            }
        }
    }

    private fun recordProgress(force: Boolean, localOnly: Boolean = false) {
        if (queued || seriesId == PlayerFixture.COLOR_BARS) return
        val d = detail ?: return
        val ep = episode ?: return
        val now = System.currentTimeMillis()
        // No-origin entries (search/category/library/profile) resolve the folder that
        // exclusively owns this sid's confirmed source. A resolved adult origin still
        // drops the write while the gate is locked.
        val folders = IdjApp.instance.settings.homeFolders
        val origin = playbackOriginForHistoryWrite(
            folders, seriesId, homeFolderOrigin,
        )
        if (origin?.adult == true && !HomeAdultAccess.state.unlocked) return
        if (d.isLive) {
            persistPlaybackProgress(
                lib,
                WatchProgress(seriesId, d.title.ifBlank { app.iduanju.data.Catalog.peekTitle(seriesId) }, d.cover.ifBlank { app.iduanju.data.Catalog.peekCover(seriesId) }, epIndex, ep.ep, 0.0, 0.0, now, ep.title, ep.page.orEmpty()),
                origin,
                HomeAdultAccess.state.unlocked,
                folders = folders,
            )
            return
        }
        if (!mediaReady || !(firstFrame || player.playbackState == Player.STATE_READY)) return
        val pos = runCatching { player.currentPosition }.getOrDefault(clock.pos).coerceAtLeast(0L)
        val dur = runCatching { player.duration.coerceAtLeast(0L) }.getOrDefault(clock.dur)
        persistPlaybackProgress(
            lib,
            WatchProgress(seriesId, d.title.ifBlank { app.iduanju.data.Catalog.peekTitle(seriesId) }, d.cover.ifBlank { app.iduanju.data.Catalog.peekCover(seriesId) }, epIndex, ep.ep, pos / 1000.0, dur / 1000.0, now),
            origin,
            HomeAdultAccess.state.unlocked,
            folders = folders,
        )
        val pluginEp = if (localOnly) null else app.iduanju.core.plugin.PluginVideo.parseEp(ep.vid)
        if (pluginEp != null && pos > 0L) {
            val (pid, rawSid, rawEid) = pluginEp
            val eligible = app.iduanju.plugin.PluginProgressReportPolicy.shouldReportFromPlayer(
                pluginId = pid,
                seriesId = rawSid,
                episodeId = rawEid,
                isLive = d.isLive,
                queued = queued,
                mediaReady = mediaReady,
                playerReady = firstFrame || player.playbackState == Player.STATE_READY,
                isPlaying = player.isPlaying,
                positionMs = pos,
                accumulatedMs = watchedMs[0],
                force = force,
            )
            if (eligible) {
                IdjApp.instance.pluginAccounts.reportProgressAsync(
                    pid, rawSid, rawEid, ep.ep, pos, dur, watchedMs[0], force = force,
                )
            }
        } else if (!localOnly && app.iduanju.data.Catalog.isHongguo(seriesId) && pos > 0L) {
            if (!force) IdjApp.instance.hgWebAccount.reportProgressAsync(seriesId, ep.vid, ep.ep, pos, watchedMs[0].coerceAtLeast(1500L), force = false)
            else if (watchedMs[0] >= 1000L) IdjApp.instance.hgWebAccount.reportProgressAsync(seriesId, ep.vid, ep.ep, pos, watchedMs[0], force = true)
        }
    }

    private companion object {
        /** Started last: while one screen fades into the next, both sessions are there for a moment. */
        var current: PlayerSession? = null
        const val MIN_FIRST_FRAME_MS = 2_000L
        const val FIRST_FRAME_MS = 8_000L
        const val LIVE_FIRST_FRAME_MS = 6_000L
        const val LAST_CHANCE_MS = 17_000L
        const val MAX_AUTO_SWITCHES = 3
        /** Cap on waiting for the online detail when the starting episode is already downloaded. */
        const val LOCAL_DETAIL_RACE_TIMEOUT_MS = 4_000L
    }
}
