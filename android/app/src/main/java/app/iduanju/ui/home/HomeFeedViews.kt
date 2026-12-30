package app.iduanju.ui.home

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.iduanju.ui.components.*
import app.iduanju.ui.player.VideoDownloads
import dev.chrisbanes.haze.hazeSource

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.FilterAltOff
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VerticalAlignTop
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.zIndex
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.PauseCircle
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.runtime.*
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.iduanju.IdjApp
import app.iduanju.core.cms.CMSSite
import app.iduanju.core.hongguo.HGRankGenre
import app.iduanju.core.hongguo.HGRankSub
import app.iduanju.core.hongguo.HGSeries
import app.iduanju.data.WatchProgress
import app.iduanju.plugin.PluginStore
import app.iduanju.ui.Routes
import app.iduanju.ui.theme.IdjAccentDark
import app.iduanju.ui.theme.IdjThemeColors
import coil.compose.AsyncImage
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext


/**
 * 首页分类行横滑只滚分类本身，不得触发外层 HorizontalPager 切分组（老板 2026-12-26：
 * “滑动这个分类的时候不要触发切换分组，我有时候只是想往后滑动一下分类”）。
 *
 * 分类行嵌在翻页页的纵向列表里，手势仲裁上外层 pager 会先拿到横向位移（父 Pager 的
 * nested-scroll PreScroll 先于内层 LazyRow 消费，滑到分类行尽头后余量也会继续链给 pager），
 * 所以这里在 Initial pass 拦截：累计位移明确横向后，逐个事件 consume 并手动 scrollBy 行状态，
 * pager 与纵向列表都收不到这段横滑；明确纵向或只是点按（点分类芯片）时不 consume，原样放行。
 * 行滑到头继续推也只吃掉，不再翻页；松手带速度时按速度补一段短 fling。
 */
@Composable
internal fun Modifier.categoryRowOwnsHorizontalDrag(state: LazyListState): Modifier {
    val scope = rememberCoroutineScope()
    return pointerInput(state) {
        val touchSlopPx = viewConfiguration.touchSlop
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var horizPx = 0f
            var vertPx = 0f
            var dragging = false
            val tracker = VelocityTracker()
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) {
                    if (dragging) {
                        val vx = tracker.calculateVelocity().x
                        if (kotlin.math.abs(vx) > 200f) {
                            val flingPx = (-vx * 0.25f).coerceIn(-1200f, 1200f)
                            scope.launch { state.animateScrollBy(flingPx, tween(300)) }
                        }
                    }
                    if (dragging) change.consume()
                    break
                }
                val dx = change.position.x - change.previousPosition.x
                val dy = change.position.y - change.previousPosition.y
                if (!dragging) {
                    horizPx += dx
                    vertPx += dy
                    if (kotlin.math.abs(horizPx) > touchSlopPx && kotlin.math.abs(horizPx) > kotlin.math.abs(vertPx)) {
                        dragging = true
                        tracker.addPointerInputChange(change)
                        change.consume()
                        scope.launch { state.scrollBy(-horizPx) }
                    }
                } else {
                    tracker.addPointerInputChange(change)
                    change.consume()
                    scope.launch { state.scrollBy(-dx) }
                }
            }
        }
    }
}

/**
 * Savers that normalize a near-top residual restore (see
 * [homeNearTopResidual]) to true item 0 / offset 0 at restore time, so the
 * settled first frame is the poster at the very top with no pinned melt band
 * and no scroll is issued while a pager swipe is still laying out the page
 * (issuing scrollToItem then raced the first-layout wait and crashed under
 * the screenshot harness). The saved format mirrors the stock
 * LazyListState/LazyGridState savers exactly: [index, offset]. Deeper
 * remembered positions restore untouched, preserving per-group positions.
 */
@Composable
internal fun rememberHomeListSaver(entryEpoch: Int): Saver<LazyListState, Any> {
    val thresholdPx = with(LocalDensity.current) { 48.dp.roundToPx() }
    return remember(thresholdPx, entryEpoch) {
        listSaver<LazyListState, Any>(
            save = { listOf(it.firstVisibleItemIndex, it.firstVisibleItemScrollOffset, entryEpoch) },
            restore = { saved ->
                val (idx, off) = homeSaverRestoreIndex(
                    (saved[0] as Number).toInt(), (saved[1] as Number).toInt(),
                    (saved.getOrNull(2) as? Number)?.toInt(), entryEpoch, thresholdPx,
                )
                LazyListState(idx, off)
            },
        )
    }
}

@Composable
internal fun rememberHomeGridSaver(entryEpoch: Int): Saver<LazyGridState, Any> {
    return remember(entryEpoch) {
        listSaver<LazyGridState, Any>(
            save = { listOf(it.firstVisibleItemIndex, it.firstVisibleItemScrollOffset, entryEpoch) },
            restore = { saved ->
                val (idx, off) = homeSaverRestoreIndex(
                    (saved[0] as Number).toInt(), (saved[1] as Number).toInt(),
                    (saved.getOrNull(2) as? Number)?.toInt(), entryEpoch, -1,
                )
                LazyGridState(idx, off)
            },
        )
    }
}

/**
 * Warm-collapse follow-up only: while the page stays composed, the hero cache
 * turning warm collapses the top spacer (headerH -> 0dp) and a resting
 * position inside that spacer reappears as item 1 / offset 0. Snap that case
 * to true top. The false->true transition is required so a page that merely
 * (re)enters composition warm is left to the saver normalization above instead
 * of issuing a scroll mid-swipe.
 */
@Composable
internal fun SnapHomeNearTopResidual(list: LazyListState, heroVisible: Boolean? = null) {
    val thresholdPx = with(LocalDensity.current) { 48.dp.roundToPx() }
    var wasHeroVisible by remember(list) { mutableStateOf(heroVisible) }
    LaunchedEffect(list, heroVisible) {
        val warmed = heroVisible == true && wasHeroVisible == false
        wasHeroVisible = heroVisible
        if (!warmed) return@LaunchedEffect
        if (list.layoutInfo.totalItemsCount <= 1 || list.layoutInfo.visibleItemsInfo.isEmpty()) return@LaunchedEffect
        if (homeNearTopResidual(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset, thresholdPx)) {
            runCatching { list.scrollToItem(0, 0) }
                .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
        }
    }
}

/**
 * First entry under a fresh epoch (see [homeFreshEpochEntry]) must settle at
 * the very top. One check per settle moment: first layout, pager settling
 * on this page ([active] false -> true), and the hero warming
 * ([heroVisible] false -> true, topspacer collapsing from headerH to 0dp).
 * The warm/settle relaunches matter because the first-layout check may run
 * against the skeleton topspacer stage — or be cancelled when a transiently
 * composed page is disposed mid-swipe — leaving a restored deep position
 * (category row) as the final landing. Only the first settled launch
 * decides (see snapDecided below), so ordinary user scrolling afterwards
 * is never yanked back by a later hero/active relaunch.
 */
@Composable
internal fun SnapHomeFreshEpochToTop(
    freshEpochEntry: Boolean,
    entryEpoch: Int,
    totalItems: () -> Int,
    firstVisible: () -> Pair<Int, Int>,
    heroVisible: Boolean? = null,
    active: Boolean = true,
    contentReady: Boolean = true,
    resetKey: Any? = null,
    scrollTop: suspend () -> Unit,
) {
    // Exactly one snap decision per fresh entry composition: the first
    // launch that runs settled (active) with a laid-out list decides, then
    // later heroWarm/active relaunches must not yank a page the user has
    // since scrolled back to the top (screenshot-verified: hero flips can
    // land after a deliberate scroll). A launch cancelled before deciding
    // (page disposed mid-swipe) leaves this false for the next composition.
    var snapDecided by remember(entryEpoch, freshEpochEntry, resetKey) { mutableStateOf(false) }
    LaunchedEffect(entryEpoch, freshEpochEntry, heroVisible, active, contentReady, resetKey) {
        if (!freshEpochEntry || !active || snapDecided) return@LaunchedEffect
        // Grids pass contentReady=false while only skeleton rows are laid out:
        // deciding then would consume the one shot at (0,0), after which the
        // hero/chips rows inserted on data arrival re-anchor the lazy grid by
        // item key and strand the fresh page on the category/continue row
        // (boss 2026-12-30 plugin screenshots). Wait for real items, decide
        // exactly once on the settled structure, and let [resetKey] (grid
        // category / board / bucket) re-arm the shot for a different list
        // shown by the same composition.
        snapshotFlow { totalItems() > 0 && contentReady }.first { it }
        snapDecided = true
        val (firstIndex, firstOffset) = firstVisible()
        if (!homeFreshSnapNeedsScroll(freshEpochEntry, heroVisible, totalItems(), firstIndex, firstOffset)) return@LaunchedEffect
        runCatching { scrollTop() }
            .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
    }
}

