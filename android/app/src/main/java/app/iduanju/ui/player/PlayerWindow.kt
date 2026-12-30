package app.iduanju.ui.player

import android.app.Activity
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import android.util.Rational
import android.view.OrientationEventListener
import android.view.Window
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import app.iduanju.PipHost

/** FLAG_KEEP_SCREEN_ON on the hosting window while video plays; cleared on pause, end, error and leaving the player. */
internal fun keepScreenOn(activity: Activity?, on: Boolean) {
    val w = activity?.window ?: return
    if (on) w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    else w.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    android.util.Log.i("IDJ", "keepScreenOn=$on")
}

/** Returns true when system auto-rotation (`ACCELEROMETER_ROTATION == 1`) is enabled. */
private fun isAutoRotateEnabled(ctx: Context): Boolean =
    runCatching { android.provider.Settings.System.getInt(ctx.contentResolver, android.provider.Settings.System.ACCELEROMETER_ROTATION, 0) == 1 }.getOrDefault(false)

/** Default non-player orientation: portrait on phones (matching iOS OrientationGate), unrestricted on tablets/foldables. */
internal fun defaultAppOrientation(smallestScreenWidthDp: Int): Int =
    if (smallestScreenWidthDp >= 600) ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT

internal fun defaultAppOrientation(activity: Activity?): Int =
    defaultAppOrientation(activity?.resources?.configuration?.smallestScreenWidthDp ?: 0)

internal fun isPlayerWindowActive(): Boolean = windowOwner != null

/**
 * Pure orientation resolver for player playback:
 * - landscape (manual or landscape content) uses `SENSOR_LANDSCAPE` so fullscreen follows the
 *   phone's actual sideways direction instead of fixing one side (boss 2026-12-30: the fixed
 *   side fought the charging plug); the debounced release below hands a manual override back
 *   to USER once the device settles sideways;
 * - portrait media stays locked to portrait unless the user explicitly enters landscape;
 * - entering fullscreen playback follows the content on phones (boss 2026-12-25): known landscape
 *   content ([contentLandscape]) forces landscape instead of falling back to sensor-follow portrait,
 *   while the pre-first-frame portrait hold ([lockPortraitAutoRotate]) still wins until the real
 *   aspect arrives, so a mis-inferred stream never rotates landscape -> portrait mid-load. Tablets
 *   pass `contentLandscape = false` and keep the previous sensor-follow behaviour (pad drawer).
 */
internal fun resolvePlayerOrientation(
    locked: Boolean,
    manual: Boolean?,
    lockPortraitAutoRotate: Boolean,
    contentLandscape: Boolean = false,
): Int = when {
    locked -> ActivityInfo.SCREEN_ORIENTATION_LOCKED
    manual == true -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    manual == false -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    lockPortraitAutoRotate -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    contentLandscape -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    else -> ActivityInfo.SCREEN_ORIENTATION_USER
}

internal fun requestOrientation(activity: Activity?, locked: Boolean, manual: Boolean?, lockPortraitAutoRotate: Boolean = false, contentLandscape: Boolean = false) {
    val act = activity ?: return
    val target = resolvePlayerOrientation(locked, manual, lockPortraitAutoRotate, contentLandscape)
    if (act.requestedOrientation != target) {
        act.requestedOrientation = target
    }
}

internal fun setLandscape(activity: Activity?, ui: PlayerUi, on: Boolean, lockPortraitAutoRotate: Boolean = false) {
    ui.manualLandscape = if (!on && lockPortraitAutoRotate) null else on
    ui.manualLandscapeChangedAtMs = android.os.SystemClock.elapsedRealtime()
    requestOrientation(activity, ui.locked, ui.manualLandscape, lockPortraitAutoRotate)
}

/**
 * Debounced sensor handoff tracker for returning from a manual orientation override back to `SCREEN_ORIENTATION_USER`.
 *
 * Uses tight inner angle bands (`<=20° / >=340°` for portrait, `75..105° / 255..285°` for landscape) that sit strictly
 * inside Android WindowManager's own rotation hysteresis, plus a post-tap settle window and sustained-hold debounce so
 * handing control back to `SCREEN_ORIENTATION_USER` never bounces the screen back and forth.
 */
