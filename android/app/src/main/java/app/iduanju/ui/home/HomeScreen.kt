package app.iduanju.ui.home

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.iduanju.ui.components.*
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
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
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
import androidx.compose.material.icons.outlined.SystemUpdate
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
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onSizeChanged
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
import app.iduanju.ui.theme.IdjThemeColors
import coil.compose.AsyncImage
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Mirrors iOS HomeSource / HomeTab (HomeView.swift). */
enum class HomeSource(val label: String) { hongguo("红果"), huangguo("黄果"), ai("AI剧"), channels("频道"), manga("漫画"), novel("小说") }

sealed class HomeTab(val subLabel: String) {
    data class Hongguo(val g: HGRankGenre) : HomeTab(
        when (g) { HGRankGenre.all -> "全部榜单"; HGRankGenre.ai -> "红果 AI剧"; else -> g.label }
    )
    data object ActorRank : HomeTab("剧星榜")
}

fun HomeSource.subs(): List<HomeTab> = when (this) {
    HomeSource.hongguo -> listOf(HomeTab.Hongguo(HGRankGenre.all), HomeTab.Hongguo(HGRankGenre.human), HomeTab.Hongguo(HGRankGenre.comic), HomeTab.ActorRank)
    HomeSource.ai -> listOf(HomeTab.Hongguo(HGRankGenre.ai))
    else -> emptyList()
}

sealed interface BoardSpec {
    val id: String
    val title: String
    val isRank: Boolean
    val route: String
    fun fetch(page: Int = 1, offset: Int = 0, sessionId: String? = null, seenIds: List<String> = emptyList()): app.iduanju.core.hongguo.HGPage

    data class Hongguo(val genre: HGRankGenre, val sub: HGRankSub) : BoardSpec {
        override val id get() = "hg-${genre.name}-${sub.name}"
        override val title get() = (if (genre == HGRankGenre.all) "" else genre.label) + sub.label + "榜"
        override val isRank get() = true
        override val route get() = "board/${genre.name}/${sub.name}"
        override fun fetch(page: Int, offset: Int, sessionId: String?, seenIds: List<String>) =
            IdjApp.instance.hongguo.rank(sub, genre, offset, seenIds)
    }

    data class Plugin(val pluginId: String, val catId: String, override val title: String, override val isRank: Boolean = false) : BoardSpec {
        override val id get() = "pl-$pluginId-$catId"
        override val route get() = "plugin-board/${android.net.Uri.encode(pluginId)}/${android.net.Uri.encode(catId)}/${android.net.Uri.encode(title)}/$isRank"
        override fun fetch(page: Int, offset: Int, sessionId: String?, seenIds: List<String>) =
            IdjApp.instance.plugins.video(pluginId).listBoard(catId, page = page, offset = if (seenIds.isEmpty()) null else offset, sessionId = sessionId, seenIds = seenIds)
    }
}

/** First-page cache per board (iOS BoardCache). */
object BoardCache {
    val items = mutableStateMapOf<String, List<HGSeries>>()
    val failed = mutableStateMapOf<String, String>()
    private val loading = HashSet<String>()
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Main.immediate)

    fun seed(boardId: String, list: List<HGSeries>) {
        if (list.isNotEmpty() && !items.containsKey(boardId)) {
            items[boardId] = list.distinctBy { it.seriesId }
            failed.remove(boardId)
        }
    }

    fun invalidate(pluginId: String) {
        val prefix = "pl-$pluginId-"
        items.keys.filter { it.startsWith(prefix) }.forEach { items.remove(it) }
        failed.keys.filter { it.startsWith(prefix) }.forEach { failed.remove(it) }
    }

    /** 清空缓存并把「加载中」标记一起复位；重建后由调用方推进 [HomeCacheRevision] 触发首页重载。 */
    fun clearAll() {
        synchronized(loading) { loading.clear() }
        items.clear()
        failed.clear()
    }

    /** The running request (null when there is nothing to load), for callers that show its progress. */
    fun load(b: BoardSpec, force: Boolean = false): kotlinx.coroutines.Job? {
        synchronized(loading) { if (b.id in loading || (!force && items.containsKey(b.id))) return null; loading.add(b.id) }
        // Repository lifetime, not the current composition: even an early navigation away keeps the result.
        return scope.launch {
            try {
                android.util.Log.i("IDJ", "board fetch ${b.id}")
                val r = withContext(Dispatchers.IO) { b.fetch(page = 1).items }
                items[b.id] = r.distinctBy { it.seriesId }; failed.remove(b.id)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) { failed[b.id] = e.message ?: "加载失败"; android.util.Log.w("IDJ", "board ${b.id} failed: $e") }
            finally { synchronized(loading) { loading.remove(b.id) } }
        }
    }
}

object HomeFmt {
    fun count(n: Long): String = when {
        n >= 100_000_000 -> String.format("%.1f亿", n / 100_000_000.0)
        n >= 10_000 -> String.format("%.1f万", n / 10_000.0)
        else -> n.toString()
    }
    fun metaLine(s: HGSeries): String = when {
        s.episodeCount > 0 && s.playCount > 0 -> "${s.episodeCount}集 · ${count(s.playCount)}热度"
        s.episodeCount > 0 -> "${s.episodeCount}集"
        s.playCount > 0 -> count(s.playCount) + "热度"
        else -> s.subtitle ?: ""
    }
    fun meta(s: HGSeries): String {
        val genres = s.tags.take(2).joinToString(" · ")
        val parts = listOfNotNull(genres.ifEmpty { null }, if (s.episodeCount > 0) "${s.episodeCount}集" else null)
        return if (parts.isEmpty()) metaLine(s) else parts.joinToString(" · ")
    }
    /** Only 「更新至N集 / 全N集」. */
    fun progress(s: HGSeries): String? {
        s.subtitle?.let { if (it.contains("更新至") || it.startsWith("全")) return it }
        return if (s.episodeCount > 0) "全${s.episodeCount}集" else null
    }
}

fun formatCount(n: Long) = HomeFmt.count(n)

/** Cross-screen handoff when user picks "仅搜此文件夹" from a Home folder long-press menu. */
object SearchFolderJump {
    var folderId: String? = null
    var sourceKey: String? = null
}

/**
 * 首页搜索入口的默认提示：只显示点开后将默认搜索的范围名，不带组内片源数量。
 * 与首页点击搜索时写入 [SearchFolderJump] 的口径一致：当前页是插件/采集站单源时优先显示该源名，
 * 其次才回落到当前页所属文件夹名；都没有则用通用 [fallback]。
 */
internal fun homeSearchEntryPlaceholder(
    currentSourceKey: String?,
    currentSourceLabel: String?,
    folderName: String?,
    fallback: String = "搜索你想看的作品",
): String {
    val label = currentSourceLabel?.trim()?.takeIf { it.isNotEmpty() }
    val folder = folderName?.trim()?.takeIf { it.isNotEmpty() }
    val isSearchableSource = !currentSourceKey.isNullOrEmpty() &&
        (currentSourceKey.startsWith("plugin:") || currentSourceKey.startsWith("cms:"))
    return when {
        isSearchableSource && label != null -> "在「$label」中搜索"
        folder != null -> "在「$folder」中搜索"
        else -> fallback
    }
}

internal fun folderIconVector(icon: String, locked: Boolean): ImageVector = when {
    locked -> Icons.Outlined.Lock
    icon == "bolt" -> Icons.Outlined.Bolt
    icon == "film" -> Icons.Outlined.Movie
    icon == "server" -> Icons.Outlined.Dns
    else -> Icons.Outlined.Folder
}

/** A feed tells the home header whether it is scrolled; the header then pins (iOS `onScrolled`). */
internal val LocalFeedScrolled = staticCompositionLocalOf<(Boolean) -> Unit> { {} }

/** Top inset a feed must leave for the overlay home header (0 on immersive poster feeds). */
internal val LocalHomeTopInset = staticCompositionLocalOf { 0.dp }

/** Full measured height of the overlay home header (status bar + header), for spacers when no hero shows. */
internal val LocalHomeHeaderHeight = staticCompositionLocalOf { 0.dp }