@Composable
internal fun FeedPage(source: HomeSource, onOpen: (String) -> Unit, homeFolder: app.iduanju.data.HomeFolder? = null) {
    val subs = remember(source) { source.subs() }
    if (subs.isEmpty()) { EmptyState("「${source.label}」Android 版尚未移植", Modifier.padding(top = 80.dp)); return }
    val tab = subs.getOrNull(HomeSubSel.map[source.label] ?: 0) ?: subs.first()
    val boards = remember(tab) { (tab as? HomeTab.Hongguo)?.g?.let { g -> g.subs.map { BoardSpec.Hongguo(g, it) } } ?: emptyList() }
    val entryEpoch = LocalHomeEntryEpoch.current
    val listBucketKey = homeFeedListBucketKey(source.label, tab.subLabel)
    val listBuckets = LocalHomeFeedListBuckets.current
    val listBucket = remember(listBucketKey, listBuckets) { listBuckets?.bucket(listBucketKey) ?: HomeFeedListBuckets.Bucket() }
    val listThresholdPx = with(LocalDensity.current) { 48.dp.roundToPx() }
    val freshEpochEntry = remember(listBucketKey, entryEpoch, listBuckets) { homeFreshEpochEntry(listBucket.epoch, entryEpoch) }
    val listInit = homeListRestoreIndex(listBucket.epoch, entryEpoch, listBucket.firstIndex, listBucket.firstOffset, listThresholdPx)
    val list = rememberSaveable(listBucketKey, entryEpoch, saver = rememberHomeListSaver(entryEpoch)) { LazyListState(listInit.first, listInit.second) }
    val entryActive = LocalHomeEntryActive.current
    val wasEntryActive = remember(listBucketKey, list) { mutableStateOf(entryActive) }
    SideEffect { if (entryActive) wasEntryActive.value = true }
    DisposableEffect(listBucketKey, list, entryEpoch, listBucket) {
        onDispose {
            // Only a truly settled-on page marks its bucket visited; a page
            // composed transiently mid-swipe must not claim this epoch.
            if (wasEntryActive.value) {
                listBucket.firstIndex = list.firstVisibleItemIndex
                listBucket.firstOffset = list.firstVisibleItemScrollOffset
                listBucket.epoch = entryEpoch
            }
        }
    }
    val feedHeroVisibleNow = !boards.firstOrNull()?.let { BoardCache.items[it.id] }.isNullOrEmpty()
    SnapHomeFreshEpochToTop(freshEpochEntry, entryEpoch, { list.layoutInfo.totalItemsCount }, { list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset }, feedHeroVisibleNow, entryActive, resetKey = listBucketKey) { list.scrollToItem(0, 0) }
    ReportScrolled(list)
    // 修订号参与 key：同步重建了首页缓存后必须重新拉取，否则会一直停在骨架屏。
    LaunchedEffect(tab, HomeCacheRevision.value) { boards.firstOrNull()?.let { BoardCache.load(it) } }

    val subTabs: @Composable (Modifier) -> Unit = { m ->
        ContinuityCapsuleTabs(subs, tab, { it.subLabel }, { HomeSubSel.map[source.label] = subs.indexOf(it) }, m)
    }
    val headerH = LocalHomeHeaderHeight.current
    val topInset = LocalHomeTopInset.current
    val heroReport = LocalHomeHeroVisible.current
    if (tab == HomeTab.ActorRank) {
        SideEffect { heroReport(false) }
        Box(Modifier.fillMaxSize().padding(top = headerH)) {
            app.iduanju.ui.profile.ActorRankList(rootBottomInset() + 16.dp, list) { subTabs(Modifier.padding(bottom = 6.dp)) }
        }
        return
    }
    val metrics = LocalLayoutMetrics.current
    val library = IdjApp.instance.library
    val adultUnlocked = HomeAdultAccess.state.unlocked
    val homeFolders = IdjApp.instance.settings.homeFolders
    val adultIds = adultHomeFolderIds(homeFolders)
    val adultSourceKeys = adultHomeFolderSourceKeys(homeFolders)
    val folderSourceKeys = homeFolderSourceKeysForId(homeFolders, homeFolder?.id)
    val watching by remember(homeFolder?.id, homeFolder?.adult, adultUnlocked, adultIds, adultSourceKeys, folderSourceKeys) {
        derivedStateOf {
            library.visibleContinueWatching(
                adultIds,
                adultUnlocked,
                homeFolder?.id,
                homeFolder?.adult == true,
                adultSourceKeys,
                folderSourceKeys,
            ).take(10)
        }
    }
    val heroVisible = !boards.firstOrNull()?.let { BoardCache.items[it.id] }.isNullOrEmpty()
    // Skeleton stage already holds the final hero structure: collapsing the
    // topspacer only once warm shifted the whole page up by headerH about a
    // second after first entry (boss 2026-12-30 flicker on 1.1.37). A failed
    // or empty board keeps the header-height spacer below the floating bar.
    val heroPending = boards.firstOrNull()
        ?.let { BoardCache.items[it.id] == null && BoardCache.failed[it.id] == null } ?: true
    SideEffect { heroReport(heroVisible && topInset == 0.dp) }
    SnapHomeNearTopResidual(list, heroVisible)
    val scope = rememberCoroutineScope()
    var refreshing by remember(tab) { mutableStateOf(false) }
    GlassPullToRefresh(refreshing, {
        if (!refreshing) scope.launch {
            refreshing = true
            try { boards.mapNotNull { BoardCache.load(it, force = true) }.joinAll() } finally { refreshing = false }
        }
    }, Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(bottom = rootBottomInset() + 16.dp)) {
            // Always emit the spacer (0dp once the hero is cached) so saved scroll
            // indices keep the same meaning cold vs warm; removing it when content
            // arrived shifted the restored anchor by one item (hero <-> category row).
            item("topspacer", "topspacer") { Spacer(Modifier.height(if (homeHeroTopZero(heroVisible, heroPending)) 0.dp else headerH)) }
            item("hero", "hero") { FeedHero(boards.firstOrNull(), onOpen) }
            if (subs.size > 1) item("tabs", "tabs") { subTabs(Modifier.padding(horizontal = metrics.pagePadding).padding(top = 14.dp, bottom = 6.dp)) }
            if (watching.isNotEmpty()) item("watching", "watching") {
                Box(Modifier.padding(top = 24.dp)) { ContinueRow(watching, onOpen) }
            }
            itemsIndexed(boards, key = { _, b -> b.id }, contentType = { _, _ -> "shelf" }) { n, b -> BoardShelf(b, n == 0, onOpen) }
        }
    }
}