internal class OrientationReleaseTracker(
    private val settleCooldownMs: Long = 600L,
    private val holdDurationMs: Long = 450L,
) {
    private var matchedSinceMs: Long = -1L

    fun reset() {
        matchedSinceMs = -1L
    }

    fun shouldReleaseManual(
        orientationDeg: Int,
        manualTargetLandscape: Boolean,
        lockPortraitAutoRotate: Boolean,
        autoRotateEnabled: Boolean,
        nowMs: Long,
        manualChangedAtMs: Long,
    ): Boolean {
        if (orientationDeg == OrientationEventListener.ORIENTATION_UNKNOWN || !autoRotateEnabled || lockPortraitAutoRotate) {
            matchedSinceMs = -1L
            return false
        }
        if (nowMs - manualChangedAtMs < settleCooldownMs) {
            matchedSinceMs = -1L
            return false
        }
        val portrait = orientationDeg <= 20 || orientationDeg >= 340
        val sideways = orientationDeg in 75..105 || orientationDeg in 255..285
        val matches = (manualTargetLandscape && sideways) || (!manualTargetLandscape && portrait)
        if (!matches) {
            matchedSinceMs = -1L
            return false
        }
        if (matchedSinceMs < 0L) {
            matchedSinceMs = nowMs
            return false
        }
        return (nowMs - matchedSinceMs) >= holdDurationMs
    }
}

/** Orientation requested when leaving to the underlying page (boss 10:12 fig2):
 *  a non-embedded player restores the app default BEFORE navigation leaves, so
 *  the page underneath never composes in the landscape window; an embedded
 *  (detail-inline) player must not restore here — its fullscreen exit restores
 *  the saved manual/default request itself (see exitInlineFullscreen). */
internal fun playerLeaveRestoreOrientation(smallestScreenWidthDp: Int, inline: Boolean): Int? =
    if (inline) null else defaultAppOrientation(smallestScreenWidthDp)

internal fun restoreOrientationBeforePlayerLeave(activity: Activity?, inline: Boolean) {
    val act = activity ?: return
    val restore = playerLeaveRestoreOrientation(act.resources.configuration.smallestScreenWidthDp, inline) ?: return
    if (act.requestedOrientation != restore) act.requestedOrientation = restore
}

/** The player the window belongs to: while one screen fades into the next, both are there for a moment. */
private var windowOwner: Any? = null

