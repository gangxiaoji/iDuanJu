package app.iduanju.ui.player

import android.app.Activity
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import app.iduanju.BuildConfig
import app.iduanju.PipHost
import app.iduanju.ui.UiEvidence
import app.iduanju.ui.components.DS
import app.iduanju.ui.components.LocalLayoutMetrics
import app.iduanju.ui.components.MiniButton
import app.iduanju.ui.components.GlassBackdropState
import app.iduanju.ui.theme.IdjDarkColors
import app.iduanju.ui.theme.IdjTheme
import kotlinx.coroutines.delay

/**
 * The player of the app: short drama, long video, TVBox VOD, TVBox live and (with [queue]) novel video books.
 *
 * [startEp] is the episode number (`HGEpisode.ep`), the channel number of live lists. Playback itself lives in
 * [PlayerSession], which survives recompositions and rotation; this composable only lays out surface, gestures, chrome
 * and panels and never reads the clock, so playback ticks do not recompose it.
 */
@Composable
fun PlayerScreen(seriesId: String, startEp: Int, onBack: () -> Unit, queue: VideoQueueSession? = null, onSwitchSeries: (String) -> Unit = {}, homeFolderOrigin: app.iduanju.data.HomeFolderPlaybackOrigin? = null) {
    // The player is dark in both themes.
    IdjTheme(dark = true) {
        PlayerContent(seriesId, startEp, onBack, queue, onSwitchSeries, inline = false, homeFolderOrigin = homeFolderOrigin, modifier = Modifier.fillMaxSize())
    }
}

/** Same playback engine in a bounded detail-page surface; it never takes over orientation or system bars. */
@Composable
fun InlinePlayer(
    seriesId: String,
    startEp: Int,
    lineId: String? = null,
    modifier: Modifier = Modifier,
    onSwitchSeries: (String) -> Unit = {},
    onLineIndexChanged: ((Int) -> Unit)? = null,
    homeFolderOrigin: app.iduanju.data.HomeFolderPlaybackOrigin? = null,
) {
    IdjTheme(dark = true) {
        PlayerContent(seriesId, startEp, onBack = {}, queue = null, onSwitchSeries = onSwitchSeries, inline = true, lineId = lineId, onLineIndexChanged = onLineIndexChanged, homeFolderOrigin = homeFolderOrigin, modifier = modifier)
    }
}