/** Native editorial home layout for plugins: SegmentedTabs + PosterHero + ContinueRow + BoardShelf + optional 剧星榜. */
@Composable
internal fun PluginEditorialPage(p: PluginStore.Installed, isPrimary: Boolean, onOpen: (String) -> Unit, homeFolder: app.iduanju.data.HomeFolder? = null) {
    val feed: HomeFeedState = viewModel()
    val cats = PluginEditorialCache.categories[p.id]
    var bootstrapped by remember(p.id) { mutableStateOf(cats != null) }
    var bootErr by remember(p.id) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    suspend fun bootstrap(force: Boolean = false) {
        if (!force && PluginEditorialCache.categories[p.id] != null) {
            bootstrapped = true
            return
        }
        bootErr = null
        bootErr = feed.bootstrap(p, force)
        bootstrapped = true
    }

    LaunchedEffect(p.id, p.version, cats == null) { bootstrap(cats == null) }

    val tabs = remember(p.id, cats) { buildPluginSubTabs(p, cats.orEmpty()) }
    if (!bootstrapped && cats == null) {
        val metrics = LocalLayoutMetrics.current
        Column(Modifier.fillMaxSize().padding(top = LocalHomeHeaderHeight.current + 12.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
            SkeletonBlock(Modifier.padding(horizontal = metrics.pagePadding).fillMaxWidth().height(if (metrics.tier == SizeTier.Compact) 178.dp else 204.dp), 22.dp)
            Row(Modifier.padding(horizontal = metrics.pagePadding), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                repeat(if (metrics.tier == SizeTier.Compact) 3 else 5) { PosterSkeleton(Modifier.weight(1f)) }
            }
        }
        return
    }
    if (bootErr != null && cats == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            ErrorState("加载失败", note = bootErr) { scope.launch { bootstrap(true) } }
        }
        return
    }
    if (tabs.isEmpty()) {
        PluginFeedPage(p, onOpen, isPrimary = isPrimary, homeFolder = homeFolder)
        return
    }

    val selIdx = (PluginEditorialCache.selectedTab[p.id] ?: 0).coerceIn(0, tabs.lastIndex)
    val active = tabs[selIdx]
    val singleBoard = (active as? PluginSubTab.Group)?.boards?.singleOrNull()
    if (singleBoard != null) {
        PluginSingleBoardPage(singleBoard, tabs, active, isPrimary, onOpen, homeFolder) { tp ->
            PluginEditorialCache.selectedTab[p.id] = tabs.indexOf(tp).coerceAtLeast(0)
        }
        return
    }
    val entryEpoch = LocalHomeEntryEpoch.current
    val listBucketKey = "pl:${p.id}:${active.id}"
    val listBuckets = LocalHomeFeedListBuckets.current
    val listBucket = remember(listBucketKey, listBuckets) { listBuckets?.bucket(listBucketKey) ?: HomeFeedListBuckets.Bucket() }
    val listThresholdPx = with(LocalDensity.current) { 48.dp.roundToPx() }
    val freshEpochEntry = remember(listBucketKey, entryEpoch, listBuckets) { homeFreshEpochEntry(listBucket.epoch, entryEpoch) }
    val listInit = homeListRestoreIndex(listBucket.epoch, entryEpoch, listBucket.firstIndex, listBucket.firstOffset, listThresholdPx)
    val list = rememberSaveable(listBucketKey, entryEpoch, saver = rememberHomeListSaver(entryEpoch)) { LazyListState(listInit.first, listInit.second) }
    val entryActive = LocalHomeEntryActive.current
    val wasEntryActive = remember(listBucketKey, list) { mutableStateOf(entryActive) }
    SideEffect { if (entryActive) wasEntryActive.value = true }
    DisposableEffect(listBucketKey, list, entryEpoch, listBucket) {
        onDispose {
            if (wasEntryActive.value) {
                listBucket.firstIndex = list.firstVisibleItemIndex
                listBucket.firstOffset = list.firstVisibleItemScrollOffset
                listBucket.epoch = entryEpoch
            }
        }
    }
    val edHeroVisibleNow = (active as? PluginSubTab.Group)?.boards?.firstOrNull()?.let { !BoardCache.items[it.id].isNullOrEmpty() }
    SnapHomeFreshEpochToTop(freshEpochEntry, entryEpoch, { list.layoutInfo.totalItemsCount }, { list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset }, edHeroVisibleNow, entryActive, resetKey = listBucketKey) { list.scrollToItem(0, 0) }
    ReportScrolled(list)

    val subTabsRowState = rememberLazyListState()
    val subTabs: @Composable (Modifier) -> Unit = { m ->
        if (tabs.size > 4) {
            LazyRow(
                state = subTabsRowState,
                modifier = m.fillMaxWidth().categoryRowOwnsHorizontalDrag(subTabsRowState),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(tabs, key = { it.id }) { t ->
                    OptionChip(t.label, t == active, minHeight = 36.dp) {
                        PluginEditorialCache.selectedTab[p.id] = tabs.indexOf(t).coerceAtLeast(0)
                    }
                }
            }
        } else {
            ContinuityCapsuleTabs(tabs, active, { it.label }, { PluginEditorialCache.selectedTab[p.id] = tabs.indexOf(it).coerceAtLeast(0) }, m)
        }
    }

    if (active is PluginSubTab.ActorRank) {
        val rankHeroReport = LocalHomeHeroVisible.current
        SideEffect { rankHeroReport(false) }
        Box(Modifier.fillMaxSize().padding(top = LocalHomeHeaderHeight.current)) {
            app.iduanju.ui.profile.ActorRankList(rootBottomInset() + 16.dp, list, preferredPluginId = p.id) {
                if (tabs.size > 1) subTabs(Modifier.padding(bottom = 6.dp))
            }
        }
        return
    }

    val boards = (active as PluginSubTab.Group).boards
    LaunchedEffect(p.id, active.id, HomeCacheRevision.value) { boards.firstOrNull()?.let { BoardCache.load(it) } }
    val metrics = LocalLayoutMetrics.current
    val library = IdjApp.instance.library
    val adultUnlocked = HomeAdultAccess.state.unlocked
    val homeFolders = IdjApp.instance.settings.homeFolders
    val adultIds = adultHomeFolderIds(homeFolders)
    val adultSourceKeys = adultHomeFolderSourceKeys(homeFolders)
    val folderSourceKeys = homeFolderSourceKeysForId(homeFolders, homeFolder?.id)
    val watching by remember(homeFolder?.id, homeFolder?.adult, adultUnlocked, adultIds, adultSourceKeys, folderSourceKeys) {
        derivedStateOf {
            library.visibleContinueWatching(
                adultIds,
                adultUnlocked,
                homeFolder?.id,
                homeFolder?.adult == true,
                adultSourceKeys,
                folderSourceKeys,
            ).take(10)
        }
    }
    var refreshing by remember(p.id, active.id) { mutableStateOf(false) }
    val edHeaderH = LocalHomeHeaderHeight.current
    val edTopInset = LocalHomeTopInset.current
    val edHeroVisible = !boards.firstOrNull()?.let { BoardCache.items[it.id] }.isNullOrEmpty()
    val edHeroPending = boards.firstOrNull()
        ?.let { BoardCache.items[it.id] == null && BoardCache.failed[it.id] == null } ?: true
    val edHeroReport = LocalHomeHeroVisible.current
    SideEffect { edHeroReport(edHeroVisible && edTopInset == 0.dp) }
    SnapHomeNearTopResidual(list, edHeroVisible)

    GlassPullToRefresh(refreshing, {
        if (!refreshing) scope.launch {
            refreshing = true
            try { boards.mapNotNull { BoardCache.load(it, force = true) }.joinAll() } finally { refreshing = false }
        }
    }, Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(bottom = rootBottomInset() + 16.dp)) {
            // Always emit the spacer (0dp once warm): see FeedPage — a spacer that
            // disappears on content arrival shifts restored scroll indices by one.
            item("topspacer", "topspacer") { Spacer(Modifier.height(if (homeHeroTopZero(edHeroVisible, edHeroPending)) 0.dp else edHeaderH)) }
            item("hero", "hero") { FeedHero(boards.firstOrNull(), onOpen) }
            if (tabs.size > 1) item("tabs", "tabs") { subTabs(Modifier.padding(horizontal = metrics.pagePadding).padding(top = 14.dp, bottom = 6.dp)) }
            if (watching.isNotEmpty()) item("watching", "watching") {
                Box(Modifier.padding(top = 24.dp)) { ContinueRow(watching, onOpen) }
            }
            itemsIndexed(boards, key = { _, b -> b.id }, contentType = { _, _ -> "shelf" }) { n, b -> BoardShelf(b, n == 0, onOpen) }
        }
    }
}

// List-page scroll buckets live in HomeFeedListBuckets (HomeScreen.kt),
// scoped to one HomeScreen instance so positions cannot leak across it.

private object PluginSingleBoardCache {
    class Bucket(
        val items: MutableList<HGSeries> = mutableListOf(),
        var page: Int = 1,
        var nextOffset: Int = 0,
        var sessionId: String? = null,
        var hasMore: Boolean = true,
        var loaded: Boolean = false,
        var firstIndex: Int = 0,
        var firstOffset: Int = 0,
        var epoch: Int = -1,
    )
    val buckets = java.util.concurrent.ConcurrentHashMap<String, Bucket>()
    fun bucket(boardId: String): Bucket = buckets.computeIfAbsent(boardId) { Bucket() }
}