/** Orientation lock / release, immersive bars, keep-screen-on, colour mode and backlight; everything is restored on leave. */
@Composable
internal fun PlayerWindowEffects(
    session: PlayerSession,
    ui: PlayerUi,
    enhance: EnhanceState,
    activity: Activity?,
    ctx: Context,
    landscape: Boolean,
    isTablet: Boolean = false,
    embedded: Boolean = false,
) {
    // Keep phones in portrait while video aspect is still unknown before first frame so portrait streams never
    // rotate landscape -> portrait mid-load when system auto-rotate is enabled.
    val portraitMedia = isPortraitMedia(session)
    val lockPortraitAutoRotate = !isTablet && (portraitMedia || (session.videoAspect <= 0f && !session.firstFrame))
    // Entering playback follows the content on phones: landscape content is forced landscape once its
    // aspect is known (the portrait hold above still covers the unknown-aspect window), portrait
    // content stays portrait via the lock. Tablets keep sensor-follow so the landscape pad drawer works.
    val contentLandscape = !isTablet && !portraitMedia
    val contentForcedLandscape = contentLandscape && !lockPortraitAutoRotate
    if (!embedded) LaunchedEffect(ui.locked, ui.manualLandscape, lockPortraitAutoRotate, contentLandscape, activity) {
        requestOrientation(activity, ui.locked, ui.manualLandscape, lockPortraitAutoRotate, contentLandscape)
    }
    // Only run the hardware orientation sensor for landscape-capable playback while waiting for the device to align
    // with a manual toggle. For portrait media, keep manual landscape stable until the user exits fullscreen.
    // When the content itself already forces landscape, a manual portrait override must stick instead of
    // being handed back to the sensor (which would immediately snap back to the content landscape).
    val watchSensor = !embedded && ui.manualLandscape != null && !ui.locked && !lockPortraitAutoRotate && !contentForcedLandscape
    val lockPortraitLatest by rememberUpdatedState(lockPortraitAutoRotate)
    val contentLandscapeLatest by rememberUpdatedState(contentLandscape)
    DisposableEffect(activity, watchSensor) {
        if (!watchSensor) return@DisposableEffect onDispose {}
        val tracker = OrientationReleaseTracker()
        val listener = object : OrientationEventListener(ctx) {
            override fun onOrientationChanged(orientation: Int) {
                if (ui.locked) {
                    tracker.reset()
                    return
                }
                val target = ui.manualLandscape ?: return
                val now = android.os.SystemClock.elapsedRealtime()
                if (tracker.shouldReleaseManual(
                        orientationDeg = orientation,
                        manualTargetLandscape = target,
                        lockPortraitAutoRotate = lockPortraitLatest,
                        autoRotateEnabled = isAutoRotateEnabled(ctx),
                        nowMs = now,
                        manualChangedAtMs = ui.manualLandscapeChangedAtMs,
                    )
                ) {
                    tracker.reset()
                    ui.manualLandscape = null
                    requestOrientation(activity, ui.locked, null, lockPortraitLatest, contentLandscapeLatest)
                }
            }
        }
        if (listener.canDetectOrientation()) listener.enable()
        onDispose { listener.disable() }
    }
    DisposableEffect(activity, embedded) {
        if (embedded) return@DisposableEffect onDispose {}
        val me = Any().also { windowOwner = it }
        onDispose {
            if (windowOwner !== me) return@onDispose
            windowOwner = null
            // Safety net only: the normal leave paths restore BEFORE navigating
            // (restoreOrientationBeforePlayerLeave in PlayerScreen), disposal
            // restore covers pops that bypass those paths.
            restoreOrientationBeforePlayerLeave(activity, inline = false)
            activity?.window?.let { w ->
                applyWindowColorMode(w, false)
                w.attributes = w.attributes.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
                val ic = WindowCompat.getInsetsController(w, w.decorView)
                ic.show(WindowInsetsCompat.Type.systemBars())
                val sysDark = (ctx.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
                ic.isAppearanceLightStatusBars = !sysDark
                ic.isAppearanceLightNavigationBars = !sysDark
            }
        }
    }
    BackHandler(enabled = !embedded && !ui.locked && landscape && ui.manualLandscape == true) { setLandscape(activity, ui, false, lockPortraitAutoRotate) }
    BackHandler(enabled = ui.panel != null) { ui.panel = null }
    BackHandler(enabled = ui.channelDrawer) { ui.channelDrawer = false }
    val hideBars = !embedded && (landscape || (!ui.showChrome && ui.panel == null))
    LaunchedEffect(hideBars, embedded) {
        if (embedded) return@LaunchedEffect
        val w = activity?.window ?: return@LaunchedEffect
        val ic = WindowCompat.getInsetsController(w, w.decorView)
        ic.isAppearanceLightStatusBars = false
        ic.isAppearanceLightNavigationBars = false
        ic.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (hideBars) ic.hide(WindowInsetsCompat.Type.systemBars()) else ic.show(WindowInsetsCompat.Type.systemBars())
    }
    // Awake only while frames play or the next episode is about to.
    val awake = session.playing || (session.error == null && session.status.isNotEmpty() && session.detail != null)
    // This lifetime is independent of `embedded`: fullscreen toggles preserve the same player session and must not
    // clear FLAG_KEEP_SCREEN_ON between the old and new window modes.
    DisposableEffect(activity) {
        onDispose { keepScreenOn(activity, false) }
    }
    LaunchedEffect(awake, activity) { keepScreenOn(activity, awake) }
    // Wide colour gamut for SDR→HDR / native HDR. Not COLOR_MODE_HDR: on a TextureView that would dim the Compose
    // overlays and break the getBitmap() ambient readback. SDR→HDR additionally lifts the window backlight (+0.22 over
    // the user's system brightness, clamped to 0.45..1.0) so the shader's inverse tone mapping reads as a real gain.
    LaunchedEffect(enhance.sdrToHdr, session.nativeHdr, enhance.failed) {
        val w = activity?.window ?: return@LaunchedEffect
        if (!embedded) {
            applyWindowColorMode(w, (enhance.sdrToHdr && !enhance.failed) || session.nativeHdr)
            val boost = enhance.hdrOn
            w.attributes = w.attributes.apply {
                screenBrightness = if (boost) (systemBrightness(ctx) + 0.22f).coerceIn(0.45f, 1.0f) else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            }
        }
    }
    LaunchedEffect(enhance.level, enhance.sdrToHdr, session.nativeHdr, enhance.failed, enhance.textureView) { enhance.sync(activity) }
    LaunchedEffect(enhance.level > 0, enhance.sdrToHdr, session.nativeHdr, enhance.failed) { enhance.install() }
    DisposableEffect(enhance.textureView) {
        val tv = enhance.textureView ?: return@DisposableEffect onDispose {}
        val l = android.view.View.OnLayoutChangeListener { _, left, t, r, b, ol, ot, or, ob -> if ((r - left) != (or - ol) || (b - t) != (ob - ot)) enhance.sync(activity) }
        tv.addOnLayoutChangeListener(l)
        if (tv.width > 0 && tv.height > 0) enhance.sync(activity)
        onDispose { tv.removeOnLayoutChangeListener(l) }
    }
    DisposableEffect(enhance) { onDispose { clearWindowAndFallback(enhance.effect) } }
}

/** 宽色域窗口（`Window#setColorMode`）是 API 26 的能力，更低版本保持系统默认色域，不影响播放。 */
internal fun applyWindowColorMode(window: Window?, wideGamut: Boolean) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
    window?.colorMode = if (wideGamut) ActivityInfo.COLOR_MODE_WIDE_COLOR_GAMUT else ActivityInfo.COLOR_MODE_DEFAULT
}

