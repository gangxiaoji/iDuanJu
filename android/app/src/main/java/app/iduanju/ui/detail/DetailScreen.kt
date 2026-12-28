package app.iduanju.ui.detail

import android.Manifest
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBackIos
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.PlaylistAddCheck
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.iduanju.IdjApp
import app.iduanju.core.hongguo.HGDetailBlock
import app.iduanju.core.hongguo.HGEpisode
import app.iduanju.core.hongguo.HGSeries
import app.iduanju.core.hongguo.HGSeriesDetail
import app.iduanju.core.hongguo.HGStream
import app.iduanju.core.hongguo.HGStreamKind
import app.iduanju.data.HomeFolderPlaybackOrigin
import app.iduanju.data.VideoDownloadState
import app.iduanju.data.VideoDownloadTask
import app.iduanju.data.WatchProgress
import app.iduanju.data.switchedSourceProgress
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import app.iduanju.ui.components.*
import app.iduanju.ui.home.progressForHomeFolder
import app.iduanju.ui.home.visibleHomeProgressForSource
import app.iduanju.ui.home.playbackOriginForHistoryWrite
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import app.iduanju.ui.Routes
import app.iduanju.ui.player.PlayerSources
import app.iduanju.ui.theme.IdjThemeColors
import androidx.core.graphics.drawable.toBitmap
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.SuccessResult
import coil.request.ImageRequest
import coil.size.Dimension
import coil.size.Scale
import coil.size.Size
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Same as iOS/spec: groups of 30 (≤300), 50 (≤600), 60; tablet portrait uses 50 per tab so 10-col grids fill naturally. */
object EpisodeGroups {
    fun size(total: Int, groupLimit: Int = 30) = when {
        total <= groupLimit -> maxOf(total, 1)
        total <= 300 -> groupLimit
        total <= 600 -> maxOf(groupLimit, 50)
        else -> 60
    }
    fun ranges(total: Int, groupLimit: Int = 30): List<IntRange> {
        if (total <= 0) return emptyList()
        val g = size(total, groupLimit)
        if (total <= g) return listOf(0 until total)
        return (0 until total step g).map { it..minOf(it + g - 1, total - 1) }
    }
    fun label(r: IntRange, eps: List<HGEpisode>): String {
        val a = eps.getOrNull(r.first)?.ep ?: (r.first + 1); val b = eps.getOrNull(r.last)?.ep ?: (r.last + 1)
        return if (a == b) "$a" else "$a-$b"
    }
    /** Range index containing [episodeIndex] (0-based list index); out-of-range/empty -> 0. */
    fun indexOfEpisode(total: Int, episodeIndex: Int, groupLimit: Int = 30): Int {
        if (total <= 0 || episodeIndex !in 0 until total) return 0
        return ranges(total, groupLimit).indexOfFirst { episodeIndex in it }.coerceAtLeast(0)
    }
    /** Position of [group] in the displayed tab order (forward, or reversed when descending). */
    fun displayIndex(group: Int, reversed: Boolean, rangeCount: Int): Int {
        if (rangeCount <= 0) return 0
        val g = group.coerceIn(0, rangeCount - 1)
        return if (reversed) rangeCount - 1 - g else g
    }
    /** Group behind displayed tab position [displayIndex] (inverse of [displayIndex]). */
    fun groupAtDisplayIndex(displayIndex: Int, reversed: Boolean, rangeCount: Int): Int {
        if (rangeCount <= 0) return 0
        val k = displayIndex.coerceIn(0, rangeCount - 1)
        return if (reversed) rangeCount - 1 - k else k
    }
}