@Composable
private fun PluginSingleBoardPage(
    board: BoardSpec,
    tabs: List<PluginSubTab>,
    active: PluginSubTab,
    isPrimary: Boolean,
    onOpen: (String) -> Unit,
    homeFolder: app.iduanju.data.HomeFolder?,
    onSelectTab: (PluginSubTab) -> Unit,
) {
    val boardId = board.id
    val metrics = LocalLayoutMetrics.current
    val scope = rememberCoroutineScope()
    val bucket = remember(boardId) { PluginSingleBoardCache.bucket(boardId) }
    val items = remember(boardId) { mutableStateListOf<HGSeries>().apply { addAll(bucket.items) } }
    var page by remember(boardId) { mutableIntStateOf(bucket.page) }
    var hasMore by remember(boardId) { mutableStateOf(bucket.hasMore) }
    var loading by remember(boardId) { mutableStateOf(false) }
    var refreshing by remember(boardId) { mutableStateOf(false) }
    var error by remember(boardId) { mutableStateOf<String?>(null) }
    val entryEpoch = LocalHomeEntryEpoch.current
    val freshEpochEntry = remember(boardId, entryEpoch) { homeFreshEpochEntry(bucket.epoch, entryEpoch) }
    val gridInit = homeGridRestoreIndex(bucket.epoch, entryEpoch, bucket.firstIndex, bucket.firstOffset)
    val grid = rememberSaveable(boardId, entryEpoch, saver = rememberHomeGridSaver(entryEpoch)) { LazyGridState(gridInit.first, gridInit.second) }
    val entryActive = LocalHomeEntryActive.current
    val wasEntryActive = remember(boardId, grid) { mutableStateOf(entryActive) }
    SideEffect { if (entryActive) wasEntryActive.value = true }
    ReportScrolled { grid.firstVisibleItemIndex > 0 || grid.firstVisibleItemScrollOffset > 12 }
    DisposableEffect(boardId, grid, entryEpoch) {
        onDispose {
            if (wasEntryActive.value) {
                bucket.firstIndex = grid.firstVisibleItemIndex
                bucket.firstOffset = grid.firstVisibleItemScrollOffset
                bucket.epoch = entryEpoch
            }
        }
    }
    SnapHomeFreshEpochToTop(freshEpochEntry, entryEpoch, { grid.layoutInfo.totalItemsCount }, { grid.firstVisibleItemIndex to grid.firstVisibleItemScrollOffset }, null, entryActive, contentReady = items.isNotEmpty(), resetKey = boardId) { grid.scrollToItem(0, 0) }
    val library = IdjApp.instance.library
    val adultUnlocked = HomeAdultAccess.state.unlocked
    val homeFolders = IdjApp.instance.settings.homeFolders
    val adultIds = adultHomeFolderIds(homeFolders)
    val adultSourceKeys = adultHomeFolderSourceKeys(homeFolders)
    val folderSourceKeys = homeFolderSourceKeysForId(homeFolders, homeFolder?.id)
    val watching by remember(homeFolder?.id, homeFolder?.adult, adultUnlocked, adultIds, adultSourceKeys, folderSourceKeys) {
        derivedStateOf {
            library.visibleContinueWatching(
                adultIds, adultUnlocked, homeFolder?.id, homeFolder?.adult == true, adultSourceKeys, folderSourceKeys,
            ).take(10)
        }
    }

    suspend fun load(reset: Boolean = false) {
        if (loading) return
        if (!reset && !hasMore) return
        loading = true
        if (reset) refreshing = true
        try {
            val targetPage = if (reset) 1 else page
            val offset = if (reset) 0 else bucket.nextOffset
            val seenIds = if (reset) emptyList() else items.map { it.seriesId }
            val p = withContext(Dispatchers.IO) {
                board.fetch(
                    page = targetPage, offset = offset,
                    sessionId = if (reset) null else bucket.sessionId, seenIds = seenIds,
                )
            }
            if (reset) {
                items.clear()
                bucket.items.clear()
            }
            val seen = items.map { it.seriesId }.toHashSet()
            val fresh = p.items.filter { seen.add(it.seriesId) }
            items.addAll(fresh)
            bucket.items.addAll(fresh)
            bucket.nextOffset = p.nextOffset ?: (offset + fresh.size)
            bucket.sessionId = if (reset) p.sessionId else (p.sessionId ?: bucket.sessionId)
            val newHasMore = p.hasMore && fresh.isNotEmpty()
            hasMore = newHasMore
            bucket.hasMore = newHasMore
            page = targetPage + 1
            bucket.page = page
            bucket.loaded = true
            error = null
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { error = e.message ?: "加载失败" }
        finally {
            loading = false
            refreshing = false
        }
    }
    LaunchedEffect(boardId) { if (!bucket.loaded && items.isEmpty()) load() }
    val nearEnd by remember(grid) {
        derivedStateOf { (grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= grid.layoutInfo.totalItemsCount - 6 }
    }
    LaunchedEffect(nearEnd, items.size) { if (nearEnd && items.isNotEmpty()) load() }

    val subTabsRowState = rememberLazyListState()
    val subTabs: @Composable (Modifier) -> Unit = { m ->
        if (tabs.size > 4) {
            LazyRow(
                state = subTabsRowState,
                modifier = m.fillMaxWidth().categoryRowOwnsHorizontalDrag(subTabsRowState),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(tabs, key = { it.id }) { t ->
                    OptionChip(t.label, t == active, minHeight = 36.dp) { onSelectTab(t) }
                }
            }
        } else {
            ContinuityCapsuleTabs(tabs, active, { it.label }, onSelectTab, m)
        }
    }

    val cols = metrics.posterCols
    val singleTopInset = LocalHomeTopInset.current
    val singleHeaderH = LocalHomeHeaderHeight.current
    val singleHeroVisible = items.size >= HERO_PICKS
    // Hold the hero structure during the first load (see homeGridHeroPending):
    // hero skeleton at top with 0dp padding, tabs/continue-watching deferred.
    val singleHeroPending = homeGridHeroPending(true, items.size, loading, bucket.loaded, error != null)
    val singleHeroReport = LocalHomeHeroVisible.current
    SideEffect { singleHeroReport(singleHeroVisible && singleTopInset == 0.dp) }
    val full: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
    val c = IdjThemeColors
    GlassPullToRefresh(refreshing, {
        if (!refreshing) scope.launch {
            BoardCache.load(board, force = true)
            load(reset = true)
        }
    }, Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            GridCells.Fixed(cols), state = grid, modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = metrics.pagePadding, end = metrics.pagePadding,
                top = if (homeHeroTopZero(singleHeroVisible, singleHeroPending)) 0.dp else singleHeaderH,
                bottom = rootBottomInset() + 16.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            val heroVisible = singleHeroVisible
            val heroPending = singleHeroPending
            if (heroVisible) item("hero", full, "hero") {
                if (metrics.tier == SizeTier.Compact) {
                    Box(Modifier.fullBleedWidth(metrics.pagePadding)) {
                        PosterHero(board.title, items.take(HERO_PICKS), onOpen, horizontalPadding = 0.dp, edgeToEdge = true)
                    }
                } else {
                    PosterHero(board.title, items.take(HERO_PICKS), onOpen, horizontalPadding = 0.dp, edgeToEdge = false)
                }
            } else if (heroPending) item("hero", full, "hero") {
                SkeletonBlock(
                    Modifier.fillMaxWidth().height(
                        if (metrics.tier == SizeTier.Compact) metrics.heightDp.dp * 0.52f else 248.dp,
                    ),
                    22.dp,
                )
            }
            if (tabs.size > 1 && !heroPending) item("tabs", full, "tabs") { subTabs(Modifier.padding(top = 14.dp, bottom = 8.dp)) }
            if (watching.isNotEmpty() && !heroPending) item("watching", full, "watching") {
                Box(Modifier.padding(vertical = 6.dp)) { ContinueRow(watching, onOpen) }
            }
            val dropCount = if (heroVisible) HERO_PICKS else 0
            val gridItems = if (heroVisible) items.drop(HERO_PICKS) else items
            gridItemsIndexed(gridItems, key = { _, s -> s.seriesId }, contentType = { _, _ -> "poster" }) { i, s ->
                val rank = if (board.isRank) i + dropCount + 1 else null
                app.iduanju.ui.category.PosterCell(s, rank, homeShelfMeta(s), onOpen)
            }
            if (items.isEmpty()) {
                when {
                    error != null -> item("state", full, "state") {
                        ErrorState("加载失败", note = error) { scope.launch { load() } }
                    }
                    loading || !bucket.loaded -> {
                        if (!heroPending) items(cols * 3, key = { "skeleton$it" }, contentType = { "skeleton" }) { PosterSkeleton() }
                    }
                    else -> item("state", full, "state") { EmptyState("该分类暂无内容") }
                }
            } else item("footer", full, "footer") {
                Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                    when {
                        loading && !refreshing -> GlassSpinner(size = 24.dp)
                        error != null -> GlassTextButton(error!! + " · 点击重试", color = c.secondary, fontSize = 13.sp) { scope.launch { load() } }
                        !hasMore -> Text("没有更多了", color = c.secondary, fontSize = 13.sp)
                    }
                }
            }
        }
    }
}