@Composable
private fun PlayerContent(
    seriesId: String,
    startEp: Int,
    onBack: () -> Unit,
    queue: VideoQueueSession?,
    onSwitchSeries: (String) -> Unit,
    inline: Boolean,
    lineId: String? = null,
    onLineIndexChanged: ((Int) -> Unit)? = null,
    homeFolderOrigin: app.iduanju.data.HomeFolderPlaybackOrigin? = null,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val activity = ctx as? Activity
    val scope = rememberCoroutineScope()
    val metrics = LocalLayoutMetrics.current
    val dims = remember(metrics) { PlayerDimens(metrics) }
    val inPip by PipHost.isInPip

    val session = remember(seriesId, queue?.player, homeFolderOrigin) { PlayerSession(ctx.applicationContext, seriesId, startEp, queue, scope, startLineId = lineId, homeFolderOrigin = homeFolderOrigin) }
    val ui = remember(seriesId) { PlayerUi(ctx.applicationContext) }
    var inlineFullscreen by remember(seriesId) { mutableStateOf(false) }
    var restoreManualLandscape by remember(seriesId) { mutableStateOf<Boolean?>(null) }
    val enhance = remember(session) { EnhanceState(ctx.applicationContext, session) }
    val nextDrama = remember(session) { NextDramaController(ctx.applicationContext, session) }
    val hud = remember { GestureHud() }
    val seekPreview = remember { SeekPreviewState() }
    val pip = remember(session, activity) { PlayerPip(ctx, activity, session, ui) }
    val switchSeries by rememberUpdatedState(onSwitchSeries)
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val enterInlineFullscreen = {
        if (inline && !inlineFullscreen) {
            restoreManualLandscape = ui.manualLandscape
            ui.panel = null
            ui.channelDrawer = false
            ui.showChrome = true
            inlineFullscreen = true
            val portraitMedia = isPortraitMedia(session)
            setLandscape(activity, ui, !portraitMedia, lockPortraitAutoRotate = !dims.tablet && portraitMedia)
        }
    }
    val exitInlineFullscreen = {
        if (inlineFullscreen) {
            val restoreManual = restoreManualLandscape
            ui.manualLandscape = restoreManual
            restoreManualLandscape = null
            // Restore the requested orientation BEFORE the fullscreen dialog
            // leaves: flipping inlineFullscreen first would strand the saved
            // landscape request (embedded effects never restore) and the
            // underlying stage would compose rotated (boss 10:12 fig2 class).
            if (restoreManual == null) {
                restoreOrientationBeforePlayerLeave(activity, inline = false)
            } else {
                requestOrientation(activity, ui.locked, restoreManual, lockPortraitAutoRotate = !dims.tablet && isPortraitMedia(session))
            }
            inlineFullscreen = false
            ui.showChrome = true
            ui.panel = null
            ui.channelDrawer = false
        }
    }
    // Leaving the full-screen player for the page underneath (boss 10:12 fig2):
    // restore the default orientation FIRST, then navigate. Previously the
    // restore only ran in PlayerWindowEffects.onDispose, i.e. after the pop had
    // already composed the detail page inside the still-landscape window
    // (player fade-out 160ms over a popEnter=None detail), flashing the rotated
    // washed frame before the system rotated back. Content-forced landscape
    // (manualLandscape == null) had no back interceptor at all, and TopBar's
    // back called onBack directly — both now restore first.
    val exitPlayer = {
        restoreOrientationBeforePlayerLeave(activity, inline)
        onBack()
    }
    DisposableEffect(inline, inlineFullscreen) {
        val immersive = !inline || inlineFullscreen
        if (immersive) app.iduanju.IdjApp.instance.musicPlayer.enterImmersive("video")
        onDispose { if (immersive) app.iduanju.IdjApp.instance.musicPlayer.leaveImmersive("video") }
    }
    DisposableEffect(session, lifecycleOwner, activity) {
        session.beforePrepare = { enhance.sync(activity); enhance.install() }
        session.onEffectFailure = { enhance.onFailure() }
        session.onFinalEnded = { nextDrama.onFinalEnded() }
        session.hasSurface = { enhance.textureView?.isAvailable == true }
        session.inForeground = {
            val pipNow = PipHost.isInPip.value || activity.isInPipMode()
            pipNow || lifecycleOwner.lifecycle.currentState.isAtLeast(
                if (inline) androidx.lifecycle.Lifecycle.State.RESUMED else androidx.lifecycle.Lifecycle.State.STARTED,
            )
        }
        nextDrama.onSwitchSeries = { switchSeries(it) }
        session.start()
        onDispose { session.release() }
    }
    LaunchedEffect(queue?.index, queue?.loading, queue?.failure, queue?.detail) { queue?.let(session::onQueue) }
    LaunchedEffect(session.fixture) {
        if (!session.fixture) return@LaunchedEffect
        if (!inline && UiEvidence.landscape) setLandscape(activity, ui, true)
        if (UiEvidence.switchEpisode) { delay(6_000); session.next() }
    }

    val label = rememberEpisodeLabel(session, startEp)
    DisposableEffect(lifecycleOwner, session, activity) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_PAUSE, androidx.lifecycle.Lifecycle.Event.ON_STOP -> {
                    val pipNow = PipHost.isInPip.value || activity.isInPipMode()
                    val pauseNow = if (inline) event == androidx.lifecycle.Lifecycle.Event.ON_PAUSE else event == androidx.lifecycle.Lifecycle.Event.ON_STOP
                    if (pauseNow && !pipNow && !session.queued && !PlayerPrefs.getBackgroundPlay(ctx)) {
                        session.pauseForBackground()
                    }
                }
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> { pip.reclaim(); session.syncPlayingState() }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(inPip) { if (!inPip) session.syncPlayingState() }
    PlayerWindowEffects(session, ui, enhance, activity, ctx, dims.landscape, dims.tablet, embedded = inline && !inlineFullscreen)
    // System back in content-forced landscape (no manual override, so the
    // manual-landscape interceptor in PlayerWindowEffects stays disabled):
    // restore portrait first, then leave — same order as TopBar's exitPlayer.
    BackHandler(enabled = !inline && !inPip && !ui.locked && dims.landscape && ui.manualLandscape != true && ui.panel == null && !ui.channelDrawer) {
        restoreOrientationBeforePlayerLeave(activity, inline = false)
        onBack()
    }
    BackHandler(enabled = inlineFullscreen, onBack = exitInlineFullscreen)
    PlayerMediaSessionEffects(session, ctx, label)
    // 内嵌播放器（含内嵌全屏弹窗）同样要装画中画：否则回桌面没人触发自动进画中画，
    // 手动进画中画后播放/暂停广播也无人接收（1.0.61 前 !inline 门限就是这两处坏的根源）。
    pip.Effects(inPip)
    nextDrama.Effects(paused = ui.panel != null)

    LaunchedEffect(inline, startEp, lineId, session.detail) {
        if (!inline || session.detail == null) return@LaunchedEffect
        val requestedLine = lineId?.let { id -> session.lines.indexOfFirst { it.id == id && it.episodes.isNotEmpty() } } ?: -1
        if (requestedLine >= 0 && requestedLine != session.currentLineIndex) session.selectLine(requestedLine)
        val requestedEpisode = session.episodes.indexOfFirst { it.ep == startEp }
        if (requestedEpisode >= 0 && requestedEpisode != session.epIndex) session.select(requestedEpisode)
    }

    // 会话里的当前线是权威：自动切线、或内嵌全屏里的手动切线后，立刻推回详情页同步它的
    // lineIndex（高亮/选集/回传 lineId 随之跟到新源）。回传后上面的 effect 按新 lineId 核对，
    // 请求线与当前线一致就不再触发切线，不会打回去；详情页手点源仍走上面的 effect 正常切。
    LaunchedEffect(session.currentLineIndex, session.detail) {
        // 详情还没加载完时 currentLineIndex 只是初始 0，不是权威当前线：这时回传会把详情页
        // 已按 preferredLine 恢复好的选中改回第一条（重进压回首源的另一半根源）。
        if (session.detail == null) return@LaunchedEffect
        onLineIndexChanged?.invoke(session.currentLineIndex)
    }

    // First-frame handoff never outlives two seconds.
    LaunchedEffect(session.handoff) { if (session.handoff != null) { delay(2_000); session.handoff = null } }
    val scrubbing by remember { derivedStateOf { seekPreview.active } }
    LaunchedEffect(ui.showChrome, session.playing, ui.panel, scrubbing, ui.channelDrawer) {
        if (ui.showChrome && session.playing && ui.panel == null && !scrubbing && !ui.channelDrawer && !(BuildConfig.DEBUG && UiEvidence.keepChrome)) { delay(4_000); ui.showChrome = false }
    }
    // Leaving landscape closes the drawer; the panel takes over in portrait.
    LaunchedEffect(dims.landscape) { if (!dims.landscape) ui.channelDrawer = false }
    // Live streams do not expose playback speed controls.
    LaunchedEffect(session.live) { if (session.live && ui.panel == PlayerPanel.Speed) ui.panel = null }

    val stageInline = inline && !inlineFullscreen
    val padCapable = !inline && !inPip && dims.tablet && dims.landscape && metrics.widthDp >= 840 && !session.channelList && isPortraitMedia(session) && session.detail != null
    val playerStage: @Composable (Modifier) -> Unit = { stageModifier -> PlayerStage(session, ui, enhance, nextDrama, hud, seekPreview, dims, inPip, label, activity, padCapable, stageInline, if (inlineFullscreen) exitInlineFullscreen else exitPlayer, { pip.enter() }, onSwitchSeries, {
            val text = if (session.channelList) session.episode?.title.orEmpty() else session.detail?.title.orEmpty()
            if (text.isNotEmpty()) {
                // 泛型 getSystemService(Class) 是 API 23 才有的，Android 5 上要用字符串版本
                val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                cm?.setPrimaryClip(android.content.ClipData.newPlainText("title", text))
                session.hint = if (session.channelList) "已复制频道名" else "已复制剧名"
            }
        }, stageModifier, inlinePlayer = inline, inlineFullscreen = inlineFullscreen,
        onToggleFullscreen = { if (inlineFullscreen) exitInlineFullscreen() else enterInlineFullscreen() }) }
    if (inline) {
        val ratio = session.videoAspect.takeIf { it.isFinite() && it > 0f }?.coerceIn(0.45f, 2.4f)
            ?: if (isPortraitMedia(session)) 9f / 16f else 16f / 9f
        Box(
            modifier.fillMaxWidth().aspectRatio(ratio).background(Color.Black).clipToBounds()
                .testTag("player.inline.surface.$seriesId"),
        ) {
            if (!inlineFullscreen) playerStage(Modifier.fillMaxSize())
        }
        if (inlineFullscreen) {
            Dialog(
                onDismissRequest = exitInlineFullscreen,
                properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnClickOutside = false),
            ) {
                FullscreenDialogWindowEffects()
                Box(Modifier.fillMaxSize().background(Color.Black).testTag("player.inline.fullscreen.$seriesId")) {
                    // The dialog only moves the stage; PlayerContent and its PlayerSession stay mounted underneath.
                    playerStage(Modifier.fillMaxSize())
                }
            }
        }
    } else {
        Row(modifier.fillMaxSize().background(Color.Black)) {
            playerStage(Modifier.weight(1f).fillMaxHeight())
            if (padCapable && ui.padDrawerOpen) PadDrawer(session, ui, onSwitchSeries)
        }
    }
}