/** An immersive feed reports whether its big poster hero is currently at the top. */
internal val LocalHomeHeroVisible = staticCompositionLocalOf<(Boolean) -> Unit> { {} }

/** Scroll epoch of the current pager entry; see HomeEntryEpochTracker. */
internal val LocalHomeEntryEpoch = staticCompositionLocalOf { 0 }

/**
 * True only while this pager page is the settled current page. Pages merely
 * composed during a swipe (or pre-composed beside the current one) are not
 * active: they must not mark their scroll bucket visited on dispose, and a
 * fresh entry in one must not spend its one-shot top snap before it settles.
 */
internal val LocalHomeEntryActive = staticCompositionLocalOf { true }

/** List-page scroll buckets scoped to one HomeScreen instance (see
 *  HomeFeedListBuckets): a process-wide cache leaked positions across
 *  HomeScreen instances — a fresh epoch counter restarting at 0 matched a
 *  stale bucket epoch and landed deep. */
internal class HomeFeedListBuckets {
    class Bucket(var firstIndex: Int = 0, var firstOffset: Int = 0, var epoch: Int = -1)
    private val buckets = java.util.concurrent.ConcurrentHashMap<String, Bucket>()
    fun bucket(key: String): Bucket = buckets.computeIfAbsent(key) { Bucket() }
}

internal val LocalHomeFeedListBuckets = staticCompositionLocalOf<HomeFeedListBuckets?> { null }

/** True while the header sits over a poster: channel tabs switch to light foreground. */
internal val LocalHomeHeaderLight = staticCompositionLocalOf { false }

@Composable
internal fun ReportScrolled(scrolled: () -> Boolean) {
    val report = LocalFeedScrolled.current
    val latest by rememberUpdatedState(scrolled)
    // Report once on entry so a landing page's header state follows its
    // restored position immediately, without waiting for a scroll change
    // to wake the snapshotFlow below.
    SideEffect { report(latest()) }
    LaunchedEffect(report) { snapshotFlow { latest() }.collect { report(it) } }
}

@Composable
internal fun ReportScrolled(list: LazyListState) =
    ReportScrolled { homeListScrolledPastTop(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset) }

/** Space the floating tab bar (beside the tablet rail: only the system bar) covers at the bottom of a root page. */
@Composable
internal fun rootBottomInset(): Dp =
    WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + if (LocalLayoutMetrics.current.useRail) 8.dp else 72.dp