private const val HERO_PICKS = 5

/** Hero of the first board: its top picks, a skeleton while they load, or a retry block. */
@Composable
private fun FeedHero(board: BoardSpec?, onOpen: (String) -> Unit) {
    val items = board?.let { BoardCache.items[it.id] }
    val picks = remember(items) { items?.take(HERO_PICKS).orEmpty() }
    val failed = board?.let { BoardCache.failed[it.id] }
    when {
        picks.isNotEmpty() -> PosterHero(board!!.title, picks, onOpen)
        items == null && failed != null -> ErrorState("加载失败", note = failed) { BoardCache.load(board, force = true) }
        items == null -> SkeletonBlock(Modifier.fillMaxWidth().height(if (LocalLayoutMetrics.current.tier == SizeTier.Compact) LocalLayoutMetrics.current.heightDp.dp * 0.52f else 248.dp), 22.dp)
    }
}

private val HeroShape = RoundedCornerShape(22.dp)
private val HeroGold = Color(0xFFF2B55C)
private val NoFontPadding = PlatformTextStyle(includeFontPadding = false)
private val HeroKicker = TextStyle(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.6.sp, platformStyle = NoFontPadding)
private val HeroTitle = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold, platformStyle = NoFontPadding)
private val HeroMeta = TextStyle(fontSize = 12.sp, lineHeight = 18.sp, platformStyle = NoFontPadding)
private val HeroButton = TextStyle(fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold, platformStyle = NoFontPadding)
private val HeroScrim = Brush.verticalGradient(
    0f to Color.Transparent,
    0.38f to Color.Black.copy(alpha = 0.12f),
    0.68f to Color.Black.copy(alpha = 0.52f),
    1f to Color.Black.copy(alpha = 0.82f),
)
// Melt pages (boss T453/1.0.98): the title zone keeps the strong scrim, but
// the very foot tapers back down. The old monotonic 0.82 bottom sat under
// the bg melt, so the composite dipped near-black then had to climb all
// the way to the light page ground inside the melt box -- that climb is
// the grey band seen in captures. Tapering the foot shortens the grey
// range; the melt stops below then finish (alpha ~1) BEFORE the card's
// geometric bottom edge, so no contour survives at the edge itself.
private val HeroMeltScrim = Brush.verticalGradient(
    0f to Color.Transparent,
    0.38f to Color.Black.copy(alpha = 0.10f),
    0.68f to Color.Black.copy(alpha = 0.48f),
    0.85f to Color.Black.copy(alpha = 0.58f),
    0.93f to Color.Black.copy(alpha = 0.55f),
    1f to Color.Black.copy(alpha = 0.45f),
)
private val HeroSideScrim = Brush.linearGradient(listOf(Color.Black.copy(0.48f), Color.Black.copy(0.76f)))
private const val HERO_CTA = "查看详情"
private val CtaPad = 14.dp
private val CtaIcon = 14.dp
private val CtaGap = 6.dp

private fun heroKicker(board: String, i: Int) = if (board.isEmpty()) "TOP ${i + 1}" else "$board · TOP ${i + 1}"
private fun heroMeta(s: HGSeries) = listOf(
    listOfNotNull(s.tags.take(2).joinToString(" · ").ifEmpty { null }, if (s.episodeCount > 0) "${s.episodeCount} 集" else null).joinToString(" · "),
    if (s.playCount > 0) DS.count(s.playCount) + "热度" else ""
).filter { it.isNotEmpty() }

/** Sizes shared by every hero page, measured once per (picks, width, font scale). */
@Immutable
private class HeroMetrics(val contentWidth: Dp, val cardHeight: Dp, val ctaWidth: Dp, val pillHeight: Dp, val touchHeight: Dp, val footerHeight: Dp, val stackedFooter: Boolean)

/** Spec 10/11: intrinsic-height poster/info grid. Android font metrics must never
 * consume the footer's measurement budget (a constrained Column shrank the CTA).
 * Measure all real pager titles first so every page shares one sufficient height. */
/** Bleeds a grid child to the full window width: measures it as if the
 * grid's horizontal content padding did not exist and places it shifted
 * back by one padding, so the hero fills edge to edge with no white side
 * bands while the poster cells below keep their grid padding. */
internal fun Modifier.fullBleedWidth(padding: Dp): Modifier = this.layout { measurable, constraints ->
    // Measured on the 1.0.99 grid hero (Robolectric 411dp and the boss device):
    // a full-span LazyGrid item arrives with maxWidth already one padding
    // short of its slot, so measuring only +2*padding left the hero exactly
    // one padding short on the right (16dp white strip, boss A2228697).
    // Measure +3*padding to restore the full window width, but report only
    // the slot width (constraints.maxWidth) and place shifted by -padding:
    // reporting the measured width as the layout width left 8dp of white on
    // the right and pushed the hero's left text off-screen, while reporting
    // the slot width (CI 51752127798 diagnostic D) filled edge to edge with
    // the title/CTA intact.
    val padPx = padding.roundToPx()
    val wide = constraints.copy(minWidth = 0, maxWidth = constraints.maxWidth + padPx * 3)
    val placeable = measurable.measure(wide)
    layout(constraints.maxWidth, placeable.height) {
        placeable.placeRelative(-padPx, 0)
    }
}