/** `isInPictureInPictureMode` 是 API 24 的查询；更低版本没有画中画，一律视为未进入。 */
private fun Activity?.isInPipMode(): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return false
    return this?.isInPictureInPictureMode == true
}

@Composable
private fun FullscreenDialogWindowEffects() {
    val view = LocalView.current
    androidx.compose.runtime.SideEffect {
        (view.parent as? DialogWindowProvider)?.window?.let { window ->
            WindowCompat.setDecorFitsSystemWindows(window, false)
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = false
                isAppearanceLightNavigationBars = false
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(WindowInsetsCompat.Type.systemBars())
            }
        }
    }
}

@Composable
private fun PlayerStage(
    session: PlayerSession, ui: PlayerUi, enhance: EnhanceState, nextDrama: NextDramaController, hud: GestureHud, seekPreview: SeekPreviewState, dims: PlayerDimens,
    inPip: Boolean, label: String, activity: Activity?, padCapable: Boolean, inline: Boolean, onBack: () -> Unit, onPip: () -> Unit, onSwitchSeries: (String) -> Unit, onCopyTitle: () -> Unit, modifier: Modifier,
    inlinePlayer: Boolean = inline, inlineFullscreen: Boolean = false, onToggleFullscreen: () -> Unit = {},
) {
    BoxWithConstraints(modifier.background(Color.Black).clipToBounds()) {
        val aspect = if (constraints.maxHeight > 0) constraints.maxWidth.toFloat() / constraints.maxHeight else 0.5625f
        val height = constraints.maxHeight.toFloat()
        val chromeProfile = playerChromeProfile(inlinePlayer, inlineFullscreen, aspect, maxWidth.value, maxHeight.value)
        val baseDensity = LocalDensity.current
        val chromeDensity = remember(baseDensity, chromeProfile) {
            Density(baseDensity.density * chromeProfile.densityScale, baseDensity.fontScale)
        }
        // Never wrap live video + danmaku in a full-screen offscreen backdrop; player chrome uses smoked translucent surfaces.
        val backdrop: GlassBackdropState? = null
        Box(Modifier.fillMaxSize()) {
            if (padCapable) {
                val haloCover = session.detail?.cover.orEmpty()
                if (haloCover.isNotEmpty()) {
                    app.iduanju.ui.components.BlurredCover(haloCover, Modifier.fillMaxSize().scale(1.25f), alpha = 0.24f)
                    Box(
                        Modifier.fillMaxSize().background(
                            Brush.radialGradient(listOf(Color.Black.copy(0.20f), Color.Black.copy(0.86f))),
                        ),
                    )
                }
            }
            PlayerSurface(session, ui, enhance, aspect, height, nextDrama, Modifier.fillMaxSize())
            DanmakuLayer(session, ui, dims, inPip, embedded = inlinePlayer && !inlineFullscreen)
        }
        GestureLayer(session, ui, hud, nextDrama, activity, inPip, dims.landscape, Modifier.fillMaxSize())
        if (inPip) return@BoxWithConstraints

        PlayerStatus(session, backdrop)
        CompositionLocalProvider(LocalDensity provides chromeDensity) {
            Box(Modifier.fillMaxSize()) {
                hud.Overlay(true, Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = if (dims.landscape) 54.dp else 62.dp))

                val chromeOn = ui.showChrome && !ui.locked
                val fade = animateFloatAsState(if (ui.showChrome || ui.panel != null) 1f else 0f, DS.panel(), label = "chrome")
                val alpha = { fade.value }
                // Composed only while visible or fading, so a hidden HUD costs nothing.
                val present by remember { derivedStateOf { fade.value > 0.005f } }
                if (present) {
                    val locked by rememberUpdatedState(ui.locked)
                    val danmakuOpen by rememberUpdatedState(ui.panel == PlayerPanel.Danmaku)
                    ChromeScrims({ if (locked) 0f else fade.value }, { if (locked || danmakuOpen) 0f else fade.value }, dims)
                    if (!inline && !ui.locked) TopBar(session, ui, enhance, dims, label, chromeOn, padCapable, alpha, onBack, onPip)
                    if (!ui.locked && ui.panel != PlayerPanel.Danmaku) BottomConsole(
                        session, ui, dims, label, chromeOn, seekPreview, backdrop, alpha,
                        // Embedded playback enters a same-session fullscreen window; fullscreen playback exits back to detail.
                        canToggleOrientation = inlinePlayer || inlineFullscreen || (!inline && canTogglePlayerOrientation(dims.tablet, dims.landscape, ui.manualLandscape)),
                        onOrientation = {
                            if (inlinePlayer || inlineFullscreen) onToggleFullscreen()
                            else setLandscape(activity, ui, !dims.landscape, !dims.tablet && isPortraitMedia(session))
                        },
                        inline = inlinePlayer,
                        fullscreen = inlineFullscreen,
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }
                // Lock on the left edge (landscape / tablet); while locked it is the only control (kept even if the device
                // rotated to phone portrait while locked, so it can always be undone).
                if (!inline && (dims.wide || ui.locked) && ui.panel == null && present) Box(Modifier.align(Alignment.CenterStart).padding(start = dims.pad).graphicsLayer { this.alpha = fade.value }) {
                    CircleBtn(if (ui.locked) Icons.Filled.Lock else Icons.Filled.LockOpen, if (ui.locked) "解锁" else "锁屏", ui.showChrome, dims.button, dims.buttonIcon,
                        tint = if (ui.locked) IdjDarkColors.accent else Color.White) {
                        ui.locked = !ui.locked
                        ui.showChrome = true
                        session.hint = if (ui.locked) "已锁定屏幕" else "已解锁"
                    }
                }
                val ready = session.status.isEmpty() && session.error == null && session.firstFrame
                CenterTransport(
                    session,
                    dims,
                    ui.showChrome && ready && !session.centerSuppressed && !ui.locked && ui.panel == null && !ui.channelDrawer && !nextDrama.countdownOn && !session.holding,
                    backdrop,
                    Modifier.align(Alignment.Center),
                )
                // Immersive playback stays completely clean; timeline is shown only when full controls are visible.
                // Floating seek-bar thumbnail above the thumb while scrubbing; draw-only, no touches.
                if (!session.live) SeekPreviewOverlay(state = seekPreview, extractor = session.seekExtractor, durationProvider = { session.clock.dur },
                    coverUrl = session.detail?.cover.orEmpty(), portraitVideo = isPortraitMedia(session))
                nextDrama.CountdownCard(!ui.locked, ui.panel != null, backdrop, Modifier.align(Alignment.Center).padding(horizontal = 24.dp))
                if (session.channelList) ChannelDrawer(session, ui, dims, ui.channelDrawer && !ui.locked, backdrop, Modifier.align(Alignment.CenterEnd))
                PanelHost(session, ui, enhance, nextDrama, dims, inPip, null, onSwitchSeries, onCopyTitle)
            }
        }
    }
}