@Composable
fun HomeScreen(onOpenDetail: (String, app.iduanju.data.HomeFolderPlaybackOrigin?) -> Unit, onSearch: () -> Unit = {}, onPlay: (String, app.iduanju.data.HomeFolderPlaybackOrigin?) -> Unit = { _, _ -> }, onOpenManga: (String) -> Unit = {}, onImmersiveChanged: (Boolean) -> Unit = {}) {
    val c = IdjThemeColors
    val settings = IdjApp.instance.settings
    val allManageable by remember { derivedStateOf { allManageableHomePages() } }
    val topEntries by remember { derivedStateOf { homeTopBarEntries(allManageable) } }
    val pages by remember { derivedStateOf { homePages() } }
    // Cold-start restore (boss 15:19): reopening the app returns to the group/source
    // last settled on instead of always restarting at page 0. The first pages
    // snapshot reads already-loaded stores synchronously; the restore effect
    // below covers pages that only appear later. A saved key whose page is now
    // hidden/locked/deleted is absent from pages and falls back to page 0.
    // Entry pager (boss 2026-12-29 torn transition): one pager page per top
    // entry. A swipe therefore slides exactly one entry and lands directly on
    // that group's remembered plugin — the page peeking in during the drag
    // already IS the target group's remembered page, so there is no adjacent
    // representative page, no post-settle instant jump and no split frame.
    // The flat [pages] list stays for the selector / channel sheet lookups.
    val pagerEntries by remember {
        derivedStateOf { homePagerEntries(topEntries, settings.unlockedFolderIds, pages.firstOrNull()) }
    }
    // Session plugin choice per folder entry token. Seeded once from the
    // persisted folder memory (lastActiveKey, with the cold-restore key as
    // fallback) so a recreated Home — back from detail/player/downloads —
    // reopens on the plugin last picked in that group, not the stale global
    // key; afterwards selector / member-strip picks update it here (and the
    // persisted keys, as before).
    val entrySelections = remember {
        mutableStateMapOf<String, String>().apply {
            putAll(homeEntrySeedSelections(topEntries, settings.lastHomePageKey))
        }
    }
    fun selectedPageFor(entry: HomeTopEntry): HomePageRef =
        homeEntrySelectedPage(entry, entrySelections[entry.token])
            ?: (entry as? HomeTopEntry.Folder)?.members?.firstOrNull()
            ?: pages.first()
    // Entry epochs (boss 2026-12-30): a group shown again after being hidden
    // gets a fresh epoch so its first entry lands at the very top instead of
    // a transient mid-page position; continuously visible groups keep theirs.
    val entryEpochTracker = remember { HomeEntryEpochTracker(pagerEntries.map { it.token }) }
    val listBuckets = remember { HomeFeedListBuckets() }
    // Assigned synchronously in composition, not in a LaunchedEffect: the
    // effect ran after the first frame, so a just-shown group's page first
    // composed under epoch 0 and restored its pre-hide saved scroll; the
    // fresh epoch arriving a frame later could not undo that restore on
    // list pages. Computing here (remember keyed by the token list) gives
    // every page its epoch on its very first composition.
    val entryTokensNow = pagerEntries.map { it.token }
    val entryEpochs: Map<String, Int> = remember(entryTokensNow) {
        entryEpochTracker.onTokensChanged(entryTokensNow)
        entryEpochTracker.snapshot()
    }
    val startEntry = remember {
        val lastKey = settings.lastHomePageKey
            ?.let(app.iduanju.data.SettingsStore::normalizeHomeKey).orEmpty()
        homeEntryIndexForPageKey(pagerEntries, lastKey) ?: 0
    }
    val pager = rememberPagerState(initialPage = startEntry) { pagerEntries.size }
    var editingFolder by remember { mutableStateOf<app.iduanju.data.HomeFolder?>(null) }
    var showCreateFolder by remember { mutableStateOf(false) }
    var createFolderSeedKey by remember { mutableStateOf<String?>(null) }
    var renamingPage by remember { mutableStateOf<HomePageRef?>(null) }
    var homeToast by remember { mutableStateOf<String?>(null) }
    var showSourceSelector by remember { mutableStateOf(false) }
    LaunchedEffect(homeToast) {
        if (homeToast != null) { delay(2200); homeToast = null }
    }
    var pendingExplicitJumpEntry by remember { mutableIntStateOf(-1) }
    val scope = rememberCoroutineScope()
    var tabScrollJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    // Top-bar plugin name follows the settled entry only (boss 1.0.98
    // verdict): it holds the previous name during a swipe and switches once
    // at settle. Same-entry plugin picks switch it immediately (no pager move).
    var labelEntryIndex by remember { mutableIntStateOf(pager.currentPage) }
    // Jump straight to the entry owning [key], rendering [key] inside it:
    // same-entry picks only swap the inner plugin; cross-entry jumps move
    // the pager in one step (animate when adjacent, instant when far — a
    // far animate would sweep every entry in between).
    fun jumpToPageKey(key: String) {
        val entryIdx = homeEntryIndexForPageKey(pagerEntries, key) ?: return
        val entry = pagerEntries[entryIdx]
        if (entry is HomeTopEntry.Folder && entrySelections[entry.token] != key) entrySelections[entry.token] = key
        val owner = homeFolderEntryForPageKey(topEntries, key)?.folder
            ?: settings.homeFolders.firstOrNull { key in it.sourceKeys }
        if (owner != null) settings.setFolderLastActive(owner.id, key)
        // Same-entry picks never move the pager, so the settle effect never
        // saves the global key; without this a recreated Home seeds from the
        // stale pre-pick key and jumps back to the group's first plugin.
        settings.saveLastHomePageKey(key)
        if (entryIdx == pager.currentPage) {
            labelEntryIndex = entryIdx
            return
        }
        pendingExplicitJumpEntry = entryIdx
        tabScrollJob?.cancel()
        tabScrollJob = scope.launch {
            if (kotlin.math.abs(entryIdx - pager.currentPage) <= 1) {
                pager.animateScrollToPage(entryIdx)
            } else {
                pager.scrollToPage(entryIdx)
            }
        }
    }
    LaunchedEffect(pagerEntries.size) {
        if (pagerEntries.isNotEmpty() && pager.currentPage >= pagerEntries.size) {
            pendingExplicitJumpEntry = pagerEntries.lastIndex
            pager.scrollToPage(pagerEntries.lastIndex)
        }
    }
    LaunchedEffect(HomeJump.label, pagerEntries.size) {
        val label = HomeJump.label ?: return@LaunchedEffect
        val picked = pages.firstOrNull { it.label == label }
        if (picked != null) {
            val owner = homeFolderEntryForPageKey(topEntries, picked.key)?.folder
                ?: settings.homeFolders.firstOrNull { picked.key in it.sourceKeys }
            if (owner != null) settings.setFolderLastActive(owner.id, picked.key)
            jumpToPageKey(picked.key)
            HomeJump.label = null
        }
    }
    var coldRestoreDone by remember { mutableStateOf(startEntry > 0) }
    LaunchedEffect(pagerEntries.size) {
        if (coldRestoreDone || pagerEntries.isEmpty()) return@LaunchedEffect
        if (HomeJump.label != null || pendingExplicitJumpEntry != -1) { coldRestoreDone = true; return@LaunchedEffect }
        val lastKey = settings.lastHomePageKey
            ?.let(app.iduanju.data.SettingsStore::normalizeHomeKey).orEmpty()
        val target = homeEntryIndexForPageKey(pagerEntries, lastKey) ?: 0
        // Restore the exact plugin last picked/settled on inside its folder
        // (folder memory first, global key as fallback — same seeding as above).
        (pagerEntries.getOrNull(target) as? HomeTopEntry.Folder)?.let { f ->
            val seeded = homeEntrySeedSelections(pagerEntries, lastKey)[f.token]
            if (seeded != null && entrySelections[f.token] != seeded) entrySelections[f.token] = seeded
        }
        if (pager.currentPage == target) {
            // Already on the restore target (initialPage path, or the saved page is
            // the first visible one). Keep waiting only while entries may still grow
            // and reveal the saved entry; a no-op scroll would be wrong here.
            if (target > 0) coldRestoreDone = true
            return@LaunchedEffect
        }
        coldRestoreDone = true
        pendingExplicitJumpEntry = target
        pager.scrollToPage(target)
    }
    val scrolled = remember { mutableStateMapOf<String, Boolean>() }
    val current by remember {
        derivedStateOf {
            val e = pagerEntries.getOrNull(pager.currentPage.coerceIn(0, (pagerEntries.size - 1).coerceAtLeast(0)))
            e?.let { selectedPageFor(it) } ?: pages.first()
        }
    }
    // Folder memory (lastActiveKey) updates when the pager settles on an entry
    // (and immediately on explicit picks, which pre-set it). Dragging across an
    // entry without settling never writes memory.
    val latestPagerEntries by rememberUpdatedState(pagerEntries)
    val latestTopEntries by rememberUpdatedState(topEntries)
    var lastSettledPageIndex by remember { mutableIntStateOf(pager.currentPage) }
    // Settle = one entry step. No redirect anymore: the landed entry already
    // renders its remembered plugin (selectedPageFor), so the settle only
    // records folder memory / cold-restore key and flips the top-bar label.
    LaunchedEffect(pager) {
        snapshotFlow { pager.currentPage to pager.isScrollInProgress }.collect { (pageIndex, scrolling) ->
            if (scrolling || pageIndex == lastSettledPageIndex) return@collect
            labelEntryIndex = pageIndex
            if (pendingExplicitJumpEntry == pageIndex) pendingExplicitJumpEntry = -1
            lastSettledPageIndex = pageIndex
            val entry = latestPagerEntries.getOrNull(pageIndex) ?: return@collect
            val settledPage = selectedPageFor(entry)
            val owner = (entry as? HomeTopEntry.Folder)?.folder
                ?: homeFolderEntryForPageKey(latestTopEntries, settledPage.key)?.folder
                ?: settings.homeFolders.firstOrNull { settledPage.key in it.sourceKeys }
            if (owner != null) settings.setFolderLastActive(owner.id, settledPage.key)
            coldRestoreDone = true
            settings.saveLastHomePageKey(settledPage.key)
        }
    }
    val activeFolderEntry by remember {
        derivedStateOf {
            topEntries.filterIsInstance<HomeTopEntry.Folder>().firstOrNull { e ->
                (!e.folder.locked || e.folder.id in settings.unlockedFolderIds) && e.members.any { it.key == current.key }
            }
        }
    }
    val labelPage by remember {
        derivedStateOf {
            val e = pagerEntries.getOrNull(labelEntryIndex.coerceIn(0, (pagerEntries.size - 1).coerceAtLeast(0)))
            e?.let { selectedPageFor(it) } ?: current
        }
    }
    val labelFolderEntry by remember {
        derivedStateOf {
            topEntries.filterIsInstance<HomeTopEntry.Folder>().firstOrNull { e ->
                (!e.folder.locked || e.folder.id in settings.unlockedFolderIds) && e.members.any { it.key == labelPage.key }
            }
        }
    }
    val density = LocalDensity.current
    // 漫画 / 小说 own their lists, so their scroll is followed from outside; the other feeds report it (ReportScrolled).
    val feedScrollConnection = remember(density) {
        val offsets = HashMap<String, Float>()
        val threshold = with(density) { 8.dp.toPx() }
        object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): Offset {
                val page = current
                if (page.target != HomeSource.manga && page.target != HomeSource.novel) return Offset.Zero
                val v = ((offsets[page.key] ?: 0f) - consumed.y).coerceAtLeast(0f)
                offsets[page.key] = v
                if ((scrolled[page.key] == true) != (v > threshold)) scrolled[page.key] = v > threshold
                return Offset.Zero
            }
        }
    }
    var novelFullScreen by remember { mutableStateOf(false) }
    val immersive by remember { derivedStateOf { current.target == HomeSource.novel && novelFullScreen } }
    LaunchedEffect(immersive) { onImmersiveChanged(immersive) }
    DisposableEffect(Unit) { onDispose { onImmersiveChanged(false) } }
    val pinned by remember { derivedStateOf { scrolled[current.key] == true } }
    val ctx = LocalContext.current
    val updateHub = remember {
        app.iduanju.update.UpdateHubController(
            IdjApp.instance.plugins,
            IdjApp.instance.updater,
            ctx.getSharedPreferences("idj", android.content.Context.MODE_PRIVATE),
        )
    }
    var showUpdateSheet by remember { mutableStateOf(false) }
    val onUpdateHubClick: () -> Unit = {
        // Every tap re-detects (App + every subscription re-fetched); a cached
        // "already latest" inside the TTL must never short-circuit the tap.
        // Taps while detecting are ignored. The persisted snapshot still
        // drives the passive badge/banner between taps.
        when (app.iduanju.update.UpdateHubLogic.homeClickAction(updateHub.detecting, updateHub.snapshot)) {
            app.iduanju.update.HomeUpdateClickAction.START_DETECTION -> updateHub.detectAsync { after ->
                when {
                    after == null -> homeToast = "检测更新失败，请检查网络后重试"
                    after.hasUpdates || after.failures.isNotEmpty() -> showUpdateSheet = true
                    else -> homeToast = "App 与插件订阅已是最新 · 上次检测 ${app.iduanju.update.UpdateHubController.formatCheckedAt(after.checkedAtMs)}"
                }
            }
            app.iduanju.update.HomeUpdateClickAction.NOOP -> {}
        }
    }
    val navGo = app.iduanju.ui.LocalNavigate.current
    var showOnboarding by remember {
        val sp = ctx.getSharedPreferences("idj", android.content.Context.MODE_PRIVATE)
        val done = sp.getBoolean("stv.onboarding.done", false)
        val empty = IdjApp.instance.plugins.plugins.isEmpty() && IdjApp.instance.cms.sites.isEmpty()
        if (!done && !empty) sp.edit().putBoolean("stv.onboarding.done", true).apply()
        mutableStateOf(!done && empty)
    }
    fun dismissOnboarding() {
        ctx.getSharedPreferences("idj", android.content.Context.MODE_PRIVATE)
            .edit().putBoolean("stv.onboarding.done", true).apply()
        showOnboarding = false
    }

    val haze = remember { dev.chrisbanes.haze.HazeState() }
    Box(Modifier.fillMaxSize().background(c.bg)) {
        Box(Modifier.fillMaxSize()) { AmbientGlow(visible = !pinned) }
        val metrics = LocalLayoutMetrics.current
        var headerHeightPx by remember { mutableIntStateOf(0) }
        val headerHeightDp = with(LocalDensity.current) { headerHeightPx.toDp() }
        val heroVisibleByPage = remember { mutableStateMapOf<String, Boolean>() }
        val headerOnPoster by remember { derivedStateOf { !pinned && heroVisibleByPage[current.key] == true } }
        // Pager layer behind the overlay header: immersive feeds start at the very top,
        // so their big poster sits under the (transparent) search/channel header.
            HorizontalPager(
                pager,
                Modifier.fillMaxSize()
                    .then(if (GlassRenderSafety.canUseHazeBlur) Modifier.hazeSource(haze) else Modifier)
                    .nestedScroll(feedScrollConnection),
                userScrollEnabled = !immersive,
                beyondViewportPageCount = 0,
                key = { pagerEntries.getOrNull(it)?.token ?: it },
            ) { index ->
                val entry = pagerEntries.getOrElse(index) { pagerEntries.first() }
                val page = selectedPageFor(entry)
                val primaryKey = pages.firstOrNull { it.kind != HomePageKind.FEATURE }?.key
                val isPrimary = page.key == primaryKey
                val pageFolder = settings.homeFolders.firstOrNull { page.key in it.sourceKeys }
                val origin = pageFolder?.let { app.iduanju.data.HomeFolderPlaybackOrigin(it.id, it.adult) }
                val openFromPage: (String) -> Unit = { sid -> onOpenDetail(sid, origin) }
                val playFromPage: (String) -> Unit = { sid -> onPlay(sid, origin) }
                val report = remember(page.key) { { on: Boolean -> if ((scrolled[page.key] == true) != on) scrolled[page.key] = on } }
                val heroReport = remember(page.key) { { on: Boolean -> if ((heroVisibleByPage[page.key] == true) != on) heroVisibleByPage[page.key] = on } }
                val immersivePage = when (page.target) {
                    is CMSSite -> true
                    is PluginStore.Installed -> true
                    HomeSource.hongguo -> true
                    else -> false
                }
                val effectiveTopInset = if (immersive || immersivePage) 0.dp else headerHeightDp
                CompositionLocalProvider(
                    LocalHomeEntryEpoch provides (entryEpochs[entry.token] ?: 0),
                    LocalHomeEntryActive provides (!pager.isScrollInProgress && pager.currentPage == index),
                    LocalHomeFeedListBuckets provides listBuckets,
                    LocalFeedScrolled provides report,
                    LocalHomeTopInset provides effectiveTopInset,
                    LocalHomeHeaderHeight provides headerHeightDp,
                    LocalHomeHeroVisible provides heroReport,
                ) {
                    Box(Modifier.fillMaxSize().then(if (effectiveTopInset == 0.dp) Modifier else Modifier.padding(top = effectiveTopInset))) {
                    when (val target = page.target) {
                        "empty-plugins" -> HomePluginsEmptyPage()
                        is CMSSite -> SiteFeedPage(target, openFromPage, isPrimary = isPrimary, homeFolder = pageFolder)
                        is PluginStore.Installed -> PluginEditorialPage(target, isPrimary = isPrimary, onOpen = openFromPage, homeFolder = pageFolder)
                        HomeSource.huangguo -> app.iduanju.huangguo.HuangguoFeedPage(openFromPage)
                        HomeSource.manga -> app.iduanju.manga.MangaHomePage(onOpenManga)
                        HomeSource.novel -> app.iduanju.novel.NovelScreen(onBack = {}, embedded = true, onFullScreenChange = { novelFullScreen = it })
                        HomeSource.channels -> app.iduanju.tg.ChannelFeedPage(playFromPage)
                        HomeSource.ai -> AiPage(openFromPage)
                        else -> FeedPage(target as HomeSource, openFromPage, pageFolder)
                    }
                    }
                }
            }
        if (!immersive) {
            if (headerOnPoster) {
                Box(
                    Modifier.align(Alignment.TopCenter).fillMaxWidth().height(headerHeightDp + 88.dp)
                        .background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.50f), 0.45f to Color.Black.copy(alpha = 0.26f), 0.75f to Color.Black.copy(alpha = 0.10f), 1f to Color.Transparent)),
                )
            }
            if (pinned) {
                // Boss 1.0.98 verdict: the pinned band still showed a seam
                // line tight under the search pill. Tail stays long (168dp)
                // so the bottom edge sits far below the pill with alpha ~0,
                // but the falloff is front-loaded: the 199 round-1 curve
                // held alpha 0.70/0.42 deep into the tail, washing the
                // poster title unreadable in mid-scroll captures. Now alpha
                // drops fast just under the opaque header (reads as its
                // soft shadow) and the long faint tail keeps any contour
                // away from the pill; the bottom hairline stays off.
                val meltTotal = headerHeightDp + 168.dp
                val meltSolid = if (meltTotal > 0.dp) (headerHeightDp / meltTotal).coerceIn(0.34f, 0.58f) else 0.42f
                val meltTail = 1f - meltSolid
                Box(
                    Modifier.align(Alignment.TopCenter).fillMaxWidth().height(meltTotal)
                        .background(Brush.verticalGradient(
                            0f to c.bg,
                            meltSolid to c.bg.copy(alpha = 0.92f),
                            (meltSolid + meltTail * 0.25f) to c.bg.copy(alpha = 0.58f),
                            (meltSolid + meltTail * 0.50f) to c.bg.copy(alpha = 0.28f),
                            (meltSolid + meltTail * 0.75f) to c.bg.copy(alpha = 0.08f),
                            1f to c.bg.copy(alpha = 0f),
                        )),
                )
            }
            Box(Modifier.align(Alignment.TopCenter).fillMaxWidth()) {
                CompositionLocalProvider(LocalHomeHeaderLight provides headerOnPoster) {
                    Column(
                        Modifier.fillMaxWidth()
                            .dsPinned(pinned, haze, bottomHairline = false).onSizeChanged { headerHeightPx = it.height }.statusBarsPadding()
                            .padding(top = 6.dp),
                    ) {
                val hasCustomChannels = allManageable.size > 7 || allManageable.size > pages.size || settings.homeFolders.isNotEmpty()
                var pendingAuthAction by remember { mutableStateOf<(() -> Unit)?>(null) }
                val credentialLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.StartActivityForResult(),
                ) { result ->
                    val action = pendingAuthAction
                    pendingAuthAction = null
                    if (result.resultCode == Activity.RESULT_OK) {
                        action?.invoke()
                    } else {
                        homeToast = "身份验证未通过，文件夹保持锁定"
                    }
                }
                val lifecycleOwner = LocalLifecycleOwner.current
                DisposableEffect(lifecycleOwner) {
                    val obs = LifecycleEventObserver { _, event ->
                        if (event == Lifecycle.Event.ON_STOP) {
                            settings.relockFolders()
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(obs)
                    onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
                }
                fun requireDeviceAuth(title: String, desc: String, onVerified: () -> Unit) {
                    val km = ctx.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
                    @Suppress("DEPRECATION")
                    val intent = if (km?.isDeviceSecure == true) {
                        km.createConfirmDeviceCredentialIntent(title, desc)
                    } else {
                        null
                    }
                    if (intent != null) {
                        pendingAuthAction = onVerified
                        credentialLauncher.launch(intent)
                    } else {
                        homeToast = "设备未设置锁屏密码，已直接通过验证"
                        onVerified()
                    }
                }
                fun enterFolder(f: app.iduanju.data.HomeFolder, members: List<HomePageRef>) {
                    if (members.any { it.key == current.key }) {
                        editingFolder = f
                    } else {
                        val targetKey = f.lastActiveKey
                        val targetPage = members.firstOrNull { it.key == targetKey } ?: members.firstOrNull()
                        if (targetPage != null) {
                            settings.setFolderLastActive(f.id, targetPage.key)
                            jumpToPageKey(targetPage.key)
                        }
                    }
                }
                val selectFolderAction: (app.iduanju.data.HomeFolder, List<HomePageRef>) -> Unit = { f, members ->
                    if (f.locked && f.id !in settings.unlockedFolderIds) {
                        requireDeviceAuth(
                            title = "解锁私密文件夹",
                            desc = "请验证指纹、面容或锁屏密码以打开「${f.name}」",
                        ) {
                            settings.markFolderUnlocked(f.id, true)
                            homeToast = "已解锁「${f.name}」文件夹"
                            enterFolder(f, members)
                        }
                    } else {
                        enterFolder(f, members)
                    }
                }
                val toggleFolderLockAction: (app.iduanju.data.HomeFolder) -> Unit = { f ->
                    if (f.locked && f.id !in settings.unlockedFolderIds) {
                        requireDeviceAuth(
                            title = "关闭隐私锁",
                            desc = "请验证身份以关闭「${f.name}」的隐私锁",
                        ) {
                            settings.updateFolder(f.copy(locked = false))
                            homeToast = "已关闭「${f.name}」隐私锁"
                        }
                    } else {
                        val nextLocked = !f.locked
                        settings.updateFolder(f.copy(locked = nextLocked))
                        homeToast = if (nextLocked) "已为「${f.name}」开启隐私锁" else "已关闭「${f.name}」隐私锁"
                    }
                }
                if (metrics.useRail) {
                    Row(
                        Modifier.fillMaxWidth().padding(end = metrics.pagePadding),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.weight(1f)) {
                            ChannelBar(
                                entries = topEntries,
                                activeKey = labelPage.key,
                                onSelectSource = { p ->
                                    val owner = homeFolderEntryForPageKey(topEntries, p.key)?.folder
                                        ?: settings.homeFolders.firstOrNull { p.key in it.sourceKeys }
                                    if (owner != null) settings.setFolderLastActive(owner.id, p.key)
                                    jumpToPageKey(p.key)
                                },
                                onSelectFolder = selectFolderAction,
                                onEditFolder = { editingFolder = it },
                                onNewFolderWithSource = { seedKey -> createFolderSeedKey = seedKey; showCreateFolder = true },
                                onRenameSource = { renamingPage = it },
                                onSearchFolder = { fid -> SearchFolderJump.folderId = fid; SearchFolderJump.sourceKey = null; onSearch() },
                                onToggleFolderLock = toggleFolderLockAction,
                                onToast = { homeToast = it },
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        HomeUpdateHubButton(updateHub, onUpdateHubClick, onMedia = headerOnPoster)
                        Spacer(Modifier.width(10.dp))
                        Box(
                            Modifier
                                .size(44.dp)
                                .testTag("home.filter")
                                .pressClick(label = "筛选与全部频道") { HomeChannelSheetOpen.value = true },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                Modifier.fillMaxSize().ymControlSurface(CircleShape, onMedia = headerOnPoster, floating = true),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Filled.FilterList, null, tint = if (headerOnPoster) Color.White.copy(alpha = 0.95f) else if (hasCustomChannels) c.accent else c.secondary, modifier = Modifier.size(19.dp))
                            }
                        }
                    }
                    activeFolderEntry?.let { fe ->
                        FolderMemberStrip(
                            folder = fe.folder,
                            members = fe.members,
                            activeKey = labelPage.key,
                            horizontalPadding = metrics.pagePadding,
                            onSelectMember = { m ->
                                settings.setFolderLastActive(fe.folder.id, m.key)
                                jumpToPageKey(m.key)
                            },
                            onManageFolder = { editingFolder = fe.folder },
                            onRenameSource = { renamingPage = it },
                            onToast = { homeToast = it },
                        )
                    }
                } else {
                    val selectorLabel = labelPage.label
                    Row(
                        Modifier.padding(horizontal = metrics.pagePadding).fillMaxWidth().height(44.dp)
                            .ymControlSurface(CircleShape, onMedia = headerOnPoster, floating = true)
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            Modifier
                                .widthIn(max = 92.dp)
                                .testTag("home.sourceSelector")
                                .pressClick(0.98f, label = "选择分组与片源") { showSourceSelector = true }
                                .padding(horizontal = 6.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Filled.KeyboardArrowDown, null, tint = if (headerOnPoster) Color.White else c.secondary, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(3.dp))
                            Text(selectorLabel, color = if (headerOnPoster) Color.White else c.text, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false, overflow = TextOverflow.Clip)
                        }
                        Box(Modifier.width(1.dp).height(20.dp).background(if (headerOnPoster) Color.White.copy(alpha = 0.28f) else c.hairline))
                        Row(
                            Modifier
                                .weight(1f)
                                .continuitySharedBounds(
                                    key = "search-bar-capsule",
                                    durationMs = Motion.MENU_DRAWER,
                                )
                                .testTag("home.search")
                                .pressClick(0.98f, label = "搜索") {
                                    SearchFolderJump.folderId = activeFolderEntry?.folder?.id
                                    SearchFolderJump.sourceKey = current.key.takeIf { it.startsWith("plugin:") || it.startsWith("cms:") }
                                    onSearch()
                                }
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Filled.Search, null, tint = if (headerOnPoster) Color.White.copy(alpha = 0.88f) else c.secondary, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(
                                homeSearchEntryPlaceholder(labelPage.key, labelPage.label, labelFolderEntry?.folder?.name),
                                color = if (headerOnPoster) Color.White.copy(alpha = 0.88f) else c.secondary,
                                fontSize = 11.sp,
                                letterSpacing = (-0.2).sp,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Clip,
                            )
                        }
                        HomeUpdateHubButton(updateHub, onUpdateHubClick, onMedia = headerOnPoster, bare = true)
                        Box(
                            Modifier
                                .size(36.dp)
                                .testTag("home.filter")
                                .pressClick(label = "筛选与全部频道") { HomeChannelSheetOpen.value = true },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Filled.FilterList, null, tint = if (headerOnPoster) Color.White.copy(alpha = 0.95f) else if (hasCustomChannels) c.accent else c.secondary, modifier = Modifier.size(18.dp))
                        }
                    }
                    if (showSourceSelector) {
                        HomeSourceSelectorSheet(
                            entries = topEntries,
                            activeKey = labelPage.key,
                            activeFolderId = activeFolderEntry?.folder?.id,
                            onDismiss = { showSourceSelector = false },
                            onSelectSource = { pg ->
                                val owner = homeFolderEntryForPageKey(topEntries, pg.key)?.folder
                                    ?: settings.homeFolders.firstOrNull { pg.key in it.sourceKeys }
                                if (owner != null) settings.setFolderLastActive(owner.id, pg.key)
                                jumpToPageKey(pg.key)
                            },
                            onSelectFolder = selectFolderAction,
                            onEditFolder = { editingFolder = it },
                            onNewFolderWithSource = { seedKey -> createFolderSeedKey = seedKey; showCreateFolder = true },
                            onRenameSource = { renamingPage = it },
                            onSearchFolder = { fid -> SearchFolderJump.folderId = fid; SearchFolderJump.sourceKey = null; onSearch() },
                            onToggleFolderLock = toggleFolderLockAction,
                            onToast = { homeToast = it },
                        )
                    }
                }
                editingFolder?.let { f ->
                    HomeFolderEditorDialog(
                        initialFolder = f,
                        allSources = allManageable,
                        onDismiss = { editingFolder = null },
                        onSave = { updated, movePlan ->
                            val saved = settings.updateFolder(updated, movePlan)
                            if (saved) {
                                editingFolder = null
                                homeToast = "已保存「${updated.name}」文件夹"
                            }
                            saved
                        },
                        onDissolve = {
                            settings.dissolveFolder(f.id)
                            editingFolder = null
                            homeToast = "已解散「${f.name}」文件夹"
                        },
                    )
                }
                if (showCreateFolder) {
                    HomeFolderEditorDialog(
                        initialFolder = null,
                        seedSourceKey = createFolderSeedKey,
                        allSources = allManageable,
                        onDismiss = { showCreateFolder = false; createFolderSeedKey = null },
                        onSave = { created, movePlan ->
                            val nf = settings.tryCreateFolderWithMovePlan(
                                name = created.name,
                                icon = created.icon,
                                sourceKeys = created.sourceKeys,
                                locked = created.locked,
                                insertNearKey = createFolderSeedKey,
                                adult = created.adult,
                                confirmedSourceKeys = created.confirmedSourceKeys,
                                movePlan = movePlan,
                            )
                            if (nf == null) false else {
                                showCreateFolder = false
                                createFolderSeedKey = null
                                homeToast = "已新建「${nf.name}」文件夹"
                                true
                            }
                        },
                    )
                }
                renamingPage?.let { rp ->
                    var draft by remember(rp.key) { mutableStateOf(settings.homeAliases[rp.key] ?: rp.rawLabel) }
                    GlassDialog({ renamingPage = null }, title = "修改顶栏短别名") {
                        Text("修改顶栏短别名", color = c.text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        Text("原名：${rp.rawLabel}（留空可恢复原名）", color = c.secondary, fontSize = 12.5.sp)
                        Spacer(Modifier.height(10.dp))
                        GlassTextField(draft, { draft = it }, placeholder = "输入顶栏短别名…")
                        Spacer(Modifier.height(14.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            GlassButton("恢复原名", Modifier.weight(1f), ButtonTone.Glass) {
                                settings.setSourceAlias(rp.key, null)
                                renamingPage = null
                            }
                            GlassButton("保存", Modifier.weight(1f), ButtonTone.Tinted) {
                                settings.setSourceAlias(rp.key, draft)
                                renamingPage = null
                            }
                        }
                    }
                }
                if (updateHub.detecting) {
                    Text(
                        updateHub.progressText ?: "正在检测更新…",
                        color = c.secondary,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = metrics.pagePadding, vertical = 2.dp),
                    )
                }
                if (homeToast != null) {
                    Box(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp), contentAlignment = Alignment.Center) {
                        Text(
                            homeToast!!,
                            color = c.accent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clip(CircleShape).background(c.accentSoft).padding(horizontal = 14.dp, vertical = 5.dp),
                        )
                    }
                }
                if (HomeChannelSheetOpen.value) ChannelSheet(
                    allItems = allManageable,
                    visibleItems = pages,
                    currentKey = current.key,
                    onDismiss = { HomeChannelSheetOpen.value = false },
                    onPickKey = { key, sub ->
                        val settings = IdjApp.instance.settings
                        if (settings.isHiddenOnHome(key)) settings.setHomeHidden(key, false)
                        HomeChannelSheetOpen.value = false
                        val picked = pages.firstOrNull { it.key == key }
                        if (picked != null) {
                            val owner = settings.homeFolders.firstOrNull { key in it.sourceKeys }
                            if (owner != null) settings.setFolderLastActive(owner.id, key)
                            if (sub != null) HomeSubSel.map[picked.label] = sub
                            jumpToPageKey(key)
                        }
                    },
                )
                if (showUpdateSheet) {
                    HomeUpdateSheet(
                        hub = updateHub,
                        onDismiss = { showUpdateSheet = false },
                        onToast = { homeToast = it },
                    )
                }
                if (showOnboarding) MobileOnboardingSheet(
                    onDismiss = { dismissOnboarding() },
                    onGoPlugins = { dismissOnboarding(); navGo("plugins") },
                    onGoBackup = { dismissOnboarding(); navGo("webdav") },
                )
                    }
                }
            }
        }
    }
}