// ── picture in picture ──────────────────────────────────────────────────────────────────────────────────

private const val ACTION_PIP_PLAY_PAUSE = "app.iduanju.action.PIP_PLAY_PAUSE"
private const val ACTION_PIP_NEXT = "app.iduanju.action.PIP_NEXT"
private const val HINT_PIP_UNSUPPORTED = "当前设备不支持画中画"

/** 回桌面自动进画中画：开关开着，且正在播放、或播放意愿还在（续播跳转／缓冲瞬间 isPlaying 为假）。
 * 手动暂停清掉意愿后不进；开关只管自动进，手动点画中画按钮不受影响。 */
internal fun shouldAutoEnterPip(autoPipEnabled: Boolean, isPlaying: Boolean, playbackWanted: Boolean): Boolean =
    autoPipEnabled && (isPlaying || playbackWanted)

/** 播放意愿本身：意图还在、没有错误、没播完。取流解析阶段（还没就绪）同样算意愿在内。 */
internal fun pipIntentWanted(intentAlive: Boolean, hasError: Boolean, ended: Boolean, stateEnded: Boolean): Boolean =
    intentAlive && !hasError && !ended && !stateEnded

/**
 * 非全屏内嵌进画中画只显示播放器本身：已进画中画且内嵌播放器在场时，详情页收起
 * 标题／操作／正文与浮动栏，退出画中画原样恢复（滚动位置由既有滚动状态保留）。
 * 全屏（独立播放页／内嵌全屏）整窗本来就只有播放器，不走这条。
 */
internal fun inlinePipOnly(inPip: Boolean, inlinePlayerPresent: Boolean): Boolean = inPip && inlinePlayerPresent

internal class PlayerPip(private val ctx: Context, private val activity: Activity?, private val session: PlayerSession, private val ui: PlayerUi) {

    /** 当前播放器认领的回桌面回调；界面每次回到前台时由调用方重新认领，防导航过渡把它清掉。 */
    @Volatile private var leaveCallback: (() -> Unit)? = null

    fun reclaim() { leaveCallback?.let { PipHost.onUserLeaveHint = it } }