/**
 * Cinema Editorial Detail Screen (1:1 parity with redesigned iOS DramaDetailView):
 * - Adaptive 3:4 portrait hero vs 16:9 widescreen hero (proper statusBarsPadding, never flashes wrong source).
 * - Inline high-density stats row (no broken 1/3-width card; zero height when empty).
 * - High-contrast primary Play pill (with embedded resume progress bar) + coral-red circular Heart + Share button.
 * - Compact 2-row episode preview + full modal episode drawer Sheet (reveals 系列 & 演员 on first screen).
 * - Real Haze backdrop blur on pinned header.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailScreen(seriesId: String, onBack: () -> Unit, onOpenSeries: (String) -> Unit = {}, homeFolderOrigin: app.iduanju.data.HomeFolderPlaybackOrigin? = null, navEntryId: String? = null) {
    val c = IdjThemeColors
    val ia = IdjApp.instance
    val lib = ia.library
    // 海报版：详情页不再内嵌播放器。当前季 sid 与文件夹来源用 saveable 保存——进全屏
    // 播放器后本页移出组合、返回时重建，靠它停在离开时的季；播放器内切季再靠
    // DetailReturnHint 一次性提示带回（按本导航条目 id 只取一次，见 returnTargetSid）。
    var activeSid by rememberSaveable(seriesId) { mutableStateOf(seriesId) }
    val returnTargetSid = remember(seriesId, navEntryId) { DetailReturnHint.take(navEntryId) }
    LaunchedEffect(returnTargetSid) {
        if (returnTargetSid != null) activeSid = returnTargetSid
    }
    var originFolderId by rememberSaveable(seriesId) { mutableStateOf(homeFolderOrigin?.folderId.orEmpty()) }
    var originAdult by rememberSaveable(seriesId) { mutableStateOf(homeFolderOrigin?.adult == true) }
    val activeHomeFolderOrigin = originFolderId.takeIf { it.isNotBlank() }?.let { HomeFolderPlaybackOrigin(it, originAdult) }
    val switchActive: (String, HomeFolderPlaybackOrigin?) -> Unit = { targetSid, targetOrigin ->
        activeSid = targetSid
        targetOrigin?.takeIf { it.folderId.isNotBlank() }?.let { originFolderId = it.folderId; originAdult = it.adult }
    }
    val navigate = app.iduanju.ui.LocalNavigate.current
    var d by remember(seriesId) { mutableStateOf<HGSeriesDetail?>(null) }
    var err by remember(seriesId) { mutableStateOf<String?>(null) }
    var errorCode by remember(seriesId) { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var switchSourceOpen by remember { mutableStateOf(false) }
    var downloadOpen by remember { mutableStateOf(false) }
    var nestedLoadingMore by remember(activeSid) { mutableStateOf(false) }
    var nestedLoadError by remember(activeSid) { mutableStateOf<String?>(null) }
    var verifyingSite by remember(activeSid) { mutableStateOf(false) }
    val detailScope = rememberCoroutineScope()
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { app.iduanju.data.VideoDownloadStore.init(ctx) }
    val downloadTasks by app.iduanju.data.VideoDownloadStore.tasks.collectAsState()

    val availableSwitchSources = remember(activeSid, ia.plugins.plugins.toList(), ia.cms.sites.toList(), ia.cms.adultUnlocked, ia.tvbox.activeRepo) {
        collectSwitchableSources(ia, activeSid)
    }
    val canSwitchSource = availableSwitchSources.isNotEmpty() && d?.isLive != true

    LaunchedEffect(activeSid, reload) {
        err = null
        errorCode = null
        try {
            if (app.iduanju.BuildConfig.DEBUG && activeSid in listOf("ui-color-bars", "ui-detail-sparse", "ui-detail-full")) {
                d = HGSeriesDetail(
                    seriesId = activeSid, title = "本地界面测试 · 非真实片源",
                    desc = "此页面使用明确标注的本地样例数据，用于检查详情页的排版、折叠、选集和滚动吸顶，不代表真实片源服务。".repeat(4),
                    author = "界面验证", totalEps = 48,
                    episodes = (1..48).map { HGEpisode(it, "fixture-$it", 60, "测试第 $it 集") },
                    tags = listOf("本地样例", "排版验证"), favoriteCount = 403000,
                    rating = if (activeSid == "ui-detail-sparse") 0.0 else 8.6,
                    ratingCount = if (activeSid == "ui-detail-sparse") "" else "1.2万",
                    hotText = if (activeSid == "ui-detail-sparse") "" else "512万",
                    source = "本地样例",
                    relatedSeries = (1..3).map { HGSeries(seriesId = if (it == 1) activeSid else "sample-$it", title = "本地系列样例 $it", episodeCount = 48) },
                    cast = (1..5).map { app.iduanju.core.hongguo.HGCelebrity(id = "sample-$it", name = "样例演员 $it", role = "饰 样例") },
                    recommendations = if (activeSid == "ui-color-bars") listOf(
                        HGSeries(seriesId = "ui-inline-related-1", title = "本地推荐样例", subtitle = "2:05", author = "界面验证", playCount = 12_345L),
                    ) else emptyList(),
                )
            } else {
                val base = app.iduanju.data.Catalog.load(activeSid)
                d = base
                if (app.iduanju.data.Catalog.isHongguo(activeSid) && base.cast.isEmpty() && base.tags.isEmpty()) {
                    val enriched = withContext(Dispatchers.IO) { app.iduanju.data.Catalog.enrich(activeSid, base) }
                    if (enriched != null && d?.seriesId == enriched.seriesId) d = enriched
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            errorCode = (e as? app.iduanju.core.util.ProviderException)?.code
            err = e.message ?: "加载失败"
        }
    }
    val loadMoreNested: () -> Unit = {
        val current = d
        val targetSid = activeSid
        if (current != null && current.nestedHasMore && !nestedLoadingMore) {
            nestedLoadingMore = true
            nestedLoadError = null
            detailScope.launch {
                try {
                    val updated = withContext(Dispatchers.IO) {
                        app.iduanju.data.Catalog.loadNestedNextPage(targetSid, current)
                    }
                    if (activeSid == targetSid && d?.seriesId == current.seriesId) d = updated
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    nestedLoadError = e.message ?: "加载失败"
                } finally {
                    if (activeSid == targetSid) nestedLoadingMore = false
                }
            }
        }
    }
    val verifyCloudflare: () -> Unit = {
        val targetSid = activeSid
        val pluginId = app.iduanju.core.plugin.PluginVideo.pluginId(targetSid)
        if (pluginId != null && !verifyingSite) {
            verifyingSite = true
            detailScope.launch {
                try {
                    val completed = withContext(Dispatchers.IO) { ia.plugins.verifyCloudflare(pluginId) }
                    if (completed && activeSid == targetSid) reload++
                    else if (!completed && activeSid == targetSid) err = "验证未完成，可再次点击「立即验证」"
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    err = e.message ?: "验证失败"
                } finally {
                    verifyingSite = false
                }
            }
        }
    }
    val metrics = LocalLayoutMetrics.current
    val isExpanded = metrics.tier == SizeTier.Expanded
    val isTabletLandscape = isExpanded && metrics.isLandscape
    val isTabletPortrait = !metrics.isLandscape && metrics.tier != SizeTier.Compact
    val epGroupSize = if (isTabletPortrait) 50 else 30

    val resume = lib.progressForHomeFolder(activeSid, activeHomeFolderOrigin)
    var lineIndex by remember(activeSid) { mutableIntStateOf(0) }
    // 本地选中线按 preferredLine（上次记住的源）恢复；真正开播在全屏会话里按同一偏好选线，
    // 与这里恢复的结果一致，自动切源高亮跟随由全屏会话内的既有接线负责。
    LaunchedEffect(d, activeSid) {
        d?.lines?.let { ls ->
            lineIndex = app.iduanju.ui.player.StartLinePlanner.chooseIndex(
                ls.map { it.id to it.episodes.isNotEmpty() }, null, lib.preferredLine(activeSid), false,
            )
        }
    }
    val eps = remember(d, lineIndex) { d?.let { dd -> dd.lines.getOrNull(lineIndex)?.episodes?.takeIf { it.isNotEmpty() } ?: dd.episodes }.orEmpty() }
    val picker = remember(activeSid) { EpisodePickerState() }
    LaunchedEffect(eps, epGroupSize) {
        picker.group = EpisodeGroups.indexOfEpisode(eps.size, resume?.episodeIndex ?: -1, epGroupSize)
    }
    val selectLine: (Int) -> Unit = { i ->
        lineIndex = i
        d?.lines?.getOrNull(i)?.let { lib.setPreferredLine(activeSid, it.id) }
    }
    LaunchedEffect(eps, resume?.episodeNumber, activeSid) {
        if (eps.isEmpty() || !activeSid.all { it.isDigit() } || !IdjApp.instance.settings.prefetchEnabled) return@LaunchedEffect
        kotlinx.coroutines.delay(1_200)
        val ep = eps.firstOrNull { it.ep == resume?.episodeNumber } ?: eps.first()
        app.iduanju.ui.player.EpisodeCache.warm(ep, lib.preferredQuality(activeSid))
    }
    val scroll = rememberScrollState()
    LaunchedEffect(activeSid) { scroll.scrollTo(0) }
    LaunchedEffect(d) {
        if (d != null && app.iduanju.BuildConfig.DEBUG && app.iduanju.ui.UiEvidence.scroll) {
            kotlinx.coroutines.delay(1200)
            scroll.scrollTo((scroll.maxValue * 0.75).toInt())
        }
    }
    val density = LocalDensity.current
    val reduceMotion = LocalReduceMotion.current
    val pinThresholdPx = with(density) { 210.dp.toPx() }.coerceAtLeast(1f)
    val collapseProgress by remember(pinThresholdPx) {
        derivedStateOf { (scroll.value / pinThresholdPx).coerceIn(0f, 1f) }
    }
    val pinned by remember(pinThresholdPx) { derivedStateOf { scroll.value > pinThresholdPx } }
    var episodeDrawerOpen by remember { mutableStateOf(false) }
    val predictiveBackProgress = remember { Animatable(0f) }
    PredictiveBackHandler(enabled = !episodeDrawerOpen && !switchSourceOpen && !downloadOpen) { progressFlow ->
        try {
            progressFlow.collect { event ->
                predictiveBackProgress.snapTo(event.progress.coerceIn(0f, 1f))
            }
            // Keep final gesture progress through pop exit so the card does not snap back before leaving.
            onBack()
        } catch (_: kotlinx.coroutines.CancellationException) {
            predictiveBackProgress.animateTo(0f, tween(Motion.SHORT, easing = Motion.ContinuityEase))
        }
    }
    var actionsBottom by remember { mutableFloatStateOf(Float.MAX_VALUE) }
    val actionsThresholdPx = with(density) { 96.dp.toPx() }
    val actionsOut by remember(actionsThresholdPx) { derivedStateOf { actionsBottom < actionsThresholdPx } }

    val live = d?.isLive == true
    val resumeEp = resume?.let { r -> eps.firstOrNull { it.ep == r.episodeNumber } ?: eps.getOrNull(r.episodeIndex) }
    val startEp = (if (live && resume != null) eps.getOrNull(app.iduanju.core.tvbox.LiveKey(resume.episodeNumber, resume.episodeGroup, resume.episodeTitle).find(eps))?.ep else resumeEp?.ep ?: resume?.episodeNumber)
        ?: eps.firstOrNull()?.ep ?: 1
    // 追剧：看完新集（或打开新季详情）自动消更新角标。
    LaunchedEffect(activeSid, resume?.episodeNumber) {
        if (!live) ia.chase.clearWatched(activeSid, resume?.episodeNumber ?: 0)
    }
    // 本剧任务（观众口径：同源同剧名合并、跨季/跨 vid 也算同一部剧），锁定成人文件夹不可见。
    val detailVisibleDownloads = app.iduanju.ui.downloads.visibleDownloadTasks(
        downloadTasks, ia.cms.adultUnlocked,
        ia.settings.homeFolders.filter { it.adult }.map { it.id }.toSet(),
    )
    val currentSeriesKey = app.iduanju.ui.downloads.downloadSeriesKeyForSid(
        detailVisibleDownloads, activeSid, d?.title.orEmpty(),
    )
    val seriesDownloadTasks = app.iduanju.ui.downloads.tasksForSeriesKey(detailVisibleDownloads, currentSeriesKey)
    // 点下载只打开选集弹窗（已有任务时弹窗里也有「查看本剧下载」）；创建任务后留在详情页，
    // 靠常驻的本剧下载入口进剧内页，不自动跳走（老板 21:45 纠正口径）。
    val openDownloads: () -> Unit = {
        when {
            live -> GlassToast.show("直播内容不支持下载")
            eps.isEmpty() -> GlassToast.show("暂无可下载集数")
            else -> downloadOpen = true
        }
    }
    val openThisSeriesDownloads: () -> Unit = {
        navigate(app.iduanju.ui.Routes.downloadSeries(currentSeriesKey, startEp))
    }
    // 从剧内页点「下载更多集数」返回后自动重开选集弹窗。
    LaunchedEffect(activeSid, currentSeriesKey, eps.isNotEmpty()) {
        val req = app.iduanju.ui.downloads.DownloadSheetRequest
        if ((req.sid == activeSid || req.seriesKey == currentSeriesKey) && eps.isNotEmpty() && !live) {
            req.sid = null
            req.seriesKey = null
            downloadOpen = true
        }
    }
    // 海报版入口：主按钮、选集、选季直达内容与富内容视频块统一走既有全屏播放器路由，
    // 参数与旧内嵌一致（sid/集号、续播由会话按进度恢复、文件夹来源、记住的源与画质偏好）。
    val play: (String, Int) -> Unit = { s, ep ->
        if (s == activeSid && live) eps.firstOrNull { it.ep == ep }?.let { app.iduanju.data.Catalog.rememberChannel(s, app.iduanju.core.tvbox.LiveKey(ep, it.page.orEmpty(), it.title)) }
        val origin = if (s == activeSid) activeHomeFolderOrigin else {
            val target = lib.visibleHomeProgressForSource(s, activeHomeFolderOrigin)
            switchActive(s, target?.origin)
            target?.origin?.takeIf { it.folderId.isNotBlank() } ?: activeHomeFolderOrigin
        }
        navigate(Routes.player(s, ep, origin))
    }
    val switchSeason: (String) -> Unit = { targetSid ->
        if (targetSid != activeSid) {
            val target = lib.visibleHomeProgressForSource(targetSid, activeHomeFolderOrigin)
            episodeDrawerOpen = false
            d = null
            err = null
            errorCode = null
            switchActive(targetSid, target?.origin)
        }
    }
    val playTitle = when {
        live -> "观看直播"
        resume == null -> "开始播放"
        eps.size <= 1 -> "继续播放 " + clockText(resume.seconds)
        else -> "继续第 ${resumeEp?.ep ?: resume.episodeNumber} 集"
    }
    val resumeFraction = if (resume != null && !live) resume.fraction else 0f

    val detailInPip by app.iduanju.PipHost.isInPip
    // 海报版详情页没有内嵌播放器，不再有“内嵌进画中画整页只剩画面”的模式；
    // 画中画只发生在全屏播放器里（其接线未动）。布局分支恒走非 PiP 路径。
    val pipOnly = false
    val useTwoPane = isTabletLandscape && d != null
    val usePortraitEditorial = !useTwoPane && isTabletPortrait && d != null
    val isTabletLayout = useTwoPane || usePortraitEditorial
    val haze = remember { HazeState() }
    val detailBackdrop = rememberGlassBackdrop(c.bg)
    // Detail page ground is the plain page colour (boss 2026-12-25): the
    // whole-page poster wash was removed; the poster melts into c.bg by itself.
    val backCorner = if (reduceMotion) 0.dp else (24.dp * predictiveBackProgress.value)
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                val backP = predictiveBackProgress.value
                if (!reduceMotion && backP > 0.001f) {
                    val s = 1f - 0.14f * backP
                    scaleX = s
                    scaleY = s
                    translationX = size.width * 0.06f * backP
                    shape = RoundedCornerShape(backCorner)
                    clip = true
                }
            }
            .background(c.bg),
        contentAlignment = Alignment.TopCenter,
    ) {
        Box(
            Modifier.fillMaxSize()
                .glassBackdropSource(detailBackdrop, c.bg)
                .then(if (app.iduanju.ui.components.GlassRenderSafety.canUseHazeBlur) Modifier.hazeSource(haze) else Modifier),
            contentAlignment = Alignment.TopCenter,
        ) {
            when {
                useTwoPane -> {
                    val dd = d!!
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                        // Ambient Glass Stage: soft optical poster halo washing into the page ground.
                        if (!pipOnly) Box(Modifier.fillMaxSize().clipToBounds()) {
                            BlurredCover(dd.cover, Modifier.fillMaxSize().scale(1.18f), alpha = if (c.dark) 0.28f else 0.12f)
                            Box(
                                Modifier.fillMaxSize().background(
                                    Brush.verticalGradient(
                                        0f to c.bg.copy(alpha = 0.28f),
                                        0.52f to c.bg.copy(alpha = 0.84f),
                                        1f to c.bg,
                                    ),
                                ),
                            )
                        }
                        Row(
                            if (pipOnly) Modifier.fillMaxSize().background(Color.Black)
                            else Modifier
                                .widthIn(max = metrics.detailMaxWidth)
                                .fillMaxSize()
                                .statusBarsPadding()
                                .navigationBarsPadding()
                                .padding(top = 56.dp, start = metrics.pagePadding, end = metrics.pagePadding, bottom = 24.dp),
                            horizontalArrangement = Arrangement.spacedBy(32.dp),
                        ) {
                            Column(
                                if (pipOnly) Modifier.fillMaxSize()
                                else Modifier
                                    .weight(0.38f)
                                    .widthIn(min = 320.dp, max = 420.dp)
                                    .fillMaxHeight()
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                DetailPosterHero(
                                    d = dd,
                                    sid = activeSid,
                                    coverHint = dd.cover,
                                    titleHint = dd.title,
                                    startEp = startEp,
                                    eps = eps,
                                    playTitle = playTitle,
                                    resumeFraction = resumeFraction,
                                    canSwitchSource = canSwitchSource,
                                    onSwitchSource = { switchSourceOpen = true },
                                    onDownload = openDownloads,
                                    onPlay = play,
                                    showActions = true,
                                    topInset = false,
                                    horizontalPadding = 0.dp,
                                )
                            }
                            if (!pipOnly) Column(
                                Modifier
                                    .weight(0.62f)
                                    .fillMaxHeight()
                                    .verticalScroll(scroll)
                                    .padding(bottom = 48.dp),
                            ) {
                                DetailBody(
                                    d = dd,
                                    sid = activeSid,
                                    resume = resume,
                                    eps = eps,
                                    lineIndex = lineIndex,
                                    onLine = selectLine,
                                    picker = picker,
                                    onPlay = play,
                                    onOpenSeries = onOpenSeries,
                                    onSwitchSeason = switchSeason,
                                    onOpenAllEpisodes = { episodeDrawerOpen = true },
                                    playTitle = playTitle,
                                    resumeFraction = resumeFraction,
                                    startEp = startEp,
                                    canSwitchSource = canSwitchSource,
                                    onSwitchSource = { switchSourceOpen = true },
                                    onDownload = openDownloads,
                                    downloadEntry = {
                                        DetailDownloadEntry(seriesDownloadTasks, startEp) { openThisSeriesDownloads() }
                                    },
                                    showActions = false,
                                    nestedLoadingMore = nestedLoadingMore,
                                    nestedLoadError = nestedLoadError,
                                    onLoadMoreNested = loadMoreNested,
                                    onActions = { actionsBottom = it },
                                )
                            }
                        }
                    }
                }
                usePortraitEditorial -> {
                    val dd = d!!
                    Column(
                        if (pipOnly) Modifier.fillMaxSize().background(Color.Black)
                        else Modifier
                            .fillMaxSize()
                            .verticalScroll(scroll)
                            .statusBarsPadding()
                            .navigationBarsPadding()
                            .padding(top = 56.dp, bottom = 48.dp),
                    ) {
                        DetailPosterHero(
                            d = dd,
                            sid = activeSid,
                            coverHint = dd.cover,
                            titleHint = dd.title,
                            collapseProgress = if (reduceMotion) 0f else collapseProgress,
                            playTitle = playTitle,
                            resumeFraction = resumeFraction,
                            startEp = startEp,
                            eps = eps,
                            canSwitchSource = canSwitchSource,
                            onSwitchSource = { switchSourceOpen = true },
                            onDownload = openDownloads,
                            onPlay = play,
                            showActions = true,
                            topInset = false,
                            horizontalPadding = 24.dp,
                        )
                        if (!pipOnly) {
                        DetailDownloadEntry(seriesDownloadTasks, startEp, horizontalPadding = 24.dp) { openThisSeriesDownloads() }
                        DetailTagsRow(dd, inset = 24.dp)
                        DetailActorsRow(dd, activeSid, inset = 24.dp)
                        if (dd.relatedSeries.size > 1) {
                            SeasonRow(dd.relatedSeries, activeSid, switchSeason, inset = 24.dp)
                        }
                        if (dd.nestedItems.isNotEmpty() || dd.nestedHasMore) {
                            RichNestedListSection(
                                items = dd.nestedItems,
                                total = dd.nestedTotal,
                                hasMore = dd.nestedHasMore,
                                loadingMore = nestedLoadingMore,
                                loadError = nestedLoadError,
                                onLoadMore = loadMoreNested,
                                horizontalPadding = 24.dp,
                                onOpenSeries = onOpenSeries,
                            )
                        } else if (dd.blocks.isNotEmpty()) {
                            RichDetailBlocksSection(
                                blocks = dd.blocks,
                                fallbackTitle = dd.title,
                                fallbackPoster = dd.cover,
                                sourceName = dd.source,
                                horizontalPadding = 24.dp,
                                onPlay = play,
                            )
                        } else {
                            if (dd.desc.isNotEmpty()) {
                                Intro(dd.desc, horizontalPadding = 24.dp, topPadding = 20.dp, collapsedLines = 4)
                            }
                            EpisodeSection(
                                d = dd,
                                sid = activeSid,
                                resume = resume,
                                eps = eps,
                                lineIndex = lineIndex,
                                onLine = selectLine,
                                picker = picker,
                                onPlay = play,
                                onOpenAllEpisodes = { episodeDrawerOpen = true },
                                inset = 24.dp,
                                epCols = 10,
                                groupSize = epGroupSize,
                            )
                        }
                        if (dd.cast.isNotEmpty()) {
                            CastShelf(dd.cast, seriesId = activeSid, inset = 24.dp)
                        }
                        if (dd.recommendations.isNotEmpty()) {
                            RecommendationsShelf(dd.recommendations, dd.seriesId, onOpenSeries, inset = 24.dp)
                        }
                        }
                    }
                }
                else -> {
                    Column(
                        if (pipOnly) Modifier.fillMaxSize().background(Color.Black)
                        else Modifier
                            .then(if (metrics.detailMaxWidth != Dp.Unspecified) Modifier.widthIn(max = metrics.detailMaxWidth) else Modifier)
                            .fillMaxSize()
                            .verticalScroll(scroll)
                            .navigationBarsPadding()
                            .padding(bottom = 110.dp),
                    ) {
                        DetailPosterHero(
                            d = d,
                            sid = activeSid,
                            coverHint = remember(activeSid) { app.iduanju.data.Catalog.peekCover(activeSid) },
                            titleHint = remember(activeSid) { app.iduanju.data.Catalog.peekTitle(activeSid) },
                            collapseProgress = if (reduceMotion) 0f else collapseProgress,
                            startEp = startEp,
                            eps = eps,
                            playTitle = playTitle,
                            resumeFraction = resumeFraction,
                            canSwitchSource = canSwitchSource,
                            onSwitchSource = { switchSourceOpen = true },
                            onDownload = openDownloads,
                            onPlay = play,
                            showActions = false,
                            topInset = true,
                            horizontalPadding = 20.dp,
                        )
                        val dd = d
                        if (!pipOnly) when {
                            dd != null -> DetailBody(
                                d = dd,
                                sid = activeSid,
                                resume = resume,
                                eps = eps,
                                lineIndex = lineIndex,
                                onLine = selectLine,
                                picker = picker,
                                onPlay = play,
                                onOpenSeries = onOpenSeries,
                                onSwitchSeason = switchSeason,
                                onOpenAllEpisodes = { episodeDrawerOpen = true },
                                playTitle = playTitle,
                                resumeFraction = resumeFraction,
                                startEp = startEp,
                                canSwitchSource = canSwitchSource,
                                onSwitchSource = { switchSourceOpen = true },
                                onDownload = openDownloads,
                                downloadEntry = {
                                    DetailDownloadEntry(seriesDownloadTasks, startEp) { openThisSeriesDownloads() }
                                },
                                nestedLoadingMore = nestedLoadingMore,
                                nestedLoadError = nestedLoadError,
                                onLoadMoreNested = loadMoreNested,
                            ) { actionsBottom = it }
                            err != null -> Column(
                                Modifier.fillMaxWidth().padding(top = 12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                ErrorState(err!!, Modifier.fillMaxWidth()) { reload++ }
                                val pluginId = app.iduanju.core.plugin.PluginVideo.pluginId(activeSid)
                                if (errorCode == "E_CF_REQUIRED" && pluginId != null) {
                                    Button(onClick = verifyCloudflare, enabled = !verifyingSite) {
                                        if (verifyingSite) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                        else Text("立即验证")
                                    }
                                }
                            }
                            else -> Column(Modifier.padding(horizontal = 20.dp).padding(top = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                SkeletonBlock(Modifier.fillMaxWidth().height(50.dp), 25.dp)
                                repeat(3) { i -> SkeletonBlock(Modifier.fillMaxWidth(if (i == 2) 0.6f else 1f).height(15.dp), 4.dp) }
                            }
                        }
                    }
                }
            }
        }

        // Pinned glass nav header with smooth scroll-driven title collapse (transform/alpha only, zero relayout)
        val topBarTitleAlpha = when {
            useTwoPane -> 1f
            reduceMotion -> if (pinned) 1f else 0f
            else -> ((collapseProgress - 0.48f) / 0.42f).coerceIn(0f, 1f)
        }
        if (!detailInPip) Box(Modifier.fillMaxWidth().dsPinned(pinned || useTwoPane, haze)) {
            DSNavBar(
                d?.title ?: "",
                Modifier.statusBarsPadding().padding(bottom = 6.dp),
                titleAlpha = topBarTitleAlpha,
                leading = {
                    val onHero = !(pinned || isTabletLayout)
                    GlassIconButton(
                        Icons.AutoMirrored.Rounded.ArrowBackIos, "返回",
                        backdrop = null, size = 36.dp, iconSize = 18.dp,
                        dark = if (onHero) true else c.dark, fallbackAlpha = if (onHero) 0.34f else 0.72f,
                        onClick = onBack,
                    )
                },
            )
        }

        // Smooth floating bottom play bar once primary CTA scrolls out of view (phone only)
        AnimatedVisibility(
            !detailInPip && !isTabletLayout && d?.blocks.isNullOrEmpty() && d?.nestedItems.isNullOrEmpty() && eps.isNotEmpty() && actionsOut,
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(horizontal = 16.dp).padding(bottom = 6.dp),
            enter = Motion.riseEnter(reduceMotion),
            exit = Motion.riseExit(reduceMotion),
        ) {
            d?.let { dd ->
                DetailActionButtons(
                    sid = activeSid,
                    d = dd,
                    playTitle = playTitle,
                    resumeFraction = resumeFraction,
                    playEnabled = true,
                    showPlay = true,
                    canSwitchSource = canSwitchSource,
                    onSwitchSource = { switchSourceOpen = true },
                    onDownload = openDownloads,
                    onPlay = { play(activeSid, startEp) },
                    chaseOrigin = activeHomeFolderOrigin,
                    modifier = Modifier.fillMaxWidth().ymDockSurface(RoundedCornerShape(32.dp), shadowElevation = 18.dp, backdrop = detailBackdrop).padding(8.dp),
                    playHeight = 46.dp,
                    iconSize = 42.dp,
                    rowGap = 8.dp,
                    showLabels = false,
                    includeShare = false,
                    floating = true,
                )
            }
        }
    }

    // Full episode drawer sheet (when >12 episodes)
    val dd = d
    if (episodeDrawerOpen && dd != null && eps.isNotEmpty() && !detailInPip) {
        val drawerCols = when (metrics.tier) { SizeTier.Compact -> 5; SizeTier.Medium -> 8; SizeTier.Expanded -> 10 }
        val textual = remember(eps, activeSid) { !activeSid.all { it.isDigit() } && EpisodeNames.textual(eps) }
        val ranges = remember(eps.size, epGroupSize) { EpisodeGroups.ranges(eps.size, epGroupSize) }
        val g = picker.group.coerceIn(0, (ranges.size - 1).coerceAtLeast(0))
        val cells = remember(ranges, g, picker.reversed) { ranges.getOrNull(g)?.toList().orEmpty().let { if (picker.reversed) it.reversed() else it } }
        GlassBottomSheet(
            onDismissRequest = { episodeDrawerOpen = false },
            title = "全部选集（${eps.size}）",
            doneText = "完成",
            scroll = true,
        ) {
            Column(Modifier.fillMaxWidth().padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (dd.lines.size > 1) {
                    val drawerLineState = rememberLazyListState()
                    LaunchedEffect(lineIndex) { drawerLineState.animateScrollToItem(lineIndex.coerceIn(0, dd.lines.lastIndex)) }
                    LazyRow(state = drawerLineState, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        itemsIndexed(dd.lines, key = { i, l -> "$i:${l.id}" }) { i, l ->
                            ToneChip(l.name.ifBlank { "线路 ${i + 1}" }, i == lineIndex, count = l.episodes.size, enabled = l.episodes.isNotEmpty()) { selectLine(i) }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (ranges.size > 1) {
                        EpisodeRangeTabRow(ranges, eps, g, picker.reversed, Modifier.weight(1f)) { picker.group = it }
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    Spacer(Modifier.width(8.dp))
                    MoreLink(if (picker.reversed) "倒序" else "正序", Icons.Rounded.SwapVert) { picker.reversed = !picker.reversed }
                }
                EpisodeRows(
                    episodes = eps,
                    range = cells.filter { it in eps.indices },
                    columns = if (textual) textColumns(drawerCols) else drawerCols,
                    current = resume?.episodeIndex,
                    textual = textual,
                ) { idx ->
                    episodeDrawerOpen = false
                    play(activeSid, eps[idx].ep)
                }
            }
        }
    }

    if (switchSourceOpen && !detailInPip) {
        val currentTitle = (d?.title?.takeIf { it.isNotBlank() } ?: app.iduanju.data.Catalog.peekTitle(activeSid)).trim()
        val currentEpCount = d?.let { maxOf(it.totalEps, it.episodes.size) } ?: 0
        SwitchSourceSheet(
            currentSid = activeSid,
            currentSourceName = d?.source.orEmpty(),
            currentTitle = currentTitle,
            currentEpCount = currentEpCount,
            sources = availableSwitchSources,
            onDismiss = { switchSourceOpen = false },
            onSelect = { cand ->
                val curProg = lib.progressForHomeFolder(activeSid, activeHomeFolderOrigin)
                val target = lib.visibleHomeProgressForSource(cand.series.seriesId, activeHomeFolderOrigin)
                switchedSourceProgress(
                    current = curProg,
                    target = target?.progress,
                    targetSeriesId = cand.series.seriesId,
                    targetTitle = cand.series.title,
                    targetCover = cand.series.cover,
                    updatedAt = System.currentTimeMillis(),
                    origin = playbackOriginForHistoryWrite(
                        ia.settings.homeFolders, cand.series.seriesId,
                        target?.origin ?: activeHomeFolderOrigin,
                    ),
                )?.let(lib::record)
                app.iduanju.data.Catalog.rememberPreview(cand.series.seriesId, cand.series.title, cand.series.cover)
                switchSourceOpen = false
                d = null
                err = null
                switchActive(cand.series.seriesId, target?.origin)
            },
        )
    }

    if (downloadOpen && !detailInPip) {
        val ddDownload = d
        if (ddDownload != null) {
            app.iduanju.ui.downloads.DownloadEpisodeSheet(
                sid = activeSid,
                eps = eps,
                startEp = startEp,
                preferQuality = lib.preferredQuality(activeSid),
                onDismiss = { downloadOpen = false },
                onConfirm = { selected ->
                    downloadOpen = false
                    val targetSid = activeSid
                    val targetTitle = ddDownload.title
                    val targetCover = ddDownload.cover
                    val targetOrigin = activeHomeFolderOrigin
                    val targetLive = live
                    val targetPrefer = lib.preferredQuality(activeSid)
                    detailScope.launch {
                        val msg = app.iduanju.ui.player.VideoDownloads.enqueueEpisodes(
                            ctx, targetSid, targetTitle, targetCover, selected, targetOrigin, targetLive, targetPrefer,
                        )
                        // 留在详情页只提示；常驻入口随任务状态出现，点它才进剧内页。
                        GlassToast.show(msg, long = true)
                    }
                },
                existingCount = seriesDownloadTasks.size,
                existingTasks = seriesDownloadTasks,
                onViewDownloads = {
                    downloadOpen = false
                    openThisSeriesDownloads()
                },
            )
        }
    }
}

/** High-contrast primary CTA pill: crisp deep ink on light / luminous white on dark, with embedded resume progress line. */
@Composable
private fun PrimaryPlayButton(
    title: String,
    resumeFraction: Float,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    height: Dp = 50.dp,
    onClick: () -> Unit,
) {
    val c = IdjThemeColors
    // Phase 2: primary action joins the phase-1 unified teal tokens in both themes.
    val bg = c.accent
    val fg = c.onAccent
    // Long labels (继续第 183 集 / 继续播放 mm:ss) step down a notch as extra
    // headroom; the two-row DetailActionButtons layout gives the pill the full
    // width, so the text no longer ellipsizes beside the icon buttons (boss
    // 2026-12-26 开始播放只剩一字、2026-12-28 追剧钮加入后又挤成省略号).
    val titleSize = when {
        title.length <= 4 -> 15.5.sp
        title.length <= 7 -> 14.5.sp
        else -> 13.5.sp
    }
    Box(
        modifier
            .height(height)
            .clip(CircleShape)
            .background(bg)
            .pressClick(0.97f, enabled = enabled, label = title, onClick = onClick),
    ) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
        ) {
            Icon(Icons.Filled.PlayArrow, null, Modifier.size(18.dp), tint = fg)
            Text(title, color = fg, fontSize = titleSize, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
        }
        if (resumeFraction > 0.02f) {
            val barColor = fg
            Box(
                Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.5.dp).background(barColor.copy(alpha = 0.24f)),
            ) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(resumeFraction.coerceIn(0.06f, 1f)).background(barColor))
            }
        }
    }
}