@Composable
internal fun PosterHero(board: String, picks: List<HGSeries>, onOpen: (String) -> Unit, horizontalPadding: Dp = 0.dp, edgeToEdge: Boolean = true) {
    val pager = rememberPagerState { picks.size }
    // Follows settledPage: currentPage flips halfway through the animation, which would restart the wait
    // and cancel the scroll, leaving the hero stuck between two pages.
    LaunchedEffect(pager, picks.size) {
        if (picks.size > 1) snapshotFlow { pager.settledPage }.collectLatest { page ->
            delay(6000)
            if (!pager.isScrollInProgress) heroScrollTo(pager, (page + 1) % picks.size)
        }
    }
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    // Material Text merges the ambient style (including letter spacing). Measure
    // that same resolved style, not a partial style that underestimates the label.
    val ambient = LocalTextStyle.current
    val buttonStyle = remember(ambient) { ambient.merge(HeroButton) }
    val metrics = LocalLayoutMetrics.current
    val scope = rememberCoroutineScope()
    // Tablet: the hero card takes ~62 % and a 「热播速览」 stack fills the rest, so a wide window never shows one
    // small poster in front of an empty dark gradient.
    val withSide = metrics.tier != SizeTier.Compact && picks.size > 1
    BoxWithConstraints(Modifier.padding(horizontal = horizontalPadding).fillMaxWidth()) {
        val sideGap = 16.dp
        val heroWidth = if (withSide) (maxWidth - sideGap) * 0.64f else maxWidth
        // On-image presentation (design A): the text block spans the full
        // hero width; banner height is at least 16:9 (capped on tablets) and
        // grows to fit the tallest pick's kicker/title/meta/footer block, so
        // every page shares one height (HomeHeroLayoutTest pin).
        val m = remember(picks, board, heroWidth, density, measurer, buttonStyle, metrics.heightDp, metrics.tier, edgeToEdge) {
            val infoWidth = (heroWidth - 40.dp).coerceAtLeast(160.dp)
            val infoPx = with(density) { infoWidth.roundToPx() }
            fun textHeight(text: String, style: TextStyle, lines: Int) = with(density) {
                measurer.measure(text, style, maxLines = lines, overflow = TextOverflow.Ellipsis,
                    constraints = Constraints(maxWidth = infoPx)).size.height.toDp()
            }
            val ctaWidth = with(density) {
                val labelWidth = measurer.measure(HERO_CTA, buttonStyle, maxLines = 1, softWrap = false).size.width
                (labelWidth + 2 * CtaPad.roundToPx() + CtaIcon.roundToPx() + CtaGap.roundToPx()).toDp()
            }
            val pillHeight = with(density) { 16.sp.toDp() + 12.dp }.coerceAtLeast(32.dp)
            val touchHeight = maxOf(48.dp, pillHeight)
            val dotsWidth = if (picks.size > 1) (14 + (picks.size - 1) * 9).dp else 0.dp
            val stackedFooter = picks.size > 1 && infoWidth < ctaWidth + dotsWidth + 8.dp
            val footerHeight = touchHeight + if (stackedFooter) 12.dp else 0.dp
            val infoHeight = picks.mapIndexed { i, s ->
                val meta = heroMeta(s)
                textHeight(heroKicker(board, i), HeroKicker, 1) + 6.dp + textHeight(s.title, HeroTitle, 2) +
                    (if (meta.isEmpty()) 0.dp else 7.dp + meta.map { textHeight(it, HeroMeta, 1) }.fold(0.dp) { a, b -> a + b }) +
                    10.dp + footerHeight
            }.maxOrNull() ?: 149.dp
            val cardH = if (edgeToEdge && metrics.tier == SizeTier.Compact) {
                // Immersive phone hero (design A / boss T452): big poster pinned
                // to the top, filling the upper half of the screen; extra foot
                // room lets the poster melt into the page below (T453).
                maxOf(metrics.heightDp.dp * 0.52f, infoHeight + 104.dp)
            } else {
                maxOf(minOf(heroWidth * 9f / 16f, 260.dp), infoHeight + 36.dp)
            }
            HeroMetrics(infoWidth, cardH, ctaWidth, pillHeight, touchHeight, footerHeight, stackedFooter)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(sideGap)) {
            val heroShape = if (edgeToEdge && !withSide) RoundedCornerShape(bottomStart = 0.dp, bottomEnd = 0.dp) else HeroShape
            Box(Modifier.width(heroWidth).height(m.cardHeight)
                .then(if (edgeToEdge && !withSide) Modifier else Modifier.shadow(15.dp, HeroShape, ambientColor = Color.Black.copy(0.22f), spotColor = Color.Black.copy(0.22f)))
                .clip(heroShape).background(IdjThemeColors.bg)) {
                HorizontalPager(pager, Modifier.fillMaxSize().testTag("home.hero.pager"), beyondViewportPageCount = 1) { i -> picks.getOrNull(i)?.let { HeroPage(i, it, board, picks.size, pager, m, buttonStyle, onOpen, meltToBg = edgeToEdge && metrics.tier == SizeTier.Compact) } }
            }
            if (withSide) HeroSideStack(board, picks, pager, Modifier.weight(1f).height(m.cardHeight), onOpen) { i ->
                scope.launch { heroScrollTo(pager, i) }
            }
        }
    }
}

private suspend fun heroScrollTo(pager: PagerState, page: Int) = pager.animateScrollToPage(page, animationSpec = DS.panel())

@Composable
private fun HeroPage(i: Int, s: HGSeries, board: String, count: Int, pager: PagerState, m: HeroMetrics, buttonStyle: TextStyle, onOpen: (String) -> Unit, meltToBg: Boolean = false) {
    // Design A on-image hero: the poster itself fills the banner edge to edge
    // and the kicker/title/meta/CTA sit on its bottom gradient -- no inset
    // thumbnail card beside the text. BoardSpec, picks, rotation and the
    // pager equations are unchanged; measured height still comes from the
    // tallest pick so pages never jump (HomeHeroLayoutTest pins).
    Box(Modifier.fillMaxSize().testTag("home.hero.page.$i")/* opaque pages during swipe (boss 1.0.98 verdict): old alpha formula faded both pages mid-transition, exposing a straight black strip */
        .pressClick(0.98f, label = "${heroKicker(board, i)}，${s.title}") {
            app.iduanju.data.Catalog.rememberPreview(s.seriesId, s.title, s.cover)
            onOpen(s.seriesId)
        }) {
        AsyncImage(s.cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = if (meltToBg) Alignment.TopCenter else Alignment.Center)
        Box(Modifier.fillMaxSize().background(if (meltToBg) HeroMeltScrim else HeroScrim))
        if (meltToBg) {
            // Boss T453: the poster's lower edge must melt DOWN into the page
            // ground (and the category chips below it) with no hard line.
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(176.dp)
                    .background(Brush.verticalGradient(0f to Color.Transparent, 0.56f to IdjThemeColors.bg.copy(alpha = 0.02f), 0.72f to IdjThemeColors.bg.copy(alpha = 0.07f), 0.84f to IdjThemeColors.bg.copy(alpha = 0.18f), 0.93f to IdjThemeColors.bg.copy(alpha = 0.46f), 0.98f to IdjThemeColors.bg.copy(alpha = 0.78f), 1f to IdjThemeColors.bg)),
            )
            // Darken the very top so status-bar icons stay readable over busy art.
            Box(
                Modifier.align(Alignment.TopCenter).fillMaxWidth().height(104.dp)
                    .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.38f), Color.Transparent))),
            )
        }
        Column(
            Modifier.align(Alignment.BottomStart).fillMaxWidth()
                .padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = if (meltToBg) 64.dp else 14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                app.iduanju.ui.components.DoodleSparkle(IdjAccentDark, size = 9.dp)
                Text(heroKicker(board, i), Modifier.testTag("home.hero.kicker.$i"), color = IdjAccentDark, style = HeroKicker, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(s.title, Modifier.padding(top = 6.dp).testTag("home.hero.title.$i"), color = Color.White, style = HeroTitle, maxLines = 2, overflow = TextOverflow.Ellipsis)
            heroMeta(s).forEachIndexed { j, line ->
                Text(line, Modifier.padding(top = if (j == 0) 7.dp else 0.dp).testTag("home.hero.meta.$i.$j"),
                    color = Color.White.copy(0.74f), style = HeroMeta, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(10.dp))
            val prog = IdjApp.instance.library.visibleHomeProgress(s.seriesId)
            val cta: @Composable () -> Unit = { HeroCta(i, m, buttonStyle, prog?.fraction ?: 0f) { onOpen(s.seriesId) } }
            if (m.stackedFooter) Column(Modifier.fillMaxWidth().height(m.footerHeight)) {
                cta()
                Box(Modifier.fillMaxWidth().height(12.dp), contentAlignment = Alignment.CenterEnd) { HeroDots(i, count, pager) }
            } else Row(Modifier.fillMaxWidth().height(m.footerHeight), verticalAlignment = Alignment.CenterVertically) {
                cta(); Spacer(Modifier.weight(1f)); HeroDots(i, count, pager)
            }
        }
    }
}