/** Comments: lanes under the top bar / cutout, never into the bottom controls. */
@Composable
private fun DanmakuLayer(session: PlayerSession, ui: PlayerUi, dims: PlayerDimens, inPip: Boolean, embedded: Boolean = false) {
    val preview = ui.panel == PlayerPanel.Danmaku
    val ep = session.episode
    val rawTop = with(LocalDensity.current) { WindowInsets.statusBars.getTop(this).toDp() }
    var top by remember { mutableStateOf(0.dp) }
    if (rawTop > top) top = rawTop
    if (inPip || session.channelList || !(preview || (ui.danmaku && ep != null && session.danmakuCapable))) return
    DanmakuOverlay(
        player = session.player,
        seriesId = session.seriesId,
        vid = ep?.vid.orEmpty(),
        // Embedded stages already sit below the status bar on the detail page and have no
        // top bar overlay, so lanes start at the stage top; a window-relative offset here
        // would push them into the middle of the short stage.
        laneTop = when {
            embedded -> 10.dp
            dims.landscape -> 16.dp
            else -> top + (if (dims.tablet) 60.dp else 48.dp)
        },
        bottomLimit = if (dims.landscape) 96.dp else 210.dp,
        previewActive = preview,
        externalUrl = session.danmakuUrl,
        externalLan = session.stream?.lan ?: true,
        externalHeaders = session.danmakuHeaders,
        inlineItems = session.danmakuItems,
        playing = session.playing,
    ) { android.util.Log.i("IDJ", "danmaku: $it") }
}