/** 详情页主操作区两排版式（老板 2026-12-28 真机截图 A2460420：播放钮与五个图标同排被挤成省略号，
 * 此前 2026-12-26 也出现过 开始播放 只剩一个字）：播放主按钮单独占满一整行、文案完整显示；
 * 收藏/追剧/换源/分享/下载图标按钮另排一行均分并带小字标签，触控区达标。
 * [showPlay] 为假时（富内容块自带播放入口）只显示图标行；[includeShare]=false 供悬浮播放条复用（原悬浮条无分享）。 */
@Composable
private fun DetailActionButtons(
    sid: String,
    d: HGSeriesDetail,
    playTitle: String,
    resumeFraction: Float,
    playEnabled: Boolean,
    showPlay: Boolean,
    canSwitchSource: Boolean,
    onSwitchSource: () -> Unit,
    onDownload: () -> Unit,
    onPlay: () -> Unit,
    modifier: Modifier = Modifier,
    chaseOrigin: HomeFolderPlaybackOrigin? = null,
    playHeight: Dp = 50.dp,
    iconSize: Dp = 44.dp,
    rowGap: Dp = 10.dp,
    showLabels: Boolean = true,
    includeShare: Boolean = true,
    floating: Boolean = false,
) {
    Column(
        modifier,
        verticalArrangement = Arrangement.spacedBy(rowGap),
    ) {
        if (showPlay) {
            PrimaryPlayButton(playTitle, resumeFraction, playEnabled, Modifier.fillMaxWidth(), height = playHeight) { onPlay() }
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.Top,
        ) {
            DetailActionItem("收藏", showLabels, Modifier.weight(1f)) { Heart(sid, d, iconSize, floating = floating) }
            DetailActionItem("追剧", showLabels, Modifier.weight(1f)) { ChaseButton(sid, d, iconSize, floating = floating, origin = chaseOrigin) }
            if (canSwitchSource) {
                DetailActionItem("换源", showLabels, Modifier.weight(1f)) { SwitchSourceButton(iconSize, floating = floating) { onSwitchSource() } }
            }
            if (includeShare) {
                DetailActionItem("分享", showLabels, Modifier.weight(1f)) { ShareButton(d.title, iconSize) }
            }
            DetailActionItem("下载", showLabels, Modifier.weight(1f)) { DownloadButton(iconSize, floating = floating) { onDownload() } }
        }
    }
}

/** 图标钮 + 小字标签：标签只作可见提示，钮本身的点击与无障碍标签（收藏/追剧……）不变。 */
@Composable
private fun DetailActionItem(
    label: String,
    showLabel: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val c = IdjThemeColors
    Column(
        modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        content()
        if (showLabel) {
            Text(label, color = c.secondary, fontSize = 11.sp, maxLines = 1)
        }
    }
}


/** Immersive poster melt (1.0.86 geometry, tightened 2026-12-25): the phone
 * poster art extends a SHORT [posterBlendHeight] below its nominal 3:4 box
 * and dissolves straight into the page ground -- title/meta/stats ride the
 * art foot, then one short alpha-to-ground gradient at the poster bottom
 * edge melts into c.bg and the synopsis follows immediately. No middle
 * colour band under the stats row (the 96dp opaque zone tail left a pale
 * strip separating poster from synopsis on the boss's 10:22 screenshot),
 * no 1.0.92 colour block, no 1.0.91 blank gap. Stops are fractions of the
 * extended height (poster + blend), strictly increasing, ending at c.bg. */
internal val posterBlendHeight: Dp = 72.dp

internal fun posterBlendStops(posterHeight: Float, blendHeight: Float): List<Float> {
    val total = (posterHeight + blendHeight).coerceAtLeast(1f)
    return listOf(
        0f,
        0.22f,
        ((posterHeight - posterHeight * 0.34f) / total).coerceIn(0.30f, 0.70f),
        ((posterHeight - posterHeight * 0.09f) / total).coerceIn(0.50f, 0.85f),
        ((posterHeight + blendHeight * 0.45f) / total).coerceIn(0.70f, 0.97f),
        ((posterHeight + blendHeight * 0.85f) / total).coerceIn(0.80f, 0.99f),
        1f,
    )
}

internal fun posterHeroHeight(posterHeight: Dp): Dp = posterHeight + posterBlendHeight

/** Sample [source] for the dynamic poster palette, converting HARDWARE
 * bitmaps to a readable software copy first (getPixel() throws on HARDWARE
 * configs — the 1.0.88 real-device crash). Any failure returns null so the
 * caller keeps the default page-colour palette; owned copies are recycled. */
private fun samplePosterBitmap(source: Bitmap): Int? {
    if (source.width <= 0 || source.height <= 0) return null
    var ownedCopy: Bitmap? = null
    return try {
        val readable = if (PosterContrast.needsSoftwareCopy(source.config?.name)) {
            val copy = source.copy(Bitmap.Config.ARGB_8888, false)
                ?: Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888).also { created ->
                    Canvas(created).drawBitmap(source, 0f, 0f, null)
                }
            ownedCopy = copy
            copy
        } else {
            source
        }
        PosterContrast.sampleBottomAverage(readable.width, readable.height) { x, y -> readable.getPixel(x, y) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    } finally {
        ownedCopy?.recycle()
    }
}

/** Poster hero (海报化): big cover art instead of an embedded player, aligned with the
 * concept art — full-width poster, title/meta overlaid at its foot on a gradient that
 * melts into the page ground, stats chips below, primary actions under that. Tapping
 * the poster enters the existing fullscreen player at [startEp]. A landscape cover is
 * center-cropped by ContentScale.Crop (never stretched); a portrait cover fills the
 * tall phone poster the same way; no cover falls back to a plain card with the title
 * in page colors, so nothing breaks. */