/** Explicit 48 dp hit slot; Ambient Glass Stage crisp white pill with embedded #286DEF progress rail on tablets. */
@Composable
private fun HeroCta(i: Int, m: HeroMetrics, style: TextStyle, resumeFraction: Float = 0f, onClick: () -> Unit) {
    val tablet = LocalLayoutMetrics.current.tier != SizeTier.Compact
    Box(Modifier.height(m.touchHeight).width(m.ctaWidth).testTag("home.hero.cta.$i")
        .pressClick(0.98f, label = HERO_CTA, onClick = onClick), contentAlignment = Alignment.Center) {
        if (tablet) {
            Box(Modifier.fillMaxWidth().height(m.pillHeight.coerceAtLeast(38.dp)).testTag("home.hero.pill.$i")
                .clip(CircleShape).background(Color(0xFFF8FAFD))) {
                Row(Modifier.fillMaxSize().padding(horizontal = CtaPad),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(CtaGap)) {
                    Icon(Icons.Filled.PlayArrow, null, Modifier.size(CtaIcon), tint = Color(0xFF111317))
                    Text(HERO_CTA, Modifier.weight(1f).testTag("home.hero.ctaText.$i"), color = Color(0xFF111317), style = style, maxLines = 1, softWrap = false)
                }
                if (resumeFraction > 0.01f) {
                    Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.5.dp).background(IdjAccentDark.copy(alpha = 0.24f))) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(resumeFraction.coerceIn(0.06f, 1f)).background(IdjAccentDark))
                    }
                }
            }
        } else {
            // Glass CTA over the blurred hero on phones, following 我的 → 液态玻璃 / 毛玻璃.
            Row(Modifier.fillMaxWidth().height(m.pillHeight).testTag("home.hero.pill.$i")
                .glassSurface(CircleShape, dark = true, shadowRadius = 6.dp, fallbackAlpha = 0.70f, activeOverlay = Color.White.copy(alpha = 0.10f))
                .padding(horizontal = CtaPad),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(CtaGap)) {
                Icon(Icons.Filled.PlayArrow, null, Modifier.size(CtaIcon), tint = Color.White)
                Text(HERO_CTA, Modifier.weight(1f).testTag("home.hero.ctaText.$i"), color = Color.White, style = style, maxLines = 1, softWrap = false)
            }
        }
    }
}

@Composable
private fun HeroDots(i: Int, count: Int, pager: PagerState) {
    if (count <= 1) return
    val current = pager.currentPage
    Row(Modifier.testTag("home.hero.dots.$i").semantics { contentDescription = "第 ${current + 1} 部，共 $count 部" }, horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(count) { n ->
            val w by animateDpAsState(if (n == current) 16.dp else 5.dp, DS.select(), label = "dot")
            Box(Modifier.size(w, 5.dp).clip(CircleShape).background(if (n == current) IdjAccentDark else Color.White.copy(0.38f)))
        }
    }
}

/**
 * Tablet-only 「热播速览」 companion to the hero: the other picks of the same board as compact rows on the same
 * blurred-cover material, so the hero row is balanced edge to edge. Tapping a row focuses it in the hero; the
 * round arrow opens its detail page.
 */