/** Large tablets in landscape with a portrait drama: frameless smoked-glass side drawer beside the ambient stage. */
@Composable
private fun PadDrawer(session: PlayerSession, ui: PlayerUi, onSwitchSeries: (String) -> Unit) {
    val d = session.detail ?: return
    val pc = IdjDarkColors
    Box(Modifier.width(340.dp).fillMaxHeight().background(Color(0xFF0E1015))) {
        if (d.cover.isNotEmpty()) {
            app.iduanju.ui.components.BlurredCover(d.cover, Modifier.fillMaxSize().scale(1.25f), alpha = 0.14f)
        }
        Box(Modifier.align(Alignment.CenterStart).width(1.dp).fillMaxHeight().background(Color.White.copy(0.10f)))
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(d.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val cur = (session.episode?.ep ?: 1)
                    val total = d.episodes.size
                    if (total > 1) {
                        Text("第 $cur / $total 集", color = Color.White.copy(0.56f), fontSize = 12.sp, maxLines = 1)
                    }
                }
                Spacer(Modifier.width(8.dp))
                MiniButton("收起") { ui.padDrawerOpen = false }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(0.08f)))
            Column(Modifier.weight(1f)) { EpisodesPanel(session, onPick = { session.select(it) }, onSeason = onSwitchSeries) }
            Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(0.08f)))
            Column(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("当前解码与音轨", color = Color.White.copy(0.54f), fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
                val t = session.tags
                Text(
                    listOfNotNull(t.res, t.range, t.codec, t.audio).joinToString(" · ").ifEmpty { "Media3 + FFmpeg 软解就绪" },
                    color = pc.accent,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