@Composable
internal fun DetailPosterHero(
    d: HGSeriesDetail?,
    sid: String,
    coverHint: String = "",
    titleHint: String = "",
    collapseProgress: Float = 0f,
    startEp: Int,
    eps: List<HGEpisode>,
    playTitle: String,
    resumeFraction: Float,
    canSwitchSource: Boolean,
    onSwitchSource: () -> Unit,
    onDownload: () -> Unit = {},
    onPlay: (String, Int) -> Unit,
    showActions: Boolean,
    topInset: Boolean,
    horizontalPadding: Dp,
) {
    val c = IdjThemeColors
    val coverUrl = d?.cover?.takeIf { it.isNotEmpty() } ?: coverHint
    val displayTitle = d?.title?.takeIf { it.isNotEmpty() } ?: titleHint
    val playable = d != null && eps.isNotEmpty()
    val fullBleed = topInset // phone: edge-to-edge poster under the status bar, like the concept art
    val onPoster = coverUrl.isNotBlank()
    // Dynamic foreground palette (boss 2026-12-25, kept): sample the displayed
    // poster's bottom band once, normalise to a contrast-safe zone, and drive
    // only the FOREGROUND colours that sit on the poster (title/meta/source
    // badge/stats chips) from it, so light and dark posters both stay readable.
    // The page below the hero keeps the plain ground -- no whole-page wash,
    // no downward theme gradient (both deleted per boss 08:10-08:11).
    // allowHardware(false) + samplePosterBitmap's copy fallback keep
    // getPixel() safe; any failure leaves the sample null and paletteFor
    // falls back to page colours, so sampling can never crash the page.
    var sampledPosterArgb by remember(coverUrl) { mutableStateOf<Int?>(null) }
    val posterPalette = remember(sampledPosterArgb, c.dark, c.bg, c.text, c.accentWarm) {
        PosterContrast.paletteFor(sampledPosterArgb, c.dark, c.bg.toArgb(), c.text.toArgb(), c.accentWarm.toArgb())
    }
    val posterZone = Color(posterPalette.zoneArgb)
    val posterTitleColor = Color(posterPalette.titleArgb)
    val posterMetaColor = Color(posterPalette.metaArgb)
    val context = LocalContext.current
    LaunchedEffect(coverUrl) {
        if (coverUrl.isBlank()) return@LaunchedEffect
        val sampled = try {
            withContext(Dispatchers.IO) {
                val appContext = context.applicationContext
                val request = ImageRequest.Builder(appContext)
                    .data(coverUrl)
                    .size(96, 128)
                    .scale(Scale.FIT)
                    .allowHardware(false)
                    .build()
                val drawable = (appContext.imageLoader.execute(request) as? SuccessResult)?.drawable
                    ?: return@withContext null
                val bmp = (drawable as? BitmapDrawable)?.bitmap
                if (bmp != null) {
                    samplePosterBitmap(bmp)
                } else {
                    val owned = drawable.toBitmap(96, 128)
                    try {
                        samplePosterBitmap(owned)
                    } finally {
                        owned.recycle()
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        if (sampled != null) sampledPosterArgb = sampled
    }
    if (fullBleed && onPoster) {
        // Immersive melt (1.0.86 geometry): the art extends a 72dp
        // past its nominal box and dissolves in one short gradient -- sampled
        // zone scrim behind the title at the art foot, then the 1.0.86
        // alpha-to-ground ramp (c.bg at growing alpha over the art itself),
        // reaching the exact plain page ground at the box bottom. The stats
        // row rides this tail (its chips are solid zone colour, so it stays
        // readable), only a 10dp spacer follows it, and the synopsis starts
        // right below -- no middle band, no colour block, no downward wash.
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val posterH = maxWidth * 4f / 3f
            val blendH = posterBlendHeight
            val stops = posterBlendStops(posterH.value, blendH.value)
            Box(Modifier.fillMaxWidth().height(posterH + blendH).clipToBounds()) {
                AsyncImage(coverUrl, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            stops[0] to Color.Black.copy(alpha = 0.30f),
                            stops[1] to Color.Transparent,
                            stops[2] to Color.Transparent,
                            // Intermediate zone stops soften the ramp's slope
                            // breaks so flat poster areas never show a contour
                            // line at the title level (Mach band on the old
                            // single transparent -> 0.75 jump).
                            (stops[2] + (stops[3] - stops[2]) * 0.35f) to posterZone.copy(alpha = 0.28f),
                            (stops[2] + (stops[3] - stops[2]) * 0.70f) to posterZone.copy(alpha = 0.52f),
                            stops[3] to posterZone.copy(alpha = 0.75f),
                            stops[4] to c.bg.copy(alpha = 0.55f),
                            stops[5] to c.bg.copy(alpha = 0.88f),
                            stops[6] to c.bg,
                        ),
                    ),
                )
            }
            Column(Modifier.fillMaxWidth()) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(posterH)
                        .testTag("detail.poster.$sid")
                        .then(if (playable) Modifier.pressClick(0.99f, label = playTitle) { onPlay(sid, startEp) } else Modifier),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp)
                            .padding(bottom = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val srcLabel = d?.source?.takeIf { it.isNotBlank() }
                        if (srcLabel != null) SourceBadgePill(srcLabel, canSwitchSource, onSwitchSource, posterPalette)
                        if (displayTitle.isNotEmpty()) {
                            Text(
                                displayTitle,
                                color = posterTitleColor,
                                fontSize = 27.sp,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                lineHeight = 32.sp,
                                modifier = Modifier
                                    .continuitySharedElement("title-$sid")
                                    .graphicsLayer {
                                        val t = collapseProgress.coerceIn(0f, 1f)
                                        val sc = 1f - 0.10f * t
                                        transformOrigin = TransformOrigin(0f, 0.5f)
                                        scaleX = sc
                                        scaleY = sc
                                        translationY = -10f * t
                                        alpha = (1f - (t / 0.82f)).coerceIn(0f, 1f)
                                    }
                                    .copyOnLongPress(displayTitle),
                            )
                        }
                        if (d != null) {
                            val total = episodeCountText(d)
                            val meta = listOfNotNull(
                                if (d.episodeLabel.isEmpty()) total.takeIf { it.isNotEmpty() } else DS.spaced(d.episodeLabel),
                                d.author.ifEmpty { null },
                            ).joinToString(" · ")
                            if (meta.isNotEmpty()) {
                                Text(
                                    meta,
                                    color = posterMetaColor.copy(alpha = 0.88f),
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    if (!playable) {
                        Text(
                            if (d == null) "正在加载详情…" else "暂无可播放内容",
                            color = posterMetaColor.copy(alpha = 0.88f),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.align(Alignment.Center),
                        )
                    }
                }
                Column(
                    Modifier.fillMaxWidth()
                        .padding(horizontal = horizontalPadding)
                        .padding(top = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (d != null) InlineStatsRow(d, posterPalette = posterPalette)
                    Spacer(Modifier.height(10.dp))
                }
            }
        }
        return
    }

    Box(Modifier.fillMaxWidth()) {
        if (onPoster) {
            Box(Modifier.fillMaxWidth().height(if (fullBleed) 560.dp else 420.dp).clipToBounds()) {
                BlurredCover(coverUrl, Modifier.fillMaxSize().scale(1.18f), alpha = if (c.dark) 0.22f else 0.10f)
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            0f to c.bg.copy(alpha = 0.10f),
                            0.45f to c.bg.copy(alpha = 0.55f),
                            1f to c.bg,
                        ),
                    ),
                )
            }
        }
        Column(Modifier.fillMaxWidth()) {
            Box(
                Modifier
                    .then(if (fullBleed) Modifier.fillMaxWidth() else Modifier.padding(horizontal = horizontalPadding).fillMaxWidth())
                    .aspectRatio(if (fullBleed) 3f / 4f else 16f / 9f)
                    .then(if (fullBleed) Modifier else Modifier.clip(RoundedCornerShape(18.dp)).border(0.7.dp, c.hairline, RoundedCornerShape(18.dp)))
                    .background(if (onPoster) Color.Black else c.card)
                    .testTag("detail.poster.$sid")
                    .then(if (playable) Modifier.pressClick(0.99f, label = playTitle) { onPlay(sid, startEp) } else Modifier),
                contentAlignment = Alignment.Center,
            ) {
                if (onPoster) {
                    AsyncImage(coverUrl, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    Box(
                        Modifier.fillMaxSize().background(
                            Brush.verticalGradient(
                                0f to Color.Black.copy(alpha = 0.30f),
                                0.55f to Color.Transparent,
                                0.78f to posterZone.copy(alpha = 0.55f),
                                1f to posterZone.copy(alpha = 0.92f),
                            ),
                        ),
                    )
                }
                Column(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(horizontal = if (fullBleed) 20.dp else 18.dp)
                        .padding(bottom = if (fullBleed) 18.dp else 14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val srcLabel = d?.source?.takeIf { it.isNotBlank() }
                    if (srcLabel != null) SourceBadgePill(srcLabel, canSwitchSource, onSwitchSource, if (onPoster) posterPalette else null)
                    if (displayTitle.isNotEmpty()) {
                        Text(
                            displayTitle,
                            color = if (onPoster) posterTitleColor else c.text,
                            fontSize = if (fullBleed) 27.sp else 22.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            lineHeight = 32.sp,
                            modifier = Modifier
                                .continuitySharedElement("title-$sid")
                                .graphicsLayer {
                                    val t = collapseProgress.coerceIn(0f, 1f)
                                    val s = 1f - 0.10f * t
                                    transformOrigin = TransformOrigin(0f, 0.5f)
                                    scaleX = s
                                    scaleY = s
                                    translationY = -10f * t
                                    alpha = (1f - (t / 0.82f)).coerceIn(0f, 1f)
                                }
                                .copyOnLongPress(displayTitle),
                        )
                    }
                    if (d != null) {
                        val total = episodeCountText(d)
                        val meta = listOfNotNull(
                            if (d.episodeLabel.isEmpty()) total.takeIf { it.isNotEmpty() } else DS.spaced(d.episodeLabel),
                            d.author.ifEmpty { null },
                        ).joinToString(" · ")
                        if (meta.isNotEmpty()) {
                            Text(
                                meta,
                                color = if (onPoster) posterMetaColor.copy(alpha = 0.88f) else c.secondary,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                if (!playable) {
                    Text(
                        if (d == null) "正在加载详情…" else "暂无可播放内容",
                        color = if (onPoster) posterMetaColor.copy(alpha = 0.88f) else c.secondary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.align(Alignment.Center),
                    )
                }
            }
            Column(
                Modifier.fillMaxWidth().padding(horizontal = horizontalPadding).padding(top = 12.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                if (d != null) InlineStatsRow(d)
            }
            if (showActions && d != null) {
                DetailActionButtons(
                    sid = sid,
                    d = d,
                    playTitle = playTitle,
                    resumeFraction = resumeFraction,
                    playEnabled = eps.isNotEmpty(),
                    showPlay = d.blocks.isEmpty() && d.nestedItems.isEmpty(),
                    canSwitchSource = canSwitchSource,
                    onSwitchSource = onSwitchSource,
                    onDownload = onDownload,
                    onPlay = { onPlay(sid, startEp) },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = horizontalPadding).padding(top = 7.dp),
                    playHeight = 48.dp,
                )
            }
        }
    }
}

/** Legacy poster hero remains available for transitions and specialized previews. */
@Composable
private fun DetailHero(
    d: HGSeriesDetail?,
    sid: String,
    coverHint: String = "",
    titleHint: String = "",
    collapseProgress: Float = 0f,
    canSwitchSource: Boolean = false,
    onSwitchSource: () -> Unit = {},
) {
    val c = IdjThemeColors
    val coverUrl = d?.cover?.takeIf { it.isNotEmpty() } ?: coverHint
    val displayTitle = d?.title?.takeIf { it.isNotEmpty() } ?: titleHint
    val isWidescreen = d != null && !d.isLive && d.episodes.size <= 1 && !app.iduanju.data.Catalog.isHongguo(sid) && d.episodeLabel == "长视频"

    if (isWidescreen && coverUrl.isNotEmpty()) {
        // Apple TV+ style 16:9 widescreen hero (never crops horizontal long-video stills into a 3:4 box)
        Column(Modifier.fillMaxWidth()) {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 10f)) {
                AsyncImage(coverUrl, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(0.42f),
                            0.38f to Color.Transparent,
                            0.80f to c.bg.copy(0.76f),
                            1f to c.bg,
                        ),
                    ),
                )
            }
            Column(Modifier.padding(horizontal = 20.dp).offset(y = (-14).dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (d?.source?.isNotBlank() == true) {
                    SourceBadgePill(d.source, canSwitchSource, onSwitchSource)
                }
                Text(
                    displayTitle, color = c.text, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 28.sp,
                    modifier = Modifier.copyOnLongPress(displayTitle),
                )
                val meta = listOfNotNull(d?.author?.ifEmpty { null }).joinToString(" · ")
                if (meta.isNotEmpty()) Text(meta, color = c.secondary, fontSize = 13.sp, maxLines = 1)
                if (d != null) InlineStatsRow(d)
            }
        }
        return
    }

    Box(Modifier.fillMaxWidth()) {
        if (coverUrl.isNotEmpty()) {
            Box(Modifier.matchParentSize().clipToBounds()) { BlurredCover(coverUrl, Modifier.fillMaxSize().scale(1.14f)) }
            Box(
                Modifier.matchParentSize().background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(0.32f),
                        0.32f to Color.Black.copy(0.10f),
                        0.74f to c.bg.copy(0.80f),
                        1f to c.bg,
                    ),
                ),
            )
        }
        Row(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(top = 56.dp, start = 20.dp, end = 20.dp, bottom = 6.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(
                Modifier
                    .size(114.dp, 152.dp)
                    .continuitySharedElement("poster-$sid")
                    .shadow(16.dp, RoundedCornerShape(14.dp), ambientColor = Color.Black.copy(0.42f), spotColor = Color.Black.copy(0.42f))
                    .border(0.7.dp, Color.White.copy(if (c.dark) 0.16f else 0.45f), RoundedCornerShape(14.dp)),
            ) {
                PosterArt(coverUrl, Modifier.fillMaxSize(), corner = 14.dp)
            }
            Column(Modifier.weight(1f).padding(bottom = 2.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val srcLabel = d?.source?.takeIf { it.isNotBlank() }
                if (srcLabel != null) SourceBadgePill(srcLabel, canSwitchSource, onSwitchSource)
                Text(
                    displayTitle,
                    color = c.text,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 28.sp,
                    modifier = Modifier
                        .continuitySharedElement("title-$sid")
                        .graphicsLayer {
                            val t = collapseProgress.coerceIn(0f, 1f)
                            val s = 1f - 0.14f * t
                            transformOrigin = TransformOrigin(0f, 0.5f)
                            scaleX = s
                            scaleY = s
                            translationY = -14f * t
                            alpha = (1f - (t / 0.65f)).coerceIn(0f, 1f)
                        }
                        .copyOnLongPress(displayTitle),
                )
                val epsText = d?.let(::episodeCountText)?.takeIf { it.isNotEmpty() }
                val meta = listOfNotNull(
                    d?.let { if (it.episodeLabel.isEmpty()) epsText else DS.spaced(it.episodeLabel) },
                    d?.author?.ifEmpty { null },
                ).joinToString(" · ")
                if (meta.isNotEmpty()) Text(meta, color = c.secondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (d != null) InlineStatsRow(d)
            }
        }
    }
}

/** Structured stat items for the detail header: existing plugin fields only (rating/ratingCount/hot/favourites). */
internal fun detailStatItems(rating: Double, ratingCount: String, hotText: String, favoriteCount: Long): List<Pair<String, String>> = buildList {
    if (rating > 0) {
        val v = String.format("%.1f", rating)
        add("评分" to if (ratingCount.isNotBlank()) "$v · ${DS.spaced(ratingCount)}" else v)
    }
    if (hotText.isNotBlank()) add("热度" to DS.spaced(hotText))
    if (favoriteCount > 0) add("收藏" to DS.count(favoriteCount))
}

/** Labelled stat chips under the title (occupies 0 dp when the source provides no stats). */
@Composable
private fun InlineStatsRow(
    d: HGSeriesDetail,
    modifier: Modifier = Modifier,
    posterPalette: PosterTextPalette? = null,
) {
    val c = IdjThemeColors
    val stats = detailStatItems(d.rating, d.ratingCount, d.hotText, d.favoriteCount.toLong())
    if (stats.isEmpty()) return
    // Adaptive fitted row (boss 10:22 screenshot A2217495: the rating chip
    // ellipsised its count to "8.9 · ..." under equal/char-count weights --
    // fixed per-chip overhead (star, gaps, padding) was not counted, so the
    // rating chip came out too narrow for its own text). Chip widths are now
    // intrinsic, sized from the MEASURED text widths plus that overhead; if
    // the row still exceeds the available width, label/value fonts, padding
    // and gaps scale down together (floor 72%) so all three chips show in
    // full instead of truncating. Chip colours come from the sampled poster
    // palette when present (solid zone chips stay readable on the melt);
    // null palette = plain page colours below the hero.
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val availDp = if (maxWidth == Dp.Infinity) Float.MAX_VALUE else maxWidth.value
        val labelStyle = TextStyle(fontSize = 11.5.sp)
        val valueStyle = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        fun measuredDp(text: String, style: TextStyle): Float =
            with(density) { textMeasurer.measure(text, style).size.width.toDp().value }
        val chipWidths = stats.map { (label, value) ->
            val overhead = 16f + 3f + if (label == "评分") 12f + 3f else 0f
            measuredDp(label, labelStyle) + measuredDp(value, valueStyle) + overhead
        }
        val totalWidth = chipWidths.sum() + 8f * (stats.size - 1).coerceAtLeast(0)
        val scale = if (totalWidth > 0f) (availDp * 0.99f / totalWidth).coerceIn(0.72f, 1f) else 1f
        val labelSp = (11.5f * scale).sp
        val valueSp = (12f * scale).sp
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy((8f * scale).coerceAtLeast(5f).dp),
        ) {
            stats.forEachIndexed { index, (label, value) ->
                val isRating = label == "评分"
                val chipBg = if (posterPalette != null) Color(posterPalette.chipBackgroundArgb).copy(alpha = 0.92f)
                    else if (isRating) c.accentSoft else c.glass
                val chipBorder = if (posterPalette != null) Color(posterPalette.chipLabelArgb).copy(alpha = 0.35f) else c.accentLine
                Row(
                    Modifier.height(28.dp).clip(RoundedCornerShape(9.dp))
                        .background(chipBg)
                        .then(if (isRating) Modifier.border(0.7.dp, chipBorder, RoundedCornerShape(9.dp)) else Modifier)
                        .padding(horizontal = (8f * scale).coerceAtLeast(5f).dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    if (isRating) Icon(
                        Icons.Filled.Star, null, Modifier.size((12f * scale).coerceAtLeast(9f).dp),
                        tint = if (posterPalette != null) Color(posterPalette.chipRatingArgb) else c.accentWarm,
                    )
                    Text(
                        label,
                        color = if (posterPalette != null) Color(posterPalette.chipLabelArgb) else c.secondary,
                        fontSize = labelSp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        value,
                        color = when {
                            posterPalette != null && isRating -> Color(posterPalette.chipRatingArgb)
                            posterPalette != null -> Color(posterPalette.chipValueArgb)
                            isRating -> c.accentWarm
                            else -> c.text
                        },
                        fontSize = valueSp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** Coral-red Heart button (`c.favorite` #FF5FA8 when active, matching iOS STVTheme.favorite). */
@Composable
private fun Heart(sid: String, d: HGSeriesDetail, size: Dp, floating: Boolean = false) {
    val c = IdjThemeColors
    val lib = IdjApp.instance.library
    val haptics = rememberHaptics()
    val fav = lib.isFavorite(sid)
    val s by animateFloatAsState(if (fav) 1f else 0.9f, DS.press(), label = "heart")
    Box(
        Modifier.size(size)
            .then(
                if (fav) {
                    Modifier
                        .clip(CircleShape)
                        .background(c.favorite.copy(alpha = if (c.dark) 0.18f else 0.12f))
                        .ymDashedRim(CircleShape, c.favorite.copy(alpha = 0.42f), strokeWidth = 1.1.dp, dashOn = 5.5.dp, dashOff = 3.8.dp)
                } else {
                    Modifier.ymControlSurface(CircleShape, floating = floating)
                },
            )
            .pressClick(label = if (fav) "取消收藏" else "收藏") {
                haptics.tick()
                lib.toggleFavorite(sid, d.title, d.cover)
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (fav) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
            null,
            Modifier.size(22.dp).scale(s / 0.95f),
            tint = if (fav) c.favorite else c.text,
        )
    }
}


/** 追剧开关：紧邻收藏按钮。开启时记下当前集数基线与同源各季 sid，之后由启动检测与 WorkManager 轮询新集/新季。 */
@Composable
private fun ChaseButton(sid: String, d: HGSeriesDetail, size: Dp, floating: Boolean = false, origin: HomeFolderPlaybackOrigin? = null) {
    val c = IdjThemeColors
    val ia = IdjApp.instance
    val haptics = rememberHaptics()
    val ctx = LocalContext.current
    val chasing = ia.chase.isChasing(sid)
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        ia.chase.setNotificationAsked()
        if (!granted) GlassToast.show("通知未开启，追剧更新只在App内提醒")
    }
    val s by animateFloatAsState(if (chasing) 1f else 0.9f, DS.press(), label = "chase")
    Box(
        Modifier.size(size)
            .then(
                if (chasing) {
                    Modifier
                        .clip(CircleShape)
                        .background(c.accent.copy(alpha = if (c.dark) 0.18f else 0.12f))
                        .ymDashedRim(CircleShape, c.accent.copy(alpha = 0.42f), strokeWidth = 1.1.dp, dashOn = 5.5.dp, dashOff = 3.8.dp)
                } else {
                    Modifier.ymControlSurface(CircleShape, floating = floating)
                },
            )
            .pressClick(label = if (chasing) "取消追剧" else "开启追剧") {
                haptics.tick()
                if (d.isLive) {
                    GlassToast.show("直播内容不支持追剧")
                    return@pressClick
                }
                if (chasing) {
                    ia.chase.disable(sid)
                    GlassToast.show("已取消追剧")
                } else {
                    val resolvedOrigin = origin?.takeIf { it.folderId.isNotBlank() }
                        ?: app.iduanju.data.uniqueConfirmedHistoryOwner(ia.settings.homeFolders, sid)
                    val knownEps = if (d.lines.size > 1) d.episodes.size else maxOf(d.totalEps, d.episodes.size)
                    ia.chase.enable(
                        sid = sid,
                        title = d.title,
                        cover = d.cover,
                        seasonNumber = app.iduanju.core.hongguo.SeasonParser.seasonNo(d.title),
                        knownEpisodes = knownEps,
                        knownSeasonSids = d.relatedSeries.map { it.seriesId }.filter { it.isNotBlank() }.toSet(),
                        homeGroupId = resolvedOrigin?.folderId.orEmpty(),
                        homeGroupAdult = resolvedOrigin?.adult == true,
                        sourceLabel = d.source,
                    )
                    app.iduanju.data.ChaseScheduler.enqueueImmediate(ctx)
                    GlassToast.show("已开启追剧，有更新会提醒你")
                    if (Build.VERSION.SDK_INT >= 33 &&
                        ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
                        !ia.chase.notificationAsked
                    ) {
                        permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (chasing) Icons.Filled.PlaylistAddCheck else Icons.Filled.PlaylistAdd,
            null,
            Modifier.size(22.dp).scale(s / 0.95f),
            tint = if (chasing) c.accent else c.text,
        )
    }
}

@Composable
private fun SourceBadgePill(source: String, switchable: Boolean, onSwitch: () -> Unit, posterPalette: PosterTextPalette? = null) {
    val c = IdjThemeColors
    if (!switchable && posterPalette == null) {
        DSStatus(source, StatusTone.Accent)
        return
    }
    // On-poster variant: zone background with title-colour text, both from the
    // sampled poster palette, so the pill stays readable on any poster foot.
    val bg = if (posterPalette != null) Color(posterPalette.zoneArgb).copy(alpha = 0.92f) else c.accentSoft
    val fg = if (posterPalette != null) Color(posterPalette.titleArgb) else c.accent
    val line = if (posterPalette != null) Color(posterPalette.titleArgb).copy(alpha = 0.35f) else c.accent.copy(alpha = 0.35f)
    Row(
        Modifier
            .height(22.dp)
            .clip(CircleShape)
            .background(bg)
            .border(0.6.dp, line, CircleShape)
            .then(if (switchable) Modifier.pressClick(label = "$source，点击换源", onClick = onSwitch) else Modifier)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(Modifier.size(5.dp).clip(CircleShape).background(fg))
        Text(source, color = fg, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        if (switchable) Icon(Icons.Rounded.SwapHoriz, null, Modifier.size(12.dp), tint = fg)
    }
}

@Composable
private fun SwitchSourceButton(size: Dp, floating: Boolean = false, onClick: () -> Unit) {
    val c = IdjThemeColors
    val haptics = rememberHaptics()
    Box(
        Modifier.size(size)
            .ymControlSurface(CircleShape, floating = floating)
            .pressClick(label = "换源") {
                haptics.tick()
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Rounded.SwapHoriz, null, Modifier.size(21.dp), tint = c.text)
    }
}

@Composable
private fun ShareButton(title: String, size: Dp) {
    val c = IdjThemeColors
    val ctx = LocalContext.current
    Box(
        Modifier.size(size)
            .ymControlSurface(CircleShape, floating = false)
            .pressClick(label = "分享") {
                if (title.isNotBlank()) {
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, title)
                    }
                    runCatching { ctx.startActivity(Intent.createChooser(intent, "分享剧名")) }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Filled.Share, null, Modifier.size(19.dp), tint = c.text)
    }
}

@Composable
private fun DownloadButton(size: Dp, floating: Boolean = false, onClick: () -> Unit) {
    val c = IdjThemeColors
    val haptics = rememberHaptics()
    Box(
        Modifier.size(size)
            .ymControlSurface(CircleShape, floating = floating)
            .pressClick(label = "下载") {
                haptics.tick()
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Rounded.Download, null, Modifier.size(21.dp), tint = c.text)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TabletPortraitHero(
    d: HGSeriesDetail,
    sid: String,
    playTitle: String,
    resumeFraction: Float,
    startEp: Int,
    canSwitchSource: Boolean = false,
    onSwitchSource: () -> Unit = {},
    onDownload: () -> Unit = {},
    onPlay: (String, Int) -> Unit,
) {
    val c = IdjThemeColors
    val go = app.iduanju.ui.LocalNavigate.current
    val epsLabel = episodeCountText(d)

    Box(
        Modifier
            .fillMaxWidth(),
    ) {
        Box(Modifier.matchParentSize().clipToBounds()) {
            BlurredCover(d.cover, Modifier.fillMaxSize().scale(1.12f), alpha = if (c.dark) 0.28f else 0.14f)
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to c.bg.copy(alpha = 0.16f),
                            0.55f to c.bg.copy(alpha = 0.78f),
                            1f to c.bg,
                        ),
                    ),
            )
        }

        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 22.dp),
            horizontalArrangement = Arrangement.spacedBy(22.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .width(176.dp)
                    .aspectRatio(3f / 4f)
                    .shadow(16.dp, RoundedCornerShape(16.dp), ambientColor = Color.Black.copy(0.42f), spotColor = Color.Black.copy(0.42f)),
            ) {
                PosterArt(d.cover, Modifier.fillMaxSize(), corner = 16.dp)
            }

            Column(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    if (d.source.isNotBlank()) SourceBadgePill(d.source, canSwitchSource, onSwitchSource)
                    val epBadge = if (d.episodeLabel.isEmpty()) epsLabel else DS.spaced(d.episodeLabel)
                    if (epBadge.isNotEmpty()) HeroStatChip(epBadge)
                    if (d.author.isNotEmpty()) HeroStatChip(d.author)
                }

                Text(
                    d.title,
                    color = c.text,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.ExtraBold,
                    lineHeight = 32.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )

                InlineStatsRow(d)

                if (d.tags.isNotEmpty()) {
                    Text(d.tags.distinct().take(6).joinToString(" · "), color = c.secondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }

                if (d.cast.isEmpty() && d.actors.isNotEmpty()) {
                    val actors = d.actors.filter { it.isNotBlank() }
                    if (actors.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            itemVerticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("主演", color = c.secondary, fontSize = 12.sp)
                            actors.take(6).forEach { actorName ->
                                Box(
                                    Modifier.height(26.dp).clip(CircleShape).background(c.glass).border(0.6.dp, c.hairline, CircleShape)
                                        .clickable { go(actorSearchRoute(actorName, sid)) }.padding(horizontal = 10.dp),
                                    contentAlignment = Alignment.Center,
                                ) { Text(actorName, color = c.text, fontSize = 12.sp, maxLines = 1) }
                            }
                        }
                    }
                }

                DetailActionButtons(
                    sid = sid,
                    d = d,
                    playTitle = playTitle,
                    resumeFraction = resumeFraction,
                    playEnabled = d.episodes.isNotEmpty(),
                    showPlay = d.blocks.isEmpty() && d.nestedItems.isEmpty(),
                    canSwitchSource = canSwitchSource,
                    onSwitchSource = onSwitchSource,
                    onDownload = onDownload,
                    onPlay = { onPlay(sid, startEp) },
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    playHeight = 50.dp,
                    iconSize = 48.dp,
                )
            }
        }
    }
}

@Composable
private fun HeroStatChip(text: String) {
    val c = IdjThemeColors
    Box(
        Modifier
            .height(24.dp)
            .clip(CircleShape)
            .background(c.glass)
            .border(0.6.dp, c.hairline, CircleShape)
            .padding(horizontal = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = c.secondary, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

/** Tag chips from plugin-provided fields only; shared by the normal body and the tablet-portrait editorial layout. */
@Composable
private fun DetailTagsRow(d: HGSeriesDetail, inset: Dp = 20.dp) {
    val c = IdjThemeColors
    val uniqueTags = remember(d.tags) { d.tags.distinct().filter { it.isNotBlank() } }
    if (uniqueTags.isNotEmpty()) {
        LazyRow(Modifier.padding(top = 14.dp), contentPadding = PaddingValues(horizontal = inset), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(uniqueTags, key = { it }) { t ->
                Box(Modifier.height(24.dp).clip(RoundedCornerShape(7.dp)).background(c.glass).padding(horizontal = 9.dp), contentAlignment = Alignment.Center) {
                    Text(t, color = c.secondary, fontSize = 11.5.sp)
                }
            }
        }
    }
}

/** Actor name chips (only when no cast shelf data); same search route as before. */
@Composable
private fun DetailActorsRow(d: HGSeriesDetail, sid: String, inset: Dp = 20.dp) {
    val c = IdjThemeColors
    val go = app.iduanju.ui.LocalNavigate.current
    if (d.cast.isEmpty() && d.actors.isNotEmpty()) {
        val actors = d.actors.filter { it.isNotBlank() }.distinct()
        if (actors.isNotEmpty()) {
            LazyRow(
                Modifier.padding(top = 10.dp),
                contentPadding = PaddingValues(horizontal = inset),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                item { Text("主演", color = c.secondary, fontSize = 12.sp) }
                items(actors, key = { it }) { actorName ->
                    Box(
                        Modifier.height(26.dp).clip(CircleShape).background(c.glass).border(0.6.dp, c.hairline, CircleShape)
                            .clickable { go(actorSearchRoute(actorName, sid)) }.padding(horizontal = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(actorName, color = c.text, fontSize = 12.sp, maxLines = 1)
                    }
                }
            }
        }
    }
}

/**
 * 详情页常驻的本剧下载入口：有下载中/已完成的集数时才出现
 * （如「下载中 2 集 · 已完成 1 集」，当前集带进度）。点整行进本剧下载内页；
 * 从内页返回后入口仍在，可再次点入，不必绕到 我的 → 下载管理。
 */
@Composable
internal fun DetailDownloadEntry(
    tasks: List<VideoDownloadTask>,
    currentEp: Int,
    horizontalPadding: Dp = 20.dp,
    onClick: () -> Unit,
) {
    if (tasks.isEmpty()) return
    val c = IdjThemeColors
    val activeCount = tasks.count { it.state != VideoDownloadState.COMPLETED }
    val completedCount = tasks.count { it.state == VideoDownloadState.COMPLETED }
    val currentText = tasks.firstOrNull { it.ep == currentEp }?.let { t ->
        when (t.state) {
            VideoDownloadState.COMPLETED -> "本集已下载"
            VideoDownloadState.DOWNLOADING -> when {
                t.total > 0 -> "本集下载中 ${(t.progress * 100).toInt()}%"
                t.kind == "hls" && t.segmentsTotal > 0 ->
                    "本集下载中 ${(t.segmentsDone * 100 / t.segmentsTotal)}%"
                else -> "本集下载中"
            }
            VideoDownloadState.QUEUED -> "本集等待下载"
            VideoDownloadState.PAUSED -> "本集已暂停"
            VideoDownloadState.FAILED -> "本集下载失败"
        }
    }
    val summary = listOfNotNull(
        currentText,
        "下载中 $activeCount 集",
        "已完成 $completedCount 集",
    ).joinToString(" · ")
    Row(
        Modifier.fillMaxWidth().padding(horizontal = horizontalPadding, vertical = 6.dp)
            .dsCard(16.dp).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("本剧下载", color = c.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Spacer(Modifier.height(2.dp))
            Text(summary, color = c.secondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        Text("查看", color = c.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Icon(
            Icons.AutoMirrored.Rounded.KeyboardArrowRight, null,
            tint = c.secondary, modifier = Modifier.size(20.dp),
        )
    }
}


@Composable
private fun DetailBody(
    d: HGSeriesDetail,
    sid: String,
    resume: WatchProgress?,
    eps: List<HGEpisode>,
    lineIndex: Int,
    onLine: (Int) -> Unit,
    picker: EpisodePickerState,
    onPlay: (String, Int) -> Unit,
    onOpenSeries: (String) -> Unit,
    onSwitchSeason: (String) -> Unit,
    onOpenAllEpisodes: () -> Unit,
    playTitle: String,
    resumeFraction: Float,
    startEp: Int,
    canSwitchSource: Boolean = false,
    onSwitchSource: () -> Unit = {},
    onDownload: () -> Unit = {},
    downloadEntry: @Composable () -> Unit = {},
    nestedLoadingMore: Boolean = false,
    nestedLoadError: String? = null,
    onLoadMoreNested: () -> Unit = {},
    showActions: Boolean = true,
    onActions: (Float) -> Unit,
) {
    val c = IdjThemeColors
    val go = app.iduanju.ui.LocalNavigate.current

    // 概念图版式：简介在主播放钮上方（手机版 showActions 时）；平板两栏版式仍在下方原位。
    if (showActions && d.blocks.isEmpty() && d.nestedItems.isEmpty() && !d.nestedHasMore && d.desc.isNotEmpty()) {
        Intro(d.desc)
    }
    if (showActions) {
        DetailActionButtons(
            sid = sid,
            d = d,
            playTitle = playTitle,
            resumeFraction = resumeFraction,
            playEnabled = eps.isNotEmpty(),
            showPlay = d.blocks.isEmpty() && d.nestedItems.isEmpty() && !d.nestedHasMore,
            canSwitchSource = canSwitchSource,
            onSwitchSource = onSwitchSource,
            onDownload = onDownload,
            onPlay = { onPlay(sid, startEp) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 14.dp).onGloballyPositioned { onActions(it.boundsInRoot().bottom) },
            playHeight = 50.dp,
        )
    }

    downloadEntry()

    // Unified info block: restrained tag line + actor chips + cleanly folding synopsis (no Pill Soup!)
    DetailTagsRow(d, inset = 20.dp)
    DetailActorsRow(d, sid, inset = 20.dp)
    if (d.relatedSeries.size > 1) {
        SeasonRow(d.relatedSeries, sid, onSwitchSeason, inset = 20.dp)
    }
    if (d.nestedItems.isNotEmpty() || d.nestedHasMore) {
        RichNestedListSection(
            items = d.nestedItems,
            total = d.nestedTotal,
            hasMore = d.nestedHasMore,
            loadingMore = nestedLoadingMore,
            loadError = nestedLoadError,
            onLoadMore = onLoadMoreNested,
            horizontalPadding = 20.dp,
            onOpenSeries = onOpenSeries,
        )
    } else if (d.blocks.isNotEmpty()) {
        RichDetailBlocksSection(
            blocks = d.blocks,
            fallbackTitle = d.title,
            fallbackPoster = d.cover,
            sourceName = d.source,
            horizontalPadding = 20.dp,
            onPlay = onPlay,
        )
    } else {
        if (d.desc.isNotEmpty() && !showActions) Intro(d.desc)

        val epCols = when (LocalLayoutMetrics.current.tier) { SizeTier.Compact -> 6; SizeTier.Medium -> 8; SizeTier.Expanded -> 10 }
        EpisodeSection(d, sid, resume, eps, lineIndex, onLine, picker, onPlay, onOpenAllEpisodes, inset = 20.dp, epCols = epCols, groupSize = 30)
    }
    if (d.cast.isNotEmpty()) CastShelf(d.cast, seriesId = sid, inset = 20.dp)
    if (d.recommendations.isNotEmpty()) RecommendationsShelf(d.recommendations, d.seriesId, onOpenSeries)
}

@Composable
private fun RichNestedListSection(
    items: List<HGSeries>,
    total: Int,
    hasMore: Boolean,
    loadingMore: Boolean,
    loadError: String?,
    onLoadMore: () -> Unit,
    horizontalPadding: Dp,
    onOpenSeries: (String) -> Unit,
) {
    val c = IdjThemeColors
    Column(
        Modifier.fillMaxWidth().padding(horizontal = horizontalPadding).padding(top = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val count = total.takeIf { it > 0 } ?: items.size
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("二级列表", color = c.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            Text("${items.size} / $count", color = c.tertiary, fontSize = 12.sp)
        }
        items.forEach { item ->
            Row(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(c.card)
                    .border(0.7.dp, c.hairline, RoundedCornerShape(14.dp))
                    .pressClick(0.985f, label = item.title) {
                        app.iduanju.data.Catalog.rememberPreview(item.seriesId, item.title, item.cover)
                        onOpenSeries(item.seriesId)
                    }
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (item.cover.isNotEmpty()) {
                    Box(Modifier.size(112.dp, 70.dp).clip(RoundedCornerShape(10.dp)).background(c.glass)) {
                        AsyncImage(item.cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(item.title, color = c.text, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val meta = item.subtitle?.takeIf { it.isNotBlank() } ?: item.tags.take(2).joinToString(" · ")
                    if (meta.isNotEmpty()) {
                        Text(meta, color = c.secondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = c.tertiary, modifier = Modifier.size(18.dp))
            }
        }
        if (!loadError.isNullOrBlank()) {
            Text("加载失败：$loadError", color = c.secondary, fontSize = 12.sp)
        }
        if (hasMore) {
            OutlinedButton(onClick = onLoadMore, enabled = !loadingMore, modifier = Modifier.fillMaxWidth()) {
                if (loadingMore) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                else Text(if (loadError.isNullOrBlank()) "加载更多" else "重试加载")
            }
        }
    }
}

@Composable
private fun RichDetailBlocksSection(
    blocks: List<HGDetailBlock>,
    fallbackTitle: String,
    fallbackPoster: String,
    sourceName: String,
    horizontalPadding: Dp,
    onPlay: (String, Int) -> Unit,
) {
    val c = IdjThemeColors
    var lightboxUrl by remember { mutableStateOf<String?>(null) }
    var activeAudioPlayerId by remember { mutableStateOf<String?>(null) }

    Column(
        Modifier.fillMaxWidth().padding(horizontal = horizontalPadding).padding(top = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        blocks.forEach { block ->
            when (block) {
                is HGDetailBlock.Text -> {
                    Text(
                        text = block.text,
                        color = if (block.heading) c.text else c.secondary,
                        fontSize = if (block.heading) 18.sp else 15.sp,
                        fontWeight = if (block.heading) FontWeight.Bold else FontWeight.Normal,
                        lineHeight = if (block.heading) 24.sp else 23.sp,
                        modifier = Modifier.fillMaxWidth().padding(top = if (block.heading) 6.dp else 0.dp),
                    )
                }
                is HGDetailBlock.Image -> {
                    val context = LocalContext.current
                    // URL-scoped: a reused block must not inherit the previous image's height.
                    var imageAspectRatio by remember(block.url) { mutableFloatStateOf(1f) }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        BoxWithConstraints(
                            Modifier.fillMaxWidth().aspectRatio(imageAspectRatio)
                                .clip(RoundedCornerShape(12.dp))
                                .background(c.glass)
                                .border(0.6.dp, c.hairline, RoundedCornerShape(12.dp))
                                .pressClick(0.99f, label = block.caption ?: "查看大图") { lightboxUrl = block.url },
                        ) {
                            val widthPx = with(LocalDensity.current) { maxWidth.roundToPx() }.coerceAtLeast(1)
                            val request = remember(context, block.url, widthPx) {
                                // Bound decode width, not height, so tall images keep their detail.
                                ImageRequest.Builder(context).data(block.url)
                                    .size(Size(Dimension.Pixels(widthPx), Dimension.Undefined))
                                    .scale(Scale.FIT)
                                    .build()
                            }
                            AsyncImage(
                                request, block.caption, Modifier.fillMaxSize(), contentScale = ContentScale.Fit,
                                onSuccess = { state ->
                                    val size = state.painter.intrinsicSize
                                    if (size.width > 0f && size.height > 0f) {
                                        val ratio = size.width / size.height
                                        if (ratio.isFinite() && ratio > 0f) imageAspectRatio = ratio
                                    }
                                },
                            )
                        }
                        if (!block.caption.isNullOrBlank()) {
                            Text(block.caption!!, color = c.tertiary, fontSize = 12.sp)
                        }
                    }
                }
                is HGDetailBlock.Video -> {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        val poster = block.poster ?: fallbackPoster
                        val clipTitle = block.caption?.takeIf { it.isNotBlank() } ?: fallbackTitle
                        Box(
                            Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                                .clip(RoundedCornerShape(14.dp))
                                .background(c.glass)
                                .border(0.8.dp, c.hairline, RoundedCornerShape(14.dp))
                                .pressClick(0.985f, label = clipTitle) {
                                    val kind = if (block.format.equals("hls", ignoreCase = true) || block.url.contains(".m3u8", ignoreCase = true)) {
                                        HGStreamKind.hls
                                    } else {
                                        HGStreamKind.mp4Clear
                                    }
                                    val st = HGStream(
                                        streamId = block.id,
                                        quality = block.format.uppercase(),
                                        url = block.url,
                                        kind = kind,
                                        headers = block.headers,
                                        format = block.format,
                                        lan = false,
                                    )
                                    val directSid = app.iduanju.data.Catalog.registerDirectVideo(
                                        title = clipTitle,
                                        cover = poster,
                                        source = sourceName,
                                        stream = st,
                                    )
                                    onPlay(directSid, 1)
                                },
                        ) {
                            if (poster.isNotEmpty()) {
                                AsyncImage(poster, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            }
                            Box(Modifier.fillMaxSize().background(Color.Black.copy(0.30f)))
                            Box(
                                Modifier.align(Alignment.Center).size(56.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(0.56f))
                                    .border(1.dp, Color.White.copy(0.36f), CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Filled.PlayArrow, null, tint = Color.White, modifier = Modifier.size(30.dp))
                            }
                            Text(
                                block.format.uppercase(),
                                color = Color.White,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.align(Alignment.TopEnd).padding(10.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(0.62f))
                                    .padding(horizontal = 7.dp, vertical = 3.dp),
                            )
                        }
                        if (!block.caption.isNullOrBlank()) {
                            Text(block.caption!!, color = c.secondary, fontSize = 12.5.sp)
                        }
                    }
                }
                is HGDetailBlock.Audio -> {
                    val playerId = block.id.ifBlank { block.url }
                    InlineBlockAudioPlayer(
                        block = block,
                        isActive = activeAudioPlayerId == playerId,
                        onActivate = { activeAudioPlayerId = playerId },
                    )
                }
            }
        }
    }

    val previewUrl = lightboxUrl
    if (previewUrl != null) {
        Dialog(
            onDismissRequest = { lightboxUrl = null },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Box(Modifier.fillMaxSize().background(Color.Black).clickable { lightboxUrl = null }) {
                AsyncImage(previewUrl, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                Box(
                    Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(16.dp).size(40.dp)
                        .clip(CircleShape).background(Color.Black.copy(0.62f))
                        .pressClick(0.92f, label = "关闭预览") { lightboxUrl = null },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Close, null, tint = Color.White, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun InlineBlockAudioPlayer(
    block: HGDetailBlock.Audio,
    isActive: Boolean,
    onActivate: () -> Unit,
) {
    val c = IdjThemeColors
    val context = LocalContext.current
    var isPlaying by remember(block.id) { mutableStateOf(false) }
    var posMs by remember(block.id) { mutableLongStateOf(0L) }
    var durMs by remember(block.id) { mutableLongStateOf(0L) }
    val exoPlayer = remember(isActive, block.url, block.headers) {
        if (!isActive) null else {
            ExoPlayer.Builder(context)
                .setMediaSourceFactory(DefaultMediaSourceFactory(PlayerSources.http(block.headers, lan = false, targetUrl = block.url)))
                .build().apply {
                    setMediaItem(MediaItem.fromUri(block.url))
                    playWhenReady = true
                    prepare()
                }
        }
    }
    DisposableEffect(exoPlayer) {
        if (exoPlayer == null) {
            isPlaying = false
            posMs = 0L
            durMs = 0L
            onDispose {}
        } else {
            val listener = object : Player.Listener {
                override fun onIsPlayingChanged(playing: Boolean) { isPlaying = playing }
            }
            exoPlayer.addListener(listener)
            onDispose { exoPlayer.removeListener(listener); exoPlayer.release() }
        }
    }
    LaunchedEffect(exoPlayer, isActive) {
        while (exoPlayer != null && isActive) {
            posMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            if (exoPlayer.duration > 0L) durMs = exoPlayer.duration
            kotlinx.coroutines.delay(400)
        }
    }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.card)
            .border(0.8.dp, c.hairline, RoundedCornerShape(16.dp)).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(c.accent).clickable {
                if (isActive && exoPlayer != null) {
                    if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                } else onActivate()
            },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (isActive && isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                null,
                tint = c.onAccent,
                modifier = Modifier.size(22.dp),
            )
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                block.caption?.takeIf { it.isNotBlank() } ?: "音频 · ${block.format.uppercase()}",
                color = c.text,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(formatAudioClock(posMs / 1000L), color = c.tertiary, fontSize = 11.sp)
                Slider(
                    value = if (durMs > 0L) (posMs.toFloat() / durMs.toFloat()).coerceIn(0f, 1f) else 0f,
                    onValueChange = { fraction ->
                        if (durMs > 0L && exoPlayer != null) {
                            val target = (fraction * durMs).toLong()
                            posMs = target
                            exoPlayer.seekTo(target)
                        }
                    },
                    modifier = Modifier.weight(1f).height(24.dp),
                    colors = SliderDefaults.colors(thumbColor = c.accent, activeTrackColor = c.accent),
                )
                Text(formatAudioClock(durMs / 1000L), color = c.tertiary, fontSize = 11.sp)
            }
        }
    }
}

private fun formatAudioClock(seconds: Long): String {
    val safe = seconds.coerceAtLeast(0L)
    return "${safe / 60}:${(safe % 60).toString().padStart(2, '0')}"
}

/** Range tab row of the full episode drawer: the selected segment is scrolled
 *  into view on open (boss 10:12 fig1 — grid located ep183 in 181-210 while the
 *  tab row still sat on 1-30 because nothing scrolled it). Display order follows
 *  [reversed]; tapping a tab only changes the group, manual grid scrolling is
 *  untouched. Extracted so screenshot tests render the production row. */
@Composable
internal fun EpisodeRangeTabRow(
    ranges: List<IntRange>,
    eps: List<HGEpisode>,
    group: Int,
    reversed: Boolean,
    modifier: Modifier = Modifier,
    onGroup: (Int) -> Unit,
) {
    val listState = rememberLazyListState()
    LaunchedEffect(group, reversed, ranges.size) {
        if (ranges.isNotEmpty()) {
            listState.animateScrollToItem(EpisodeGroups.displayIndex(group, reversed, ranges.size))
        }
    }
    LazyRow(state = listState, modifier = modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(ranges.size, key = { it }) { k ->
            val i = EpisodeGroups.groupAtDisplayIndex(k, reversed, ranges.size)
            ToneChip(EpisodeGroups.label(ranges[i], eps), i == group, neutral = true, small = true) { onGroup(i) }
        }
    }
}

@Stable
private class EpisodePickerState {
    var group by mutableIntStateOf(0)
    var reversed by mutableStateOf(false)
    var channelGroup by mutableStateOf<String?>(null)
}

/**
 * Two-stage Episode Section (matches redesigned iOS DramaDetailView):
 * - Single-episode long video with 1 line hides the redundant `[ 1 ]` grid.
 * - Multi-episode titles (>12 eps) display a crisp 2-row preview anchored near current resume episode + `全部 N 集 · 选集 ›`
 *   to open the full modal drawer, keeping 系列 & 演员 visible on the first screen.
 */
@Composable
private fun EpisodeSection(
    d: HGSeriesDetail,
    sid: String,
    resume: WatchProgress?,
    eps: List<HGEpisode>,
    lineIndex: Int,
    onLine: (Int) -> Unit,
    picker: EpisodePickerState,
    onPlay: (String, Int) -> Unit,
    onOpenAllEpisodes: () -> Unit,
    inset: Dp = 20.dp,
    epCols: Int = 6,
    groupSize: Int = 30,
) {
    if (d.isLive) { ChannelSection(eps, sid, resume, picker, onPlay, inset, epCols); return }
    if (d.lines.size > 1) {
        SectionHeader2("线路", "共 ${d.lines.size} 条", inset = inset, modifier = Modifier.padding(top = 20.dp))
        val lineListState = rememberLazyListState()
        LaunchedEffect(lineIndex) { lineListState.animateScrollToItem(lineIndex.coerceIn(0, d.lines.lastIndex)) }
        LazyRow(state = lineListState, modifier = Modifier.padding(top = 10.dp), contentPadding = PaddingValues(horizontal = inset), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(d.lines, key = { i, l -> "$i:${l.id}" }) { i, l ->
                ToneChip(l.name.ifBlank { "线路 ${i + 1}" }, i == lineIndex, count = l.episodes.size, enabled = l.episodes.isNotEmpty()) { onLine(i) }
            }
        }
    }
    if (eps.isEmpty()) { EmptyState("暂无剧集", note = if (d.lines.size > 1) "可以换一条线路试试" else null); return }
    // Single-episode long video with a single line needs no `[ 1 ]` episode grid.
    if (eps.size <= 1 && d.lines.size <= 1) return

    val textual = remember(eps) { !sid.all { it.isDigit() } && EpisodeNames.textual(eps) }
    val displayCols = if (textual) textColumns(epCols) else epCols
    val previewCap = displayCols * 2
    val usePreviewDrawer = eps.size > previewCap
    val totalCount = if (textual) eps.size else maxOf(if (d.lines.size > 1) 0 else d.totalEps, eps.size)

    SectionHeader2(
        title = "选集",
        note = "共 $totalCount 集",
        inset = inset,
        modifier = Modifier.padding(top = 20.dp),
    ) {
        if (usePreviewDrawer) {
            MoreLink("全部选集", onClick = onOpenAllEpisodes)
        } else if (eps.size > 1) {
            MoreLink(if (picker.reversed) "倒序" else "正序", Icons.Rounded.SwapVert) { picker.reversed = !picker.reversed }
        }
    }

    val shownIndices = remember(eps.size, resume?.episodeIndex, previewCap, usePreviewDrawer, picker.reversed) {
        if (usePreviewDrawer) {
            val cur = (resume?.episodeIndex ?: 0).coerceIn(0, eps.lastIndex)
            val start = (cur / previewCap) * previewCap
            val end = minOf(start + previewCap, eps.size)
            (start until end).toList()
        } else {
            val all = eps.indices.toList()
            if (picker.reversed) all.reversed() else all
        }
    }

    androidx.compose.animation.AnimatedContent(shownIndices, label = "eps", transitionSpec = { fadeIn(DS.select()) togetherWith fadeOut(DS.select()) }) { list ->
        EpisodeRows(
            episodes = eps,
            range = list.filter { it in eps.indices },
            columns = displayCols,
            current = resume?.episodeIndex,
            textual = textual,
            modifier = Modifier.padding(horizontal = inset).padding(top = 12.dp),
            gap = 10.dp,
        ) { i -> onPlay(sid, eps[i].ep) }
    }
}

/** Live lists opened from 收藏 / 历史: groups and channels, straight into the player. */
@Composable
private fun ChannelSection(channels: List<HGEpisode>, sid: String, resume: WatchProgress?, picker: EpisodePickerState, onPlay: (String, Int) -> Unit, inset: Dp, epCols: Int) {
    val groups = remember(channels) { channels.mapNotNull { it.page?.takeIf { p -> p.isNotBlank() } }.distinct() }
    val group = picker.channelGroup?.takeIf { it in groups } ?: resume?.let { channels.getOrNull(it.episodeIndex)?.page } ?: groups.firstOrNull()
    SectionHeader2("频道", "共 ${channels.size} 个", inset = inset, modifier = Modifier.padding(top = 20.dp))
    if (groups.size > 1) LazyRow(Modifier.padding(top = 10.dp), contentPadding = PaddingValues(horizontal = inset), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(groups, key = { it }) { name -> ToneChip(name, name == group, neutral = true, small = true) { picker.channelGroup = name } }
    }
    val shown = remember(channels, group) { channels.indices.filter { group == null || channels[it].page == group }.take(90) }
    EpisodeRows(channels, shown, textColumns(epCols), resume?.episodeIndex, textual = true, modifier = Modifier.padding(horizontal = inset).padding(top = 10.dp)) { i -> onPlay(sid, channels[i].ep) }
}

private fun episodeCountText(d: HGSeriesDetail): String = when {
    d.isLive -> "${d.episodes.size} 个频道"
    d.lines.size > 1 && d.episodes.size <= 1 -> "${d.lines.size} 条线路"
    d.episodes.size <= 1 && d.totalEps <= 1 -> ""
    else -> "全 ${maxOf(if (d.lines.size > 1) 0 else d.totalEps, d.episodes.size)} 集"
}

private fun clockText(seconds: Double): String {
    val s = seconds.toInt()
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Modifier.copyOnLongPress(text: String): Modifier {
    if (text.isEmpty()) return this
    val ctx = LocalContext.current
    val haptics = rememberHaptics()
    return combinedClickable(remember { MutableInteractionSource() }, null, onLongClickLabel = "复制剧名", onLongClick = {
        // 泛型 getSystemService(Class) 是 API 23 才有的，Android 5 上要用字符串版本
        (ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager)?.setPrimaryClip(android.content.ClipData.newPlainText("title", text))
        haptics.longPress()
        GlassToast.show("已复制剧名")
    }, onClick = {})
}

private fun dramaSourceKey(seriesId: String): String = when {
    app.iduanju.core.plugin.PluginVideo.isPlugin(seriesId) -> "plugin:" + app.iduanju.core.plugin.PluginVideo.pluginId(seriesId).orEmpty()
    seriesId.startsWith("cms:") -> "cms:" + seriesId.removePrefix("cms:").substringBefore(":")
    else -> ""
}

private fun actorSearchRoute(name: String, seriesId: String): String {
    val src = dramaSourceKey(seriesId)
    return if (src.isNotEmpty()) "actorSearch/${android.net.Uri.encode(name)}?source=${android.net.Uri.encode(src)}"
    else "actorSearch/${android.net.Uri.encode(name)}"
}

@Composable
private fun CastShelf(cast: List<app.iduanju.core.hongguo.HGCelebrity>, seriesId: String = "", inset: Dp = 20.dp) {
    val c = IdjThemeColors
    val go = app.iduanju.ui.LocalNavigate.current
    val ia = IdjApp.instance
    val fallbackPid = remember(seriesId) { app.iduanju.core.plugin.PluginVideo.pluginId(seriesId) }
    SectionHeader2("演员", inset = inset, modifier = Modifier.padding(top = 24.dp))
    LazyRow(Modifier.padding(top = 12.dp), contentPadding = PaddingValues(horizontal = inset), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        itemsIndexed(cast, key = { i, p -> "$i:${p.id}" }) { _, p ->
            Column(
                Modifier
                    .width(64.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(enabled = p.id.isNotBlank() || p.name.isNotBlank()) {
                        val pid = p.pluginId?.takeIf { it.isNotBlank() } ?: fallbackPid
                        val canOpenPerson = p.id.isNotBlank() && !pid.isNullOrBlank() && ia.plugins.hasCapability(pid, "person")
                        if (canOpenPerson) {
                            go(
                                "actor/${android.net.Uri.encode(p.id)}" +
                                    "?name=${android.net.Uri.encode(p.name)}" +
                                    "&avatar=${android.net.Uri.encode(p.avatar)}" +
                                    "&role=${android.net.Uri.encode(p.role)}" +
                                    "&intro=${android.net.Uri.encode(p.intro)}" +
                                    "&pluginId=${android.net.Uri.encode(pid)}",
                            )
                        } else if (p.name.isNotBlank()) {
                            go(actorSearchRoute(p.name, seriesId))
                        }
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.size(56.dp).clip(CircleShape).background(Brush.linearGradient(listOf(c.accent.copy(0.5f), c.accentWarm.copy(0.5f)))), contentAlignment = Alignment.Center) {
                    Text(p.name.take(1), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                    if (p.avatar.isNotEmpty()) AsyncImage(p.avatar, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                }
                Text(p.name, color = c.text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                if (p.role.isNotEmpty()) Text(p.role, color = c.secondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Clean natural-ellipsis synopsis with explicit 展开 ▾ / 收起 ▴ toggle (no half-clipped CJK overlap). */
@Composable
private fun Intro(
    text: String,
    horizontalPadding: Dp = 20.dp,
    topPadding: Dp = 12.dp,
    collapsedLines: Int = 3,
) {
    val c = IdjThemeColors
    var open by remember(text) { mutableStateOf(false) }
    var clamped by remember { mutableStateOf(false) }
    Column(
        Modifier.padding(horizontal = horizontalPadding).padding(top = topPadding).fillMaxWidth().animateContentSize(DS.panel())
            .clickable(remember { MutableInteractionSource() }, null, enabled = clamped || open) { open = !open },
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text,
            color = c.secondary,
            fontSize = 14.sp,
            lineHeight = 22.sp,
            maxLines = if (open) Int.MAX_VALUE else collapsedLines,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { if (!open) clamped = it.hasVisualOverflow },
        )
        if (clamped || open) {
            Row(Modifier.align(Alignment.End), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(if (open) "收起" else "展开", color = c.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Icon(
                    if (open) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                    null,
                    Modifier.size(16.dp),
                    tint = c.accent,
                )
            }
        }
    }
}

@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null) {
    val c = IdjThemeColors
    Row(modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = c.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.weight(1f))
        trailing?.invoke()
    }
}

/** First visible index for the season row: the current season, or the first item when it is missing/empty. */
internal fun seasonRowTargetIndex(seasonIds: List<String>, currentSid: String): Int {
    if (seasonIds.isEmpty()) return 0
    val index = seasonIds.indexOf(currentSid)
    return if (index >= 0) index else 0
}

@Composable
private fun SeasonRow(
    items: List<HGSeries>,
    currentSid: String,
    onSwitchSeason: (String) -> Unit,
    inset: Dp = 20.dp,
) {
    val go = app.iduanju.ui.LocalNavigate.current
    val sorted = remember(items) { app.iduanju.core.hongguo.SeasonParser.sorted(items.distinctBy { it.seriesId }) }
    if (sorted.size <= 1) return
    val targetIndex = seasonRowTargetIndex(sorted.map { it.seriesId }, currentSid)
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = targetIndex)
    LaunchedEffect(targetIndex) {
        if (listState.firstVisibleItemIndex != targetIndex) {
            listState.scrollToItem(targetIndex)
        }
    }
    SectionHeader2("选季", "共 ${sorted.size} 季", inset = inset, modifier = Modifier.padding(top = 20.dp)) {
        MoreLink("搜全系列", Icons.Filled.Search) {
            val current = sorted.firstOrNull { it.seriesId == currentSid } ?: sorted.firstOrNull()
            val base = app.iduanju.core.hongguo.SeasonParser.parse(current?.title.orEmpty()).base
            if (base.isNotBlank()) go(actorSearchRoute(base, currentSid))
        }
    }
    LazyRow(
        state = listState,
        modifier = Modifier.padding(top = 10.dp),
        contentPadding = PaddingValues(horizontal = inset),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(sorted, key = { it.seriesId }) { s ->
            val label = app.iduanju.core.hongguo.SeasonParser.label(s, sorted) ?: s.title
            ToneChip(label, s.seriesId == currentSid) { onSwitchSeason(s.seriesId) }
        }
    }
}

@Composable
internal fun RecommendationsShelf(
    items: List<HGSeries>,
    currentId: String,
    onOpen: (String) -> Unit,
    inset: Dp = 20.dp,
) {
    val c = IdjThemeColors
    val visible = remember(items, currentId) {
        items.filter { it.seriesId != currentId && it.title.isNotBlank() }
            .distinctBy { it.seriesId }
    }
    if (visible.isEmpty()) return
    SectionHeader2("相关推荐", "${visible.size} 个视频", inset = inset, modifier = Modifier.padding(top = 24.dp))
    Column(Modifier.fillMaxWidth().padding(horizontal = inset).padding(top = 8.dp)) {
        visible.forEachIndexed { index, item ->
            if (index > 0) {
                Spacer(Modifier.fillMaxWidth().height(1.dp).background(c.hairline))
            }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val thumbnailWidth = minOf(maxWidth * 0.46f, 220.dp)
                Row(
                    Modifier.fillMaxWidth()
                        .testTag("detail.recommendation.${item.seriesId}")
                        .pressClick(0.97f, label = item.title) { onOpen(item.seriesId) }
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        Modifier.width(thumbnailWidth)
                            .aspectRatio(16f / 9f)
                            .testTag("detail.recommendation.thumbnail.${item.seriesId}"),
                    ) {
                        PosterArt(item.cover, Modifier.fillMaxSize(), corner = 10.dp)
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            item.title,
                            color = c.text,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            lineHeight = 20.sp,
                        )
                        item.author?.takeIf { it.isNotBlank() }?.let {
                            Text(it, color = c.secondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        val meta = listOfNotNull(
                            item.subtitle?.takeIf { it.isNotBlank() },
                            item.playCount.takeIf { it > 0L }?.let { "${recommendationCountText(it)} 播放" },
                        ).distinct().joinToString(" · ")
                        if (meta.isNotEmpty()) {
                            Text(meta, color = c.secondary, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

private fun recommendationCountText(count: Long): String = when {
    count >= 100_000_000L -> "%.1f亿".format(count / 100_000_000.0)
    count >= 10_000L -> "%.1f万".format(count / 10_000.0)
    else -> count.toString()
}

private data class SwitchSourceCandidate(
    val sourceKey: String,
    val sourceLabel: String,
    val series: HGSeries,
    val tier: Int,
)

/** 一次性内存提示：全屏播放器内切季（选集面板切季 / 下一剧自动切季走 RootScreen 的
 * onSwitchSeries 替换播放器路由）后，返回其下方的详情条目时应停在新季，而不是详情
 * 离开时的季。RootScreen 在替换导航前以「详情条目的 NavBackStackEntry.id」publish，
 * 详情只在组合首次建立时按自己的条目 id take 一次（拿到即清，错配也清，不会漏进别的
 * 详情、也不会因从别处进播放器再退回首页而残留误命中）；进程重建时无此提示，由
 * saveable 的 activeSid 兜底（播放器内切季那一跳在进程死亡后回到旧季，可接受）。 */
internal object DetailReturnHint {
    private var entryId: String? = null
    private var targetSid: String? = null

    fun publish(detailEntryId: String, toSid: String) {
        entryId = detailEntryId
        targetSid = toSid
    }

    fun take(forEntryId: String?): String? {
        if (forEntryId == null) return null
        val e = entryId
        val t = targetSid
        entryId = null
        targetSid = null
        return t.takeIf { e == forEntryId && !it.isNullOrBlank() }
    }
}

internal data class DetailSourceSession(
    val activeSid: String,
    val homeFolderOrigin: app.iduanju.data.HomeFolderPlaybackOrigin?,
) {
    fun switchTo(
        seriesId: String,
        targetOrigin: app.iduanju.data.HomeFolderPlaybackOrigin? = null,
    ): DetailSourceSession = copy(
        activeSid = seriesId,
        homeFolderOrigin = targetOrigin?.takeIf { it.folderId.isNotBlank() } ?: homeFolderOrigin,
    )
}

internal fun sourceKeyOfSid(sid: String): String = app.iduanju.data.sourceKeyOfSid(sid)

internal fun mergeSwitchableSources(
    currentSid: String,
    pluginSources: List<Pair<String, String>>,
    cmsSources: List<Pair<String, String>>,
    tvboxSources: List<Pair<String, String>>,
): List<Pair<String, String>> {
    val curKey = sourceKeyOfSid(currentSid)
    val seen = HashSet<String>()
    val out = ArrayList<Pair<String, String>>(pluginSources.size + cmsSources.size + tvboxSources.size)
    for (group in listOf(pluginSources, cmsSources, tvboxSources)) {
        for (entry in group) {
            if (entry.first != curKey && seen.add(entry.first)) {
                out += entry
            }
        }
    }
    return out
}

private fun collectSwitchableSources(ia: IdjApp, currentSid: String): List<Pair<String, String>> {
    val adult = ia.cms.adultUnlocked
    val st = ia.settings
    val pluginSources = ia.plugins.visible(adult)
        .filter { it.type == "video" || it.type == "shortdrama" }
        .map { p ->
            val k = "plugin:${p.id}"
            k to st.displayLabel(k, p.name)
        }
    val cmsSources = if (st.enableCMS) {
        ia.cms.visibleSites.map { s ->
            val k = "cms:${s.key}"
            k to st.displayLabel(k, s.name)
        }
    } else {
        emptyList()
    }
    val tvboxSources = ia.tvbox.activeRepo?.let { repo ->
        ia.tvbox.visibleSites(repo, adult)
            .filter {
                it.site.searchable &&
                    it.site.kind != app.iduanju.core.tvbox.SiteKind.Unsupported &&
                    (!it.site.kind.isCode || repo.trusted)
            }
            .map { ref -> "tvb:${ref.uid}" to ref.site.name }
    }.orEmpty()
    return mergeSwitchableSources(currentSid, pluginSources, cmsSources, tvboxSources)
}

@Composable
private fun SwitchSourceSheet(
    currentSid: String,
    currentSourceName: String,
    currentTitle: String,
    currentEpCount: Int,
    sources: List<Pair<String, String>>,
    onDismiss: () -> Unit,
    onSelect: (SwitchSourceCandidate) -> Unit,
) {
    val c = IdjThemeColors
    val ia = IdjApp.instance
    var loading by remember(currentSid, currentTitle) { mutableStateOf(true) }
    var searchedCount by remember(currentSid, currentTitle) { mutableIntStateOf(0) }
    var candidates by remember(currentSid, currentTitle) { mutableStateOf<List<SwitchSourceCandidate>>(emptyList()) }

    LaunchedEffect(currentSid, currentTitle, sources) {
        val q = currentTitle.trim()
        if (q.isEmpty() || sources.isEmpty()) {
            loading = false
            candidates = emptyList()
            return@LaunchedEffect
        }
        loading = true
        searchedCount = 0
        val collected = java.util.Collections.synchronizedList(ArrayList<SwitchSourceCandidate>())
        val seen = java.util.Collections.synchronizedSet(HashSet<String>())

        withContext(Dispatchers.IO) {
            val searchLimit = Semaphore(8)
            coroutineScope {
                sources.forEach { (srcKey, srcLabel) ->
                    launch {
                        val items: List<HGSeries> = searchLimit.withPermit {
                            try {
                                withTimeoutOrNull(12_000L) {
                                    when {
                                        srcKey.startsWith("plugin:") -> ia.plugins.video(srcKey.removePrefix("plugin:")).search(q, 1, null).items
                                        srcKey.startsWith("cms:") -> ia.cms.site(srcKey.removePrefix("cms:"))?.let {
                                            app.iduanju.core.cms.MacCMS.search(it, q, 1).items
                                        }.orEmpty()
                                        srcKey.startsWith("tvb:") -> {
                                            val uid = srcKey.removePrefix("tvb:")
                                            ia.tvbox.engine.search(uid, q, 1).items
                                                .filter { !it.folder && it.action.isEmpty() }
                                                .map { v ->
                                                    HGSeries(
                                                        seriesId = v.sid,
                                                        title = v.title,
                                                        cover = v.cover,
                                                        subtitle = v.remark.ifEmpty { null },
                                                    )
                                                }
                                        }
                                        else -> emptyList()
                                    }
                                }.orEmpty()
                            } catch (e: CancellationException) {
                                currentCoroutineContext().ensureActive()
                                emptyList()
                            } catch (_: Throwable) {
                                emptyList()
                            }
                        }

                        for (it in items) {
                            if (it.seriesId != currentSid && seen.add(it.seriesId)) {
                                val tier = app.iduanju.core.util.SearchResultGrouper.switchSourceMatchTier(it.title, q)
                                if (tier <= 2) {
                                    collected += SwitchSourceCandidate(
                                        sourceKey = srcKey,
                                        sourceLabel = srcLabel,
                                        series = it,
                                        tier = tier,
                                    )
                                }
                            }
                        }
                        val snap = synchronized(collected) { collected.toList() }
                            .sortedWith(compareBy<SwitchSourceCandidate> { it.tier }.thenByDescending { it.series.episodeCount })
                        withContext(Dispatchers.Main) {
                            searchedCount += 1
                            candidates = snap
                        }
                    }
                }
            }
        }
        loading = false
    }

    val subText = if (loading) {
        "正在搜索其他片源（$searchedCount/${maxOf(sources.size, 1)}）…"
    } else {
        buildString {
            if (currentSourceName.isNotBlank()) append("当前：$currentSourceName · ")
            append("找到 ${candidates.size} 个候选片源")
        }
    }

    GlassBottomSheet(
        onDismissRequest = onDismiss,
        title = "换源",
        doneText = "关闭",
        scroll = true,
    ) {
        Column(Modifier.fillMaxWidth().padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(subText, color = c.secondary, fontSize = 12.5.sp)

            if (loading && candidates.isEmpty()) {
                Box(Modifier.fillMaxWidth().padding(vertical = 36.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        GlassSpinner(size = 24.dp, stroke = 2.4.dp)
                        Text("正在并发搜索「$currentTitle」…", color = c.secondary, fontSize = 13.sp)
                    }
                }
            } else if (candidates.isEmpty()) {
                Box(Modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) {
                    Text("已搜索 ${sources.size} 个已启用片源，未找到「$currentTitle」的相关片源", color = c.secondary, fontSize = 13.sp)
                }
            } else {
                candidates.forEach { cand ->
                    val item = cand.series
                    val extraEps = if (currentEpCount > 0 && item.episodeCount > currentEpCount) item.episodeCount - currentEpCount else 0
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(c.card)
                            .border(0.7.dp, c.cardBorder, RoundedCornerShape(14.dp))
                            .pressClick(0.98f, label = "${cand.sourceLabel} ${item.title}") { onSelect(cand) }
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        PosterArt(item.cover, Modifier.size(54.dp, 72.dp), corner = 10.dp)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Box(
                                    Modifier.height(20.dp).clip(CircleShape).background(c.accentSoft).padding(horizontal = 7.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(cand.sourceLabel, color = c.accent, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                }
                                if (extraEps > 0) {
                                    Box(
                                        Modifier.height(20.dp).clip(CircleShape).background(c.accent).padding(horizontal = 7.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text("多 $extraEps 集", color = c.onAccent, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                                    }
                                } else if (cand.tier == 0) {
                                    Box(
                                        Modifier.height(20.dp).clip(CircleShape).background(c.glass).padding(horizontal = 6.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text("同名", color = c.secondary, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                            Text(item.title, color = c.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val meta = listOfNotNull(
                                if (item.episodeCount > 0) "共 ${item.episodeCount} 集" else null,
                                item.subtitle?.takeIf { it.isNotBlank() },
                                item.author?.takeIf { it.isNotBlank() },
                            ).joinToString(" · ")
                            if (meta.isNotEmpty()) {
                                Text(meta, color = c.secondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(18.dp), tint = c.tertiary)
                    }
                }
            }
        }
    }
}