@Composable
private fun HeroSideStack(board: String, picks: List<HGSeries>, pager: PagerState, modifier: Modifier, onOpen: (String) -> Unit, onFocus: (Int) -> Unit) {
    val others by remember(picks, pager) { derivedStateOf { picks.indices.filter { it != pager.currentPage }.take(3) } }
    Box(modifier
        .shadow(15.dp, HeroShape, ambientColor = Color.Black.copy(0.22f), spotColor = Color.Black.copy(0.22f))
        .clip(HeroShape).background(Color(0xFF1E1A22))) {
        Crossfade(picks.getOrNull(others.firstOrNull() ?: 0)?.cover, animationSpec = Motion.fade(Motion.LONG), label = "heroSideBg") { url ->
            BlurredCover(url, Modifier.fillMaxSize().scale(1.6f), 0.7f)
        }
        Box(Modifier.fillMaxSize().background(HeroSideScrim))
        Column(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("热播速览", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(6.dp))
                if (board.isNotEmpty()) Text(board, color = Color.White.copy(0.55f), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(6.dp))
            Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.SpaceEvenly) {
                others.forEach { i ->
                    val s = picks[i]
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .testTag("home.hero.side.$i").pressClick(0.98f, label = s.title) { onFocus(i) }.padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(36.dp, 48.dp).clip(RoundedCornerShape(7.dp)).background(Color.White.copy(0.1f))) {
                            AsyncImage(s.cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        }
                        Spacer(Modifier.width(10.dp))
                        Text("${i + 1}", color = HeroGold, fontSize = 16.sp, fontWeight = FontWeight.Black,
                            fontStyle = androidx.compose.ui.text.font.FontStyle.Italic, modifier = Modifier.width(18.dp))
                        Column(Modifier.weight(1f)) {
                            Text(s.title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val meta = homeShelfMeta(s)
                            if (meta.isNotEmpty()) Text(meta, color = Color.White.copy(0.62f), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Box(Modifier.size(44.dp).pressClick(label = "打开 ${s.title}") { onOpen(s.seriesId) }, contentAlignment = Alignment.Center) {
                            Box(Modifier.size(30.dp).clip(CircleShape).background(Color.White.copy(0.14f)), contentAlignment = Alignment.Center) {
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(18.dp), tint = Color.White)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun HomeBadge(text: String, modifier: Modifier = Modifier) {
    Box(modifier.heightIn(min = 17.dp).clip(RoundedCornerShape(5.dp)).background(Color.Black.copy(0.62f)).padding(horizontal = 5.dp), contentAlignment = Alignment.Center) {
        Text(text, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** ui-redesign 10/11 `.hs`: one board as section header + horizontal row of 112 dp cells; loads when it is about to show. */
@Composable
private fun BoardShelf(b: BoardSpec, first: Boolean, onOpen: (String) -> Unit) {
    val go = app.iduanju.ui.LocalNavigate.current
    val metrics = LocalLayoutMetrics.current
    LaunchedEffect(b.id, HomeCacheRevision.value) { BoardCache.load(b) }
    val items = BoardCache.items[b.id]
    val failed = items == null && BoardCache.failed.containsKey(b.id)
    val useTabletMatrix = first && metrics.tier != SizeTier.Compact
    val cols = metrics.posterCols
    // 第一个榜单一律跳过 hero 里已展示的剧；平板端首榜按列数整行截断为无框海报矩阵，消除第二行大面积空位。
    val list = remember(items, first, useTabletMatrix, cols, metrics.shelfItemCount) {
        val rem = items?.drop(if (first) HERO_PICKS else 0)
        if (rem == null) null
        else if (useTabletMatrix) {
            val fullRows = (rem.size / cols) * cols
            val count = if (fullRows > 0) minOf(fullRows, cols * 2) else cols
            rem.take(count)
        } else {
            rem.take(metrics.shelfItemCount)
        }
    }
    val cell = metrics.shelfCardWidth
    val rankOffset = if (first) HERO_PICKS else 0
    val gap = if (metrics.tier == SizeTier.Compact) 10.dp else 14.dp
    Column(Modifier.padding(top = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader2(b.title, if (failed) "加载失败，下拉重试" else null, inset = metrics.pagePadding) { MoreLink { go(b.route) } }
        if (!failed) {
            if (useTabletMatrix) {
                val cols = metrics.posterCols
                val rows = (list ?: emptyList()).chunked(cols)
                Column(Modifier.padding(horizontal = metrics.pagePadding), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    if (list == null) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            repeat(cols) { PosterSkeleton(Modifier.weight(1f)) }
                        }
                    } else {
                        rows.forEachIndexed { rowI, rowItems ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                rowItems.forEachIndexed { colI, s ->
                                    app.iduanju.ui.category.PosterCell(s, if (b.isRank) rankOffset + rowI * cols + colI + 1 else null, homeShelfMeta(s), onOpen, Modifier.weight(1f))
                                }
                                repeat(cols - rowItems.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
            } else {
                LazyRow(contentPadding = PaddingValues(horizontal = metrics.pagePadding), horizontalArrangement = Arrangement.spacedBy(gap), userScrollEnabled = list != null) {
                    if (list == null) items(if (metrics.tier == SizeTier.Compact) 4 else 9, key = { "skeleton$it" }, contentType = { "skeleton" }) { PosterSkeleton(Modifier.width(cell)) }
                    else itemsIndexed(list, key = { _, s -> s.seriesId }, contentType = { _, _ -> "poster" }) { idx, s ->
                        app.iduanju.ui.category.PosterCell(s, if (b.isRank) rankOffset + idx + 1 else null, homeShelfMeta(s), onOpen, Modifier.width(cell))
                    }
                }
            }
        }
    }
}

/** "悬疑 · 96 集". */
private fun homeShelfMeta(s: HGSeries): String {
    val parts = listOfNotNull(s.tags.firstOrNull(), if (s.episodeCount > 0) "${s.episodeCount} 集" else null)
    return if (parts.isEmpty()) (if (s.playCount > 0) DS.count(s.playCount) + "热度" else HomeFmt.meta(s)) else parts.joinToString(" · ")
}

private object HomeSharedCardGate {
    var activeKey by mutableStateOf<String?>(null)
}

/** iOS HomePosterCard: 3:4 poster r10 + 0.6 border, 13 semibold 2 lines, 11 meta. */
@Composable
fun HomePosterCard(s: HGSeries, onOpen: (String) -> Unit) {
    val c = IdjThemeColors
    val slotHash = androidx.compose.runtime.currentCompositeKeyHash
    val cardKey = remember(slotHash, s.seriesId) { "$slotHash:${s.seriesId}" }
    val shareActive by remember(cardKey) { derivedStateOf { HomeSharedCardGate.activeKey == cardKey } }
    Column(Modifier.pressClick(0.97f) {
        HomeSharedCardGate.activeKey = cardKey
        app.iduanju.data.Catalog.rememberPreview(s.seriesId, s.title, s.cover)
        onOpen(s.seriesId)
    }) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(3f / 4f)
                .then(if (shareActive) Modifier.continuitySharedElement("poster-${s.seriesId}") else Modifier)
                .clip(RoundedCornerShape(10.dp))
                .background(c.glass)
                .border(0.6.dp, c.text.copy(0.12f), RoundedCornerShape(10.dp)),
        ) {
            AsyncImage(s.cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            HomeFmt.progress(s)?.let { HomeBadge(it, Modifier.align(Alignment.BottomEnd).padding(5.dp)) }
        }
        Text(
            s.title,
            color = c.text,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            lineHeight = 17.sp,
            modifier = Modifier.padding(top = 7.dp).then(if (shareActive) Modifier.continuitySharedElement("title-${s.seriesId}") else Modifier),
        )
        val meta = HomeFmt.meta(s)
        if (meta.isNotEmpty()) Text(meta, color = c.secondary, fontSize = 11.sp, maxLines = 1, modifier = Modifier.padding(top = 2.dp))
    }
}

@Composable
fun PosterCard(s: HGSeries, onOpen: (String) -> Unit) = HomePosterCard(s, onOpen)

/** ui-redesign 10 `.cw`: 296 dp cards on phones; equal-width 4-col (Expanded) / 2-col (Medium) cinema grid on tablets. */
@Composable
internal fun ContinueRow(list: List<WatchProgress>, onOpen: (String) -> Unit, onPlay: ((WatchProgress) -> Unit)? = null) {
    val go = app.iduanju.ui.LocalNavigate.current
    val metrics = LocalLayoutMetrics.current
    val play: (WatchProgress) -> Unit = onPlay ?: { p -> go(Routes.resume(p)) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader2("继续观看", inset = metrics.pagePadding) { MoreLink { go("library/history") } }
        if (metrics.continueGridCols > 0) {
            val cols = metrics.continueGridCols
            val visible = list.take(cols)
            Row(
                Modifier.fillMaxWidth().padding(horizontal = metrics.pagePadding),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                visible.forEach { p ->
                    TabletContinueCard(p, onOpen, play, Modifier.weight(1f))
                }
                repeat(cols - visible.size) { Spacer(Modifier.weight(1f)) }
            }
        } else {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(list.take(10), key = { it.seriesId }, contentType = { "watching" }) { p ->
                    ContinueCard(p, onOpen, play, Modifier.animateItem().width(metrics.continueCardWidth))
                }
            }
        }
    }
}

@Composable
private fun TabletContinueCard(p: WatchProgress, onOpen: (String) -> Unit, onPlay: (WatchProgress) -> Unit, modifier: Modifier) {
    val c = IdjThemeColors
    var menu by remember { mutableStateOf(false) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(14.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF232836), Color(0xFF141720))))
                .pressLongClick(0.98f, label = p.title, longLabel = "删除观看记录", onLongClick = { menu = true }) { onOpen(p.seriesId) },
        ) {
            val coverTick by VideoDownloads.localCoverVersion.collectAsState()
            val coverContext = LocalContext.current
            val localCover = remember(p.seriesId, coverTick) {
                VideoDownloads.localCoverForSeries(coverContext, p.seriesId)
            }
            val cover = localCover
                ?: p.cover.ifBlank { app.iduanju.data.Catalog.peekCover(p.seriesId) }
            LaunchedEffect(p.seriesId, cover, localCover) {
                if (localCover == null) VideoDownloads.scheduleSeriesCoverPersist(p.seriesId, cover)
            }
            if (cover.isNotBlank()) {
                AsyncImage(posterImageModel(cover), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
            } else {
                Icon(Icons.Filled.PlayArrow, null, Modifier.align(Alignment.Center).size(30.dp), tint = Color.White.copy(0.22f))
            }
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(0.04f),
                        0.54f to Color.Black.copy(0.20f),
                        1f to Color.Black.copy(0.68f),
                    ),
                ),
            )
            Box(
                Modifier.align(Alignment.BottomEnd).padding(end = 10.dp, bottom = 11.dp).size(36.dp)
                    .glassSurface(CircleShape, dark = true, shadowRadius = 6.dp, fallbackAlpha = 0.65f, activeOverlay = Color.White.copy(0.10f))
                    .pressClick(label = "继续播放 ${p.title}") { onPlay(p) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.PlayArrow, null, Modifier.size(18.dp).offset(x = 1.dp), tint = Color.White)
            }
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color.White.copy(0.22f))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(p.fraction.coerceIn(0.04f, 1f)).background(c.accent))
            }
            GlassMenu(menu, { menu = false }) {
                GlassMenuItem("删除观看记录", icon = Icons.Outlined.Delete, destructive = true) { menu = false; IdjApp.instance.library.removeProgress(p) }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(p.title, color = c.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(remember(p.resumeLabel) { DS.spaced(p.resumeLabel) }, color = c.secondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun ContinueCard(p: WatchProgress, onOpen: (String) -> Unit, onPlay: (WatchProgress) -> Unit, modifier: Modifier) {
    val c = IdjThemeColors
    var menu by remember { mutableStateOf(false) }
    Box(modifier) {
        Row(Modifier.fillMaxWidth().pressLongClick(0.98f, label = p.title, longLabel = "删除观看记录", onLongClick = { menu = true }) { onOpen(p.seriesId) }
            .dsCard(18.dp).padding(start = 10.dp, end = 9.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(52.dp, 69.dp).clip(RoundedCornerShape(8.dp)).background(c.glass)) {
                val coverTick by VideoDownloads.localCoverVersion.collectAsState()
                val coverContext = LocalContext.current
                val localCover = remember(p.seriesId, coverTick) {
                    VideoDownloads.localCoverForSeries(coverContext, p.seriesId)
                }
                val cover = localCover
                    ?: p.cover.ifBlank { app.iduanju.data.Catalog.peekCover(p.seriesId) }
                LaunchedEffect(p.seriesId, cover, localCover) {
                    if (localCover == null) VideoDownloads.scheduleSeriesCoverPersist(p.seriesId, cover)
                }
                if (cover.isNotBlank()) {
                    AsyncImage(posterImageModel(cover), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                }
            }
            Column(Modifier.weight(1f)) {
                Text(p.title, color = c.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(remember(p.resumeLabel) { DS.spaced(p.resumeLabel) }, color = c.secondary, fontSize = 12.sp, maxLines = 1, modifier = Modifier.padding(top = 2.dp))
                DSProgressBar(p.fraction, Modifier.padding(top = 9.dp))
            }
            Box(Modifier.size(44.dp).pressClick(label = "继续播放 ${p.title}") { onPlay(p) }, contentAlignment = Alignment.Center) {
                Box(Modifier.size(38.dp).clip(CircleShape).background(c.text), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.PlayArrow, null, Modifier.size(18.dp).offset(x = 1.dp), tint = c.bg)
                }
            }
        }
        GlassMenu(menu, { menu = false }) {
            GlassMenuItem("删除观看记录", icon = Icons.Outlined.Delete, destructive = true) { menu = false; IdjApp.instance.library.removeProgress(p) }
        }
    }
}