    fun enter() {
        val act = activity ?: return
        // 画中画是 API 26 的能力，更低版本直接视为不支持
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) { session.hint = HINT_PIP_UNSUPPORTED; return }
        if (!ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) { session.hint = HINT_PIP_UNSUPPORTED; return }
        ui.panel = null
        ui.channelDrawer = false
        ui.showChrome = false
        val attempt = runCatching { act.enterPictureInPictureMode(params()) }
        attempt.onFailure {
            session.hint = "无法开启画中画"
            PlayerPrefs.recordPipAttempt(ctx, "进入失败（异常）：${session.pipSnapshot()}")
        }
        if (attempt.isSuccess && !attempt.getOrDefault(false)) {
            session.hint = "无法开启画中画"
            PlayerPrefs.recordPipAttempt(ctx, "进入失败（系统未接受）：${session.pipSnapshot()}")
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun params(): PictureInPictureParams {
        val vs = session.player.videoSize
        val portrait = isPortraitMedia(session)
        val w = if (vs.width > 0 && vs.height > 0) vs.width else if (portrait) 9 else 16
        val h = if (vs.width > 0 && vs.height > 0) vs.height else if (portrait) 16 else 9
        // Android PiP requires an aspect ratio within [1/2.39, 2.39]
        val ratio = w.toFloat() / h.toFloat()
        val safe = when { ratio < 0.45f -> Rational(9, 19); ratio > 2.30f -> Rational(23, 10); else -> Rational(w, h) }
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        fun action(code: Int, name: String, icon: Int, title: String) = RemoteAction(Icon.createWithResource(ctx, icon), title, title,
            PendingIntent.getBroadcast(ctx, code, Intent(name).setPackage(ctx.packageName), flags))
        val playing = session.player.isPlaying
        val actions = mutableListOf(action(1001, ACTION_PIP_PLAY_PAUSE, if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play, if (playing) "暂停" else "播放"))
        if (session.hasNext) actions.add(action(1002, ACTION_PIP_NEXT, android.R.drawable.ic_media_next, if (session.channelList) "下一个频道" else "下一集"))
        return PictureInPictureParams.Builder().setAspectRatio(safe).setActions(actions).build()
    }

    @Composable
    fun Effects(inPip: Boolean) {
        // leave 回调固定为同一实例：Activity 的 PipHost 与 onDispose 的 identity 清除都认它。
        // 每次组合后都重新认领——导航过渡里兄弟播放器先 dispose 时，不会把当前播放器的
        // 回桌面回调清掉（继续观看入口切换时 PipHost 被清掉就永远没人触发自动画中画）。
        val leave = remember(session, activity) {
            val l: () -> Unit = {
                val enabled = PlayerPrefs.getAutoPip(ctx)
                val playingNow = session.player.isPlaying
                val wanted = session.autoPipWanted
                if (shouldAutoEnterPip(enabled, playingNow, wanted)) {
                    PlayerPrefs.recordPipAttempt(ctx, "已触发进入：${session.pipSnapshot()}")
                    enter()
                } else {
                    PlayerPrefs.recordPipAttempt(ctx, "未自动进入：开关=$enabled 播放中=$playingNow 意愿=$wanted ${session.pipSnapshot()}")
                }
            }
            l
        }
        SideEffect { leaveCallback = leave; PipHost.onUserLeaveHint = leave }
        DisposableEffect(session, activity, leave) {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    when (intent?.action) {
                        ACTION_PIP_PLAY_PAUSE -> session.togglePlay()
                        ACTION_PIP_NEXT -> session.next()
                    }
                }
            }
            val filter = IntentFilter().apply { addAction(ACTION_PIP_PLAY_PAUSE); addAction(ACTION_PIP_NEXT) }
            ContextCompat.registerReceiver(ctx, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            // 离开到桌面那一刻现读开关：设置里刚关掉立刻生效，不必重进播放页。
            PipHost.onUserLeaveHint = leave
            onDispose {
                // the next player may have taken over already
                if (PipHost.onUserLeaveHint === leave) PipHost.onUserLeaveHint = null
                runCatching { ctx.unregisterReceiver(receiver) }
            }
        }
        LaunchedEffect(inPip, session.playing, session.epIndex, session.detail) {
            PipHost.onUserLeaveHint = leave
            if (inPip && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) runCatching { activity?.setPictureInPictureParams(params()) }
        }
    }
}

internal fun isPortraitMedia(session: PlayerSession): Boolean {
    val aspect = session.videoAspect
    if (aspect > 0f) return aspect <= 1f
    val sid = session.seriesId
    if (sid.all { it.isDigit() }) return true
    val pid = app.iduanju.core.plugin.PluginVideo.pluginId(sid)
    if (pid != null) {
        val type = app.iduanju.IdjApp.instance.plugins.manifest(pid)?.type
        if (type == app.iduanju.core.plugin.PluginType.shortdrama) return true
    }
    return false
}

// ── media session ───────────────────────────────────────────────────────────────────────────────────────

@Composable
internal fun PlayerMediaSessionEffects(session: PlayerSession, ctx: Context, label: String) {
    val media = androidx.compose.runtime.remember(session) {
        PlayerMediaSession(ctx, onPlayPause = { session.togglePlay() }, onNext = { session.next() }, onPrev = { session.prev() }, onSeekTo = { session.seekTo(it) })
    }
    DisposableEffect(media) { onDispose { media.release() } }
    val d = session.detail
    val title = if (session.channelList) session.episode?.title?.ifBlank { null } ?: d?.title.orEmpty() else d?.title.orEmpty()
    val subtitle = if (session.channelList) session.replay?.title ?: d?.title.orEmpty() else label
    val dur by rememberUpdatedState(session.clock)
    // One duration read per change, not per tick.
    val duration by androidx.compose.runtime.remember(session) { androidx.compose.runtime.derivedStateOf { dur.dur } }
    LaunchedEffect(media, title, subtitle, d?.cover, duration) {
        if (title.isNotEmpty() || subtitle.isNotEmpty()) media.updateMetadata(title, subtitle, d?.cover, duration)
    }
    val speed = if (session.holding) 2f else if (session.live) 1f else session.speed
    LaunchedEffect(media, session.playing, session.epIndex, session.hasPrev, session.hasNext, speed, session.seekTick) {
        if (session.detail != null) {
            val pos = runCatching { session.player.currentPosition.coerceAtLeast(0L) }.getOrDefault(0L)
            media.updatePlaybackState(session.playing, pos, speed, session.hasPrev, session.hasNext)
        }
    }
}