/** Empty onboarding page shown on 发现 when no video/shortdrama plugins or CMS sites are installed yet. */
@Composable
private fun HomePluginsEmptyPage() {
    val c = IdjThemeColors
    val go = app.iduanju.ui.LocalNavigate.current
    Box(Modifier.fillMaxSize().padding(horizontal = 24.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            EmptyState(
                "暂未安装片源插件",
                note = "App 保持纯净，不内置第三方片源与插件。请前往「我的 → 插件」导入 .idjplugin 插件包或添加订阅，也可向右滑动使用频道、漫画与小说。",
                icon = Icons.Filled.FilterList,
            )
            GlassButton("前往安装插件") { go("plugins") }
            Row(
                Modifier
                    .clip(CircleShape)
                    .background(c.accentSoft)
                    .pressClick(label = "从备份还原") { go("webdav") }
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(Icons.Rounded.Download, null, tint = c.accent, modifier = Modifier.size(16.dp))
                Text("从 PC / 手机备份还原 (.idjbackup)", color = c.accent, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** First-launch welcome sheet shown once on a fresh install with no plugins/sites yet. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun MobileOnboardingSheet(
    onDismiss: () -> Unit,
    onGoPlugins: () -> Unit,
    onGoBackup: () -> Unit,
) {
    val c = IdjThemeColors
    val items = remember {
        listOf(
            Triple(Icons.Rounded.Add, "零内置纯净空壳", "不内置任何第三方源，支持导入 .idjplugin 沙箱插件、订阅链接与苹果 CMS 采集站。"),
            Triple(Icons.Rounded.Refresh, "与 PC / iOS 100% 备份互通", "支持导出或导入 .idjbackup 备份与 WebDAV 双向同步，一键复刻片源、进度与音乐库。"),
            Triple(Icons.Rounded.DragHandle, "频道拖动排序与收起", "点击首页右上角「频道」，长按行或直接按住右侧 ≡ 拖动排序、收起不常用频道。"),
            Triple(Icons.Rounded.Tune, "全局播放偏好与影音体验", "可在设置中固定默认倍速与弹幕外观，同时畅享漫画、小说与译梦聚合音乐。"),
        )
    }
    GlassBottomSheet(onDismiss, title = "欢迎使用 i短剧", doneText = "跳过", scroll = true) {
        Column(
            Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "几步接入你的插件订阅，或直接导入 PC / 手机端备份文件即可开始追剧听歌。",
                color = c.secondary,
                fontSize = 13.5.sp,
                lineHeight = 20.sp,
            )
            items.forEach { (icon, title, detail) ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(c.surface)
                        .border(0.75.dp, c.hairline, RoundedCornerShape(14.dp))
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Box(
                        Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(c.accentSoft),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(icon, null, tint = c.accent, modifier = Modifier.size(18.dp))
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(title, color = c.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text(detail, color = c.secondary, fontSize = 12.5.sp, lineHeight = 18.sp)
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            GlassButton("去导入插件 / 订阅", Modifier.fillMaxWidth()) { onGoPlugins() }
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .clip(CircleShape)
                    .background(c.surface)
                    .border(0.75.dp, c.hairline, CircleShape)
                    .pressClick(label = "从备份还原") { onGoBackup() },
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Download, null, tint = c.text, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("从 PC / 手机备份还原 (.idjbackup)", color = c.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .pressClick(label = "先自己逛逛") { onDismiss() }
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.Center,
            ) {
                Text("先自己逛逛", color = c.secondary, fontSize = 13.5.sp)
            }
        }
    }
}

/** iOS AI剧: 红果 AI剧 | 黄果 AI 站 (the latter only behind the adult gate). */
@Composable
private fun AiPage(onOpen: (String) -> Unit) {
    if (!IdjApp.instance.cms.adultUnlocked) { FeedPage(HomeSource.ai, onOpen); return }
    val aiTabs = remember { listOf("红果 AI剧", "黄果 AI 站") }
    val sel = (HomeSubSel.map[HomeSource.ai.label] ?: 0).coerceIn(0, 1)
    val metrics = LocalLayoutMetrics.current
    val reduceMotion = LocalReduceMotion.current
    Column(Modifier.fillMaxSize()) {
        ContinuityCapsuleTabs(
            items = aiTabs,
            selected = aiTabs[sel],
            label = { it },
            onSelect = { HomeSubSel.map[HomeSource.ai.label] = aiTabs.indexOf(it) },
            modifier = Modifier.padding(horizontal = metrics.pagePadding).padding(bottom = 12.dp),
        )
        AnimatedContent(
            targetState = sel,
            modifier = Modifier.weight(1f),
            transitionSpec = {
                val dir = (targetState - initialState).coerceIn(-1, 1)
                Motion.tabEnter(dir, reduceMotion) togetherWith Motion.tabExit(dir, reduceMotion)
            },
            label = "aiSubTab",
        ) { activeIdx ->
            if (activeIdx == 1) app.iduanju.huangguo.HuangguoFeedPage(onOpen, aiOnly = true)
            else FeedPage(HomeSource.ai, onOpen)
        }
    }
}

/** 首页右上角统一更新入口：无结果/过期时点按全量检测，有更新时带角标并打开升级清单。 */
@Composable
private fun HomeUpdateHubButton(
    hub: app.iduanju.update.UpdateHubController,
    onClick: () -> Unit,
    onMedia: Boolean = false,
    bare: Boolean = false,
) {
    val c = IdjThemeColors
    val snap = hub.snapshot
    val count = snap?.updateCount ?: 0
    val detecting = hub.detecting
    val desc = when {
        detecting -> "正在检测更新"
        count > 0 -> "检测更新，有 $count 项可升级"
        else -> "检测更新"
    }
    Box(
        Modifier
            .size(if (bare) 36.dp else 44.dp)
            .testTag("home.update")
            .pressClick(label = desc, enabled = !detecting) { onClick() },
    ) {
        Box(
            Modifier.fillMaxSize().then(if (bare) Modifier else Modifier.ymControlSurface(CircleShape, onMedia = onMedia, floating = true)),
            contentAlignment = Alignment.Center,
        ) {
            if (detecting) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = if (onMedia) Color.White.copy(alpha = 0.95f) else c.accent)
            } else {
                Icon(
                    Icons.Outlined.SystemUpdate, null,
                    tint = if (onMedia) Color.White.copy(alpha = 0.95f) else if (count > 0) c.accent else c.secondary,
                    modifier = Modifier.size(19.dp),
                )
            }
        }
        if (count > 0 && !detecting) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .clip(CircleShape)
                    .background(c.accent)
                    .padding(horizontal = 4.dp, vertical = 1.dp),
            ) {
                Text(
                    if (count > 99) "99+" else "$count",
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun HomeUpdateRow(
    title: String,
    sub: String,
    checked: Boolean,
    enabled: Boolean,
    result: String?,
    onIgnore: (() -> Unit)? = null,
    onToggle: (Boolean) -> Unit,
) {
    val c = IdjThemeColors
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(c.surface.copy(alpha = 0.65f))
            .border(0.6.dp, c.hairline, RoundedCornerShape(12.dp))
            .clickable(enabled = enabled) { onToggle(!checked) }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        GlassCheckbox(checked, { onToggle(it) }, enabled = enabled)
        Column(Modifier.weight(1f)) {
            Text(title, color = c.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, color = c.secondary, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (result != null) {
                val ok = result.startsWith("已升级") || result.startsWith("App 更新已打开")
                Text(result, color = if (ok) c.ok else c.accentWarm, fontSize = 12.sp, lineHeight = 17.sp)
            }
        }
        if (onIgnore != null) {
            Text(
                "忽略",
                color = c.accent,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(enabled = enabled) { onIgnore() }
                    .padding(horizontal = 6.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun HomeUpdateGroupHeader(
    title: String,
    count: Int,
    enabled: Boolean = true,
    onIgnoreGroup: () -> Unit,
) {
    val c = IdjThemeColors
    Row(
        Modifier.fillMaxWidth().padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, color = c.text, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("$count 项", color = c.secondary, fontSize = 12.sp)
        Spacer(Modifier.weight(1f))
        Text(
            "忽略整组",
            color = if (enabled) c.accent else c.tertiary,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(enabled = enabled) { onIgnoreGroup() }
                .padding(horizontal = 6.dp, vertical = 6.dp),
        )
    }
}

private sealed interface UpdateIgnoreTarget {
    data class App(val currentVersion: String, val newVersion: String) : UpdateIgnoreTarget
    data class Plugin(val item: app.iduanju.update.PluginUpdateItem) : UpdateIgnoreTarget
    data class Group(
        val subscriptionUrl: String,
        val subscriptionName: String,
        val items: List<app.iduanju.update.PluginUpdateItem>,
    ) : UpdateIgnoreTarget
}

/** Permanent-vs-this-version choice shown by the ignore dialog (also rendered directly in screenshots). */
@Composable
internal fun UpdateIgnoreChoicePanel(
    message: String,
    onPermanent: () -> Unit,
    onThisVersion: () -> Unit,
    onCancel: () -> Unit,
) {
    val c = IdjThemeColors
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(message, color = c.secondary, fontSize = 13.sp, lineHeight = 19.sp)
        GlassButton("永久忽略", Modifier.fillMaxWidth(), ButtonTone.Primary) { onPermanent() }
        GlassButton("忽略这个版本", Modifier.fillMaxWidth(), ButtonTone.Glass) { onThisVersion() }
        GlassButton("取消", Modifier.fillMaxWidth(), ButtonTone.Plain) { onCancel() }
    }
}

/**
 * 可选升级清单内容：按订阅分组（App 单独成组），组级/插件级/App 均可忽略
 * （永久忽略或忽略这个版本），被忽略项进「已忽略」区可恢复。抽出为可截图的
 * 纯内容，[HomeUpdateSheet] 只负责套玻璃弹窗壳与升级动作。
 */
@Composable
internal fun HomeUpdateSheetContent(
    detecting: Boolean,
    progressText: String?,
    snapshot: app.iduanju.update.UpdateHubSnapshot?,
    ignores: app.iduanju.update.UpdateIgnores,
    ignoredSnapshot: app.iduanju.update.UpdateHubSnapshot?,
    selectedKeys: Set<String>,
    onToggleKey: (String, Boolean) -> Unit,
    results: Map<String, String>,
    upgrading: Boolean,
    onRedetect: () -> Unit,
    onUpgradeSelected: () -> Unit,
    onIgnoreApp: (Boolean) -> Unit,
    onIgnorePlugin: (app.iduanju.update.PluginUpdateItem, Boolean) -> Unit,
    onIgnoreGroup: (String, String, List<app.iduanju.update.PluginUpdateItem>, Boolean) -> Unit,
    onRestoreIgnore: (app.iduanju.update.UpdateIgnoreEntry) -> Unit,
) {
    val c = IdjThemeColors
    var pendingIgnore by remember { mutableStateOf<UpdateIgnoreTarget?>(null) }
    val canIgnore = !upgrading && !detecting
    Column(
        Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (detecting) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = c.accent)
                Text(progressText ?: "正在检测更新…", color = c.secondary, fontSize = 13.sp)
            }
        }
        if (snapshot == null) {
            Text("还没有检测结果，点「重新检测」开始。", color = c.secondary, fontSize = 13.sp, lineHeight = 19.sp)
        } else {
            val snap = snapshot
            val ignoredEntries = app.iduanju.update.UpdateHubLogic.ignoredEntries(ignores, ignoredSnapshot)
            Text(
                "上次检测 ${app.iduanju.update.UpdateHubController.formatCheckedAt(snap.checkedAtMs)} · 已检测 ${snap.subscriptionsChecked} 个订阅",
                color = c.secondary, fontSize = 12.sp,
            )
            val appIgnored = ignores.permanentApp || ignores.appIgnoredVersion != null
            app.iduanju.update.UpdateHubLogic.appStatusLine(snap, appIgnored = appIgnored)?.let { line ->
                Text(line, color = c.secondary, fontSize = 12.sp)
            }
            if (snap.hasAppUpdate) {
                val target = UpdateIgnoreTarget.App(snap.appCurrentVersion, snap.appNewVersion.orEmpty())
                HomeUpdateGroupHeader("App 本身", 1, enabled = canIgnore) { pendingIgnore = target }
                HomeUpdateRow(
                    title = "App 本身",
                    sub = "${snap.appCurrentVersion} → ${snap.appNewVersion}",
                    checked = app.iduanju.update.UpdateHubLogic.APP_KEY in selectedKeys,
                    enabled = !upgrading,
                    result = results[app.iduanju.update.UpdateHubLogic.APP_KEY],
                    onIgnore = { pendingIgnore = target },
                ) { on -> onToggleKey(app.iduanju.update.UpdateHubLogic.APP_KEY, on) }
            }
            val groups = snap.pluginUpdates
                .groupBy { it.subscriptionUrl }
                .entries
                .sortedWith(compareBy({ it.value.first().subscriptionName }, { it.key }))
            groups.forEach { (url, items) ->
                val groupName = items.first().subscriptionName
                val target = UpdateIgnoreTarget.Group(url, groupName, items)
                HomeUpdateGroupHeader(groupName, items.size, enabled = canIgnore) { pendingIgnore = target }
                items.forEach { item ->
                    HomeUpdateRow(
                        title = item.name,
                        sub = "v${item.currentVersion} → v${item.newVersion} · ${item.subscriptionName}",
                        checked = item.pluginId in selectedKeys,
                        enabled = !upgrading,
                        result = results[item.pluginId],
                        onIgnore = { pendingIgnore = UpdateIgnoreTarget.Plugin(item) },
                    ) { on -> onToggleKey(item.pluginId, on) }
                }
            }
            if (!snap.hasUpdates && snap.failures.isEmpty()) {
                Text(
                    if (ignoredEntries.isEmpty()) "App 与插件订阅已是最新。"
                    else "没有可升级的更新，已忽略的更新见下方「已忽略」。",
                    color = c.ok, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                )
            }
            snap.failures.forEach { f ->
                Text("检测失败：${f.label} — ${f.message}", color = c.accentWarm, fontSize = 12.5.sp, lineHeight = 18.sp)
            }
            if (ignoredEntries.isNotEmpty()) {
                Text(
                    "已忽略（${ignoredEntries.size}）",
                    color = c.text, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 4.dp),
                )
                ignoredEntries.forEach { entry ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(c.surface.copy(alpha = 0.65f))
                            .border(0.6.dp, c.hairline, RoundedCornerShape(12.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(entry.title, color = c.text, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(entry.detail, color = c.secondary, fontSize = 12.sp, lineHeight = 17.sp)
                        }
                        Text(
                            "取消忽略",
                            color = c.accent,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(enabled = canIgnore) { onRestoreIgnore(entry) }
                                .padding(horizontal = 6.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            GlassButton(
                "重新检测",
                Modifier.weight(1f),
                ButtonTone.Glass,
                enabled = !detecting && !upgrading,
            ) { onRedetect() }
            GlassButton(
                if (upgrading) "升级中…" else "升级选中项（${selectedKeys.size}）",
                Modifier.weight(1f),
                ButtonTone.Primary,
                enabled = !upgrading && !detecting && selectedKeys.isNotEmpty(),
                loading = upgrading,
            ) { onUpgradeSelected() }
        }
    }
    pendingIgnore?.let { target ->
        val message = when (target) {
            is UpdateIgnoreTarget.App ->
                "忽略 App 本身的更新（${target.currentVersion} → ${target.newVersion}）？\n" +
                    "永久忽略：今后所有 App 版本都不再提示。\n" +
                    "忽略这个版本：只忽略 v${target.newVersion}，App 有更新版本再提示。"
            is UpdateIgnoreTarget.Plugin ->
                "忽略「${target.item.name}」的更新（v${target.item.currentVersion} → v${target.item.newVersion}）？\n" +
                    "永久忽略：今后所有版本都不再提示。\n" +
                    "忽略这个版本：只忽略 v${target.item.newVersion}，有更新版本再提示。"
            is UpdateIgnoreTarget.Group ->
                "忽略订阅「${target.subscriptionName}」整组的 ${target.items.size} 项更新？\n" +
                    "永久忽略：这个订阅今后所有更新都不再提示。\n" +
                    "忽略这个版本：只忽略组内当前检测到的版本，组内有更新版本再提示。"
        }
        GlassAlert(
            onDismissRequest = { pendingIgnore = null },
            title = "忽略更新",
            actions = emptyList(),
        ) {
            UpdateIgnoreChoicePanel(
                message = message,
                onPermanent = {
                    when (target) {
                        is UpdateIgnoreTarget.App -> onIgnoreApp(true)
                        is UpdateIgnoreTarget.Plugin -> onIgnorePlugin(target.item, true)
                        is UpdateIgnoreTarget.Group -> onIgnoreGroup(target.subscriptionUrl, target.subscriptionName, target.items, true)
                    }
                    pendingIgnore = null
                },
                onThisVersion = {
                    when (target) {
                        is UpdateIgnoreTarget.App -> onIgnoreApp(false)
                        is UpdateIgnoreTarget.Plugin -> onIgnorePlugin(target.item, false)
                        is UpdateIgnoreTarget.Group -> onIgnoreGroup(target.subscriptionUrl, target.subscriptionName, target.items, false)
                    }
                    pendingIgnore = null
                },
                onCancel = { pendingIgnore = null },
            )
        }
    }
}

/** 可选升级清单：默认全选，可逐项取消；升级走现有插件安装与 App 更新流程。 */
@Composable
private fun HomeUpdateSheet(
    hub: app.iduanju.update.UpdateHubController,
    onDismiss: () -> Unit,
    onToast: (String) -> Unit,
) {
    val snap = hub.snapshot
    var selectedKeys by remember(snap?.checkedAtMs, snap?.pluginUpdates?.size, snap?.appNewVersion) {
        mutableStateOf(app.iduanju.update.UpdateHubLogic.defaultSelectedKeys(snap))
    }
    var upgrading by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<Map<String, String>>(emptyMap()) }

    GlassBottomSheet(onDismiss, title = "检测更新", doneText = "完成", scroll = true) {
        HomeUpdateSheetContent(
            detecting = hub.detecting,
            progressText = hub.progressText,
            snapshot = snap,
            ignores = hub.ignores,
            ignoredSnapshot = hub.ignoredSnapshot,
            selectedKeys = selectedKeys,
            onToggleKey = { key, on ->
                selectedKeys = if (on) selectedKeys + key else selectedKeys - key
            },
            results = results,
            upgrading = upgrading,
            onRedetect = {
                results = emptyMap()
                hub.detectAsync { }
            },
            onUpgradeSelected = {
                val current = hub.snapshot
                val items = current?.pluginUpdates.orEmpty().filter { it.pluginId in selectedKeys }
                val appSelected = app.iduanju.update.UpdateHubLogic.APP_KEY in selectedKeys && current?.hasAppUpdate == true
                upgrading = true
                hub.upgradePlugins(
                    items = items,
                    openAppAfter = appSelected,
                    onItem = { key, msg -> results = results + (key to msg) },
                    onAppOpened = {
                        onToast("App 更新已打开，请按提示下载安装")
                        onDismiss()
                    },
                    onFinished = { upgrading = false },
                )
            },
            onIgnoreApp = { permanent ->
                hub.ignoreApp(permanent)
                onToast(if (permanent) "已永久忽略 App 更新" else "已忽略这个 App 版本")
            },
            onIgnorePlugin = { item, permanent ->
                hub.ignorePlugin(item, permanent)
                onToast(if (permanent) "已永久忽略 ${item.name}" else "已忽略 ${item.name} 的这个版本")
            },
            onIgnoreGroup = { url, name, _, permanent ->
                hub.ignoreGroup(url, permanent)
                onToast(if (permanent) "已永久忽略订阅 $name" else "已忽略订阅 $name 的当前版本")
            },
            onRestoreIgnore = { entry ->
                hub.restoreIgnore(entry)
                onToast("已取消忽略：${entry.title}")
            },
        )
    }
}
