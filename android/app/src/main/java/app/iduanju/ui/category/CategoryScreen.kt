package app.iduanju.ui.category

import androidx.compose.foundation.background
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.border
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.Canvas
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.cos
import kotlin.math.sin
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.graphicsLayer
import app.iduanju.core.hongguo.HGFilterOption
import app.iduanju.core.hongguo.HGFilterRow
import app.iduanju.ui.components.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.iduanju.IdjApp
import app.iduanju.core.hongguo.HGPanel
import app.iduanju.core.hongguo.HGPage
import app.iduanju.core.hongguo.HGRankGenre
import app.iduanju.core.hongguo.HGRankSub
import app.iduanju.core.hongguo.HGSeries
import app.iduanju.ui.home.HomeFmt
import app.iduanju.ui.home.rootBottomInset
import app.iduanju.ui.profile.SettingsListTokens
import app.iduanju.ui.theme.IdjThemeColors
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.random.Random
import androidx.lifecycle.viewModelScope

/** ui-redesign 01–03 (iOS CategoryView twin): 榜单 = segmented 剧种 + chips + top-3 posters + ranked rows;
 *  筛选找片 = card panel that collapses into a sticky glass strip. */
@Composable
fun CategoryScreen(onOpenDetail: (String) -> Unit, onSearch: (() -> Unit)? = null) {
    val c = IdjThemeColors
    val ia = IdjApp.instance
    val go = app.iduanju.ui.LocalNavigate.current
    val vm: CategoryState = androidx.lifecycle.viewmodel.compose.viewModel()
    val scope = vm.scope
    var filterMode by vm.filterMode
    var selectedRankPluginId by vm.rankPluginId
    var selectedFilterPluginId by vm.filterPluginId
    var selectedGroup by vm.selectedGroup
    var selectedCatId by vm.selectedCatId
    val rankCats = vm.rankCats
    var panel by vm.panel
    var panelErr by vm.panelErr
    val selected = vm.selected
    val names = vm.names
    val items = vm.items
    var nextOffset by vm.nextOffset
    var session by vm.session
    var hasMore by vm.hasMore
    var loading by vm.loading
    var err by vm.err
    var gen by vm.gen
    var panelGen by vm.panelGen
    var filterPanelOpen by vm.filterPanelOpen

    val adult = ia.cms.adultUnlocked
    val videoPlugins by remember(adult) {
        derivedStateOf {
            ia.plugins.videoPlugins(adult).sortedByDescending { p ->
                (if (!p.adult) 4 else 0) + (if (ia.plugins.hasCapability(p.id, "peopleRank")) 2 else 0) + (if (p.type == "shortdrama") 1 else 0)
            }
        }
    }
    val rankPlugins by remember(adult) {
        derivedStateOf {
            val ranked = videoPlugins.filter { p ->
                val cats = app.iduanju.ui.home.PluginEditorialCache.categories[p.id].orEmpty()
                cats.any { it.isRank }
            }
            if (ranked.isNotEmpty()) ranked else videoPlugins
        }
    }
    val filterPlugins by remember(adult) {
        derivedStateOf { ia.plugins.videoPlugins(adult, "filterPanel").sortedBy { it.adult } }
    }
    val preferredRankId = discoverPreferredPluginId(ia.settings.lastHomePageKey, rankPlugins.map { it.id })
    val preferredFilterId = discoverPreferredPluginId(ia.settings.lastHomePageKey, filterPlugins.map { it.id })
    val activeRankPlugin = rankPlugins.firstOrNull { it.id == selectedRankPluginId }
        ?: rankPlugins.firstOrNull { it.id == preferredRankId } ?: rankPlugins.firstOrNull()
    val activeFilterPlugin = filterPlugins.firstOrNull { it.id == selectedFilterPluginId }
        ?: filterPlugins.firstOrNull { it.id == preferredFilterId } ?: filterPlugins.firstOrNull()

    val effectiveRankCats by remember {
        derivedStateOf {
            val ranked = rankCats.filter { it.isRank }
            if (ranked.isNotEmpty()) ranked else rankCats.toList()
        }
    }
    val rankGroups by remember {
        derivedStateOf {
            val cats = effectiveRankCats
            val hasExplicit = cats.any { !it.group.isNullOrBlank() }
            val out = ArrayList<String>()
            if (hasExplicit) {
                for (cat in cats) {
                    val g = cat.group?.trim().orEmpty()
                    if (g.isNotEmpty() && g !in out) out.add(g)
                }
            } else {
                for (cat in cats) {
                    val dot = cat.name.indexOf('·')
                    if (dot > 0) {
                        val g = cat.name.substring(0, dot)
                        if (g !in out) out.add(g)
                    }
                }
            }
            out
        }
    }
    val visibleRankSubs by remember {
        derivedStateOf {
            val cats = effectiveRankCats
            if (rankGroups.isEmpty()) cats
            else {
                val g = if (selectedGroup in rankGroups) selectedGroup else rankGroups.first()
                if (cats.any { !it.group.isNullOrBlank() }) cats.filter { it.group?.trim() == g }
                else cats.filter { it.name.startsWith("$g·") }
            }
        }
    }
    val activeRankCat = visibleRankSubs.firstOrNull { it.id == selectedCatId } ?: visibleRankSubs.firstOrNull()
    fun shortLabel(cat: app.iduanju.core.cms.CMSCategory): String =
        if (rankGroups.isNotEmpty() && '·' in cat.name) cat.name.substringAfter('·') else cat.name

    fun load(reset: Boolean) {
        if (loading && !reset) return
        if (reset) { items.clear(); nextOffset = 0; session = null; hasMore = false; gen++ }
        val myGen = gen
        val isFilter = filterMode
        val selectedIds = selected.values.filter { it.isNotEmpty() }.sorted()
        val seenIds = items.mapNotNull { app.iduanju.core.plugin.PluginVideo.parseSid(it.seriesId)?.second }
        val requestOffset = nextOffset
        val requestSession = session
        val rPid = activeRankPlugin?.id
        val fPid = activeFilterPlugin?.id
        val catId = activeRankCat?.id.orEmpty()
        if (!isFilter && rPid == null) return
        if (isFilter && fPid == null) return
        loading = true; err = null
        scope.launch {
            try {
                val p = withContext(Dispatchers.IO) {
                    if (!isFilter) {
                        val prov = ia.plugins.video(rPid!!)
                        val pageNo = if (reset) 1 else maxOf(2, seenIds.size / 12 + 1)
                        val res = prov.listBoard(catId, page = pageNo, offset = if (reset) null else requestOffset, sessionId = requestSession, seenIds = seenIds)
                        if (rankCats.isEmpty() && prov.categories.isNotEmpty()) {
                            withContext(Dispatchers.Main) {
                                rankCats.clear()
                                rankCats.addAll(prov.categories)
                            }
                        }
                        res
                    } else {
                        ia.plugins.video(fPid!!).filteredList(selectedIds, requestOffset, requestSession, seenIds)
                    }
                }
                if (myGen != gen) return@launch
                val seen = items.mapTo(HashSet()) { it.seriesId }
                val fresh = p.items.filter { seen.add(it.seriesId) }
                items.addAll(fresh)
                nextOffset = p.nextOffset ?: (nextOffset + fresh.size)
                session = p.sessionId
                hasMore = p.hasMore && fresh.isNotEmpty()
            } catch (e: Exception) { if (myGen == gen) err = e.message ?: "加载失败" }
            if (myGen == gen) loading = false
        }
    }

    suspend fun ensureRankCategories(pid: String) {
        // A listed plugin whose bundle is missing/broken must not take the
        // whole page down (PluginStore.video throws PluginException):
        // surface it as the page error state instead, like load() does.
        val loaded = try {
            withContext(Dispatchers.IO) {
                val prov = ia.plugins.video(pid)
                if (prov.categories.isEmpty()) runCatching { prov.list("", 1) }
                prov.categories
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { err = e.message ?: "加载失败"; emptyList() }
        rankCats.clear()
        rankCats.addAll(loaded)
        if (loaded.isNotEmpty()) app.iduanju.ui.home.PluginEditorialCache.categories[pid] = loaded
        val eff = loaded.filter { it.isRank }.ifEmpty { loaded }
        val hasExplicit = eff.any { !it.group.isNullOrBlank() }
        val groups = ArrayList<String>()
        if (hasExplicit) {
            for (cat in eff) {
                val g = cat.group?.trim().orEmpty()
                if (g.isNotEmpty() && g !in groups) groups.add(g)
            }
        } else {
            for (cat in eff) {
                val dot = cat.name.indexOf('·')
                if (dot > 0) {
                    val g = cat.name.substring(0, dot)
                    if (g !in groups) groups.add(g)
                }
            }
        }
        if (groups.isNotEmpty() && selectedGroup !in groups) selectedGroup = groups.first()
        val subs = if (groups.isEmpty()) eff else if (hasExplicit) eff.filter { it.group?.trim() == selectedGroup } else eff.filter { it.name.startsWith("${selectedGroup}·") }
        if (subs.isNotEmpty() && subs.none { it.id == selectedCatId }) selectedCatId = subs.first().id
    }

    suspend fun loadPanel() {
        val fPid = activeFilterPlugin?.id ?: run { panel = null; return }
        val selectedGenre = selected["genre"] ?: ""
        val token = ++panelGen
        panelErr = null
        try {
            val fresh = withContext(Dispatchers.IO) { ia.plugins.video(fPid).filterPanel(selectedGenre) }
            if (token == panelGen && selectedGenre == (selected["genre"] ?: "")) panel = fresh
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { if (token == panelGen) panelErr = e.message }
    }

    // Default find source follows the currently settled home source
    // (e.g. wabiHongguo selected on home/search) until the user picks a
    // source in this page by hand.
    LaunchedEffect(ia.settings.lastHomePageKey, rankPlugins.map { it.id }, filterPlugins.map { it.id }) {
        if (!vm.rankPluginManual) {
            val pref = discoverPreferredPluginId(ia.settings.lastHomePageKey, rankPlugins.map { it.id })
            if (pref != null && selectedRankPluginId != pref) {
                selectedRankPluginId = pref
                selectedGroup = ""
                selectedCatId = ""
                rankCats.clear()
                vm.loadedKey = null
            }
        }
        if (!vm.filterPluginManual) {
            val pref = discoverPreferredPluginId(ia.settings.lastHomePageKey, filterPlugins.map { it.id })
            if (pref != null && selectedFilterPluginId != pref) {
                selectedFilterPluginId = pref
                selected.clear(); names.clear(); panel = null
                vm.loadedKey = null
            }
        }
    }

    LaunchedEffect(activeRankPlugin?.id) {
        val pid = activeRankPlugin?.id ?: return@LaunchedEffect
        if (selectedRankPluginId != pid) {
            selectedRankPluginId = pid
            selectedGroup = ""
            selectedCatId = ""
            rankCats.clear()
            vm.loadedKey = null
        }
        if (rankCats.isEmpty()) ensureRankCategories(pid)
    }

    LaunchedEffect(activeFilterPlugin?.id) {
        val pid = activeFilterPlugin?.id ?: return@LaunchedEffect
        if (selectedFilterPluginId != pid) {
            selectedFilterPluginId = pid
            selected.clear(); names.clear(); panel = null
            vm.loadedKey = null
        }
    }

    LaunchedEffect(filterMode, activeRankPlugin?.id, activeFilterPlugin?.id, selectedGroup, activeRankCat?.id) {
        val activePid = if (filterMode) activeFilterPlugin?.id else activeRankPlugin?.id
        if (activePid == null) return@LaunchedEffect
        val key = "$filterMode/$activePid/$selectedGroup/${activeRankCat?.id}"
        if (vm.loadedKey == key && (items.isNotEmpty() || loading)) return@LaunchedEffect
        if (!filterMode && rankCats.isEmpty()) ensureRankCategories(activePid)
        if (filterMode && panel == null) loadPanel()
        if (!filterMode || panel != null) {
            vm.loadedKey = "$filterMode/$activePid/$selectedGroup/${activeRankCat?.id}"
            load(true)
        }
    }
    val grid = vm.grid
    LaunchedEffect(grid) {
        snapshotFlow { grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.collect { last ->
            if (hasMore && !loading && last >= grid.layoutInfo.totalItemsCount - 4) load(false)
        }
    }
    val scrolled by remember { derivedStateOf { grid.firstVisibleItemIndex > 0 || grid.firstVisibleItemScrollOffset > 6 } }
    val collapsed by remember { derivedStateOf { filterMode && panel != null && grid.firstVisibleItemIndex >= 2 } }

    fun selectOption(row: HGFilterRow, value: String) {
        if (row.type == "genre") {
            selected.clear(); names.clear(); if (value.isNotEmpty()) { selected["genre"] = value; names["genre"] = row.items.firstOrNull { it.id == value }?.name ?: "" }
            gen++; items.clear(); hasMore = false; panel = null
            scope.launch { loadPanel(); if (panel != null) load(true) }
        } else {
            if (value.isEmpty()) { selected.remove(row.type); names.remove(row.type) }
            else { selected[row.type] = value; names[row.type] = row.items.firstOrNull { it.id == value }?.name ?: "" }
            load(true)
        }
    }
    fun resetAll() { selected.clear(); names.clear(); gen++; items.clear(); panel = null; scope.launch { loadPanel(); if (panel != null) load(true) } }
    val picks by remember { derivedStateOf {
        panel?.rows?.mapNotNull { r -> selected[r.type]?.takeIf { it.isNotEmpty() }?.let { id -> r.type to (r.items.firstOrNull { it.id == id }?.name ?: names[r.type] ?: "") } }?.filter { it.second.isNotEmpty() } ?: emptyList()
    } }
    val cols = LocalLayoutMetrics.current.posterCols
    val full: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
    val pageColor = c.bg
    val gridBackdrop = rememberGlassBackdrop(pageColor)

    DSPage(glow = !scrolled) {
        LazyVerticalGrid(GridCells.Fixed(cols), Modifier.fillMaxSize().statusBarsPadding().then(if (filterMode) Modifier.glassBackdropSource(gridBackdrop) else Modifier), state = grid,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = rootBottomInset() + 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) {
            item("findheader", full, "findheader") {
                val switcherPlugins = if (filterMode) filterPlugins else rankPlugins
                val currentPlugin = if (filterMode) activeFilterPlugin else activeRankPlugin
                var menuOpen by remember { mutableStateOf(false) }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RoundIconButton(Icons.AutoMirrored.Filled.ArrowBack, "返回", size = 40.dp) {
                        if (!filterMode) filterMode = true else go("home")
                    }
                    Text("找片", color = c.text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Text(
                        if (filterMode) "榜单" else "找片",
                        color = c.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(start = 2.dp).pressClick(label = if (filterMode) "榜单" else "找片") { filterMode = !filterMode },
                    )
                    Spacer(Modifier.weight(1f))
                    if (switcherPlugins.size > 1 && currentPlugin != null) {
                        Box {
                            GlassButton(currentPlugin.name + " ▾", tone = ButtonTone.Glass, size = ButtonSize.Small) { menuOpen = true }
                            androidx.compose.material3.DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                switcherPlugins.forEach { p ->
                                    androidx.compose.material3.DropdownMenuItem(
                                        text = { Text(if (p.id == currentPlugin.id) "✓ ${p.name}" else p.name) },
                                        onClick = {
                                            menuOpen = false
                                            if (filterMode) { vm.filterPluginManual = true; selectedFilterPluginId = p.id } else { vm.rankPluginManual = true; selectedRankPluginId = p.id; rankCats.clear() }
                                        },
                                    )
                                }
                            }
                        }
                    }
                    if (onSearch != null) RoundIconButton(Icons.Rounded.Search, "搜索", size = 40.dp, onClick = onSearch)
                }
            }
            val count = items.size
            // Synchronous skeleton gate (find page only): the wheel block and
            // the below filter/grid first screen reveal together, only when
            // the wheel batch+cover is ready (or settled empty/failed) AND
            // the grid/filter first screen is ready. Until then both show
            // skeletons; an empty/failed side settles honestly instead of
            // skeletoning forever.
            val wheelKeyNow = wheelPoolKey(activeFilterPlugin?.id.orEmpty(), selected.values.filter { it.isNotEmpty() }.sorted())
            val wheelStateNow = vm.wheelState
            val wheelReadyNow = wheelStateNow.loadedKey == wheelKeyNow && wheelStateNow.pool.isNotEmpty() && !wheelStateNow.loading
            val wheelSettledNow = wheelStateNow.loadedKey == wheelKeyNow && !wheelStateNow.loading && wheelStateNow.pool.isEmpty()
            val gridFinishedNow = !loading && (err != null || panelErr != null || vm.loadedKey != null)
            val gridReadyNow = wheelGridReady(count > 0, gridFinishedNow)
            val revealNow = wheelRevealReady(wheelReadyNow, wheelSettledNow, gridReadyNow)
            if (!filterMode) {
                if (rankPlugins.isEmpty()) {
                    item("emptyPlugins", full, "empty") {
                        Column(Modifier.fillMaxWidth().padding(top = 56.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            EmptyState("暂未安装片源插件", note = "App 不再内置第三方片源，请先到「我的 → 插件」安装视频或短剧插件。", icon = Icons.Rounded.FilterList)
                            GlassButton("前往插件管理") { go("plugins") }
                        }
                    }
                } else {
                    item("rankhead", full, "rankhead") {
                        Column {
                            if (rankGroups.isNotEmpty()) {
                                SegmentedTabs(rankGroups, if (selectedGroup in rankGroups) selectedGroup else rankGroups.first(), { it }, { g ->
                                    selectedGroup = g
                                    val eff = effectiveRankCats
                                    val subs = if (eff.any { !it.group.isNullOrBlank() }) eff.filter { it.group?.trim() == g } else eff.filter { it.name.startsWith("$g·") }
                                    if (subs.isNotEmpty()) selectedCatId = subs.first().id
                                }, Modifier.padding(top = 22.dp))
                            }
                            if (visibleRankSubs.isNotEmpty()) {
                                ChipRow(visibleRankSubs, activeRankCat ?: visibleRankSubs.first(), { shortLabel(it) }, { selectedCatId = it.id }, start = 0.dp, modifier = Modifier.padding(top = if (rankGroups.isEmpty()) 18.dp else 12.dp))
                            }
                            Spacer(Modifier.height(18.dp))
                        }
                    }
                    if (count > 0) {
                        item("top3", full, "top3") {
                            val topCount = minOf(count, 3)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                for (i in 0 until topCount) {
                                    Box(Modifier.weight(1f)) { PosterCell(items[i], i + 1, onOpen = onOpenDetail) }
                                }
                                repeat(3 - topCount) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                    items((count - 3).coerceAtLeast(0), key = { items[it + 3].seriesId }, span = { full() }, contentType = { "rank" }) { i ->
                        Column(Modifier.padding(top = if (i == 0) 12.dp else 0.dp)) {
                            if (i > 0) Hairline()
                            RankRow(items[i + 3], i + 4, onOpenDetail)
                        }
                    }
                    if (count == 0 && err == null && (loading || vm.loadedKey == null)) {
                        items(cols, key = { "skeleton$it" }, contentType = { "skeleton" }) { PosterSkeleton(Modifier.padding(bottom = 12.dp)) }
                        items(5, key = { "rowSkeleton$it" }, span = { full() }, contentType = { "rowSkeleton" }) { RowSkeleton(thumb = 62.dp) }
                    }
                }
            } else {
                if (filterPlugins.isEmpty()) {
                    item("emptyFilterPlugins", full, "empty") {
                        Column(Modifier.fillMaxWidth().padding(top = 56.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            EmptyState("暂无支持筛选找片的插件", note = "安装支持多维筛选（filterPanel）的插件后即可在此按题材找片。", icon = Icons.Rounded.FilterList)
                            GlassButton("前往插件管理") { go("plugins") }
                        }
                    }
                } else {
                    item("wheel", full, "wheel") {
                        val wheelPid = activeFilterPlugin?.id
                        val wheelIds = selected.values.filter { it.isNotEmpty() }.sorted()
                        Column(Modifier.padding(top = 22.dp)) {
                            DiscoverWheel(
                                loadPool = { if (wheelPid == null) emptyList() else fetchWheelPool(wheelPid, wheelIds) },
                                loadFreshBatch = { excludeIds -> if (wheelPid == null) emptyList() else fetchWheelRandomBatch(wheelPid, wheelIds, excludeIds) },
                                contentReady = revealNow,
                                poolKey = wheelPoolKey(wheelPid.orEmpty(), wheelIds),
                                onOpen = onOpenDetail,
                                initialPool = items.take(WHEEL_POOL_LIMIT),
                                wheelState = vm.wheelState,
                            )
                        }
                    }
                    item("allfilmtitle", full, "allfilmtitle") {
                      if (!revealNow) {
                        Row(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            SkeletonBlock(Modifier.width(120.dp).height(18.dp), 6.dp)
                            Spacer(Modifier.weight(1f))
                            SkeletonBlock(Modifier.width(72.dp).height(34.dp), 17.dp)
                        }
                      } else {
                        Row(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("全部影片", color = c.text, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            Row(
                                Modifier.heightIn(min = 34.dp).clip(CircleShape)
                                    .background(if (filterPanelOpen) c.accent else c.glass)
                                    .testTag("discover.filterToggle")
                                    .pressClick(label = "筛选") { filterPanelOpen = !filterPanelOpen }
                                    .padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Icon(Icons.Rounded.Tune, null, Modifier.size(16.dp), tint = if (filterPanelOpen) c.onAccent else c.secondary)
                                Text("筛选", color = if (filterPanelOpen) c.onAccent else c.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                      }
                    }
                    if (filterPanelOpen && revealNow) item("panel", full, "panel") {

                        Column(Modifier.padding(top = 22.dp, bottom = 16.dp)) {
                            val p = panel
                            when {
                                p != null -> FilterPanel(p, selected, picks, ::selectOption, onRemove = { t -> p.rows.firstOrNull { it.type == t }?.let { selectOption(it, "") } }, onReset = ::resetAll)
                                panelErr != null -> ErrorState("加载失败", note = panelErr) { scope.launch { loadPanel(); if (panel != null) load(true) } }
                                else -> SkeletonBlock(Modifier.fillMaxWidth().height(230.dp), 20.dp)
                            }
                        }
                    }
                    if (revealNow) {
                        items(count, key = { items[it].seriesId }, contentType = { "poster" }) { i ->
                            val s = items[i]
                            PosterCell(s, null, s.tags.take(2).joinToString(" · ").ifEmpty { null }, onOpenDetail, Modifier.padding(bottom = 16.dp))
                        }
                    } else {
                        items(cols * 2, key = { "skeleton$it" }, contentType = { "skeleton" }) { PosterSkeleton(Modifier.padding(bottom = 16.dp)) }
                    }
                }
            }
            item("footer", full, "footer") {
                Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                    when {
                        filterMode && !revealNow -> Box(Modifier.fillMaxWidth())
                        err != null && items.isEmpty() -> ErrorState("加载失败", note = err) { load(true) }
                        loading -> if (items.isNotEmpty()) GlassSpinner(size = 24.dp)
                        err != null -> GlassTextButton("$err · 点击重试", color = c.secondary, fontSize = 13.sp) { load(false) }
                        !hasMore && items.isNotEmpty() -> Text("没有更多了", color = c.tertiary, fontSize = 12.sp)
                    }
                }
            }
        }
        // `.topfade`
        Box(Modifier.statusBarsPadding().fillMaxWidth().height(if (collapsed) 70.dp else 24.dp).graphicsLayer { alpha = if (scrolled) 1f else 0f }
            .background(remember(c.bg) { Brush.verticalGradient(0f to c.bg, 0.42f to c.bg, 1f to c.bg.copy(alpha = 0f)) }))
        AnimatedVisibility(collapsed, Modifier.statusBarsPadding().padding(horizontal = 12.dp).padding(top = 2.dp),
            enter = slideInVertically(DS.panel()) { -it } + fadeIn(Motion.fade()), exit = slideOutVertically(DS.panel()) { -it } + fadeOut(Motion.fade())) {
            StickyStrip(picks.map { it.second }, gridBackdrop) { scope.launch { grid.animateScrollToItem(0) } }
        }
    }
}

internal const val WHEEL_POOL_LIMIT = 24
internal const val WHEEL_SPIN_DURATION_MS = 2800
/** Link-up spin while a fresh batch is being sampled: one page per turn. */
internal const val WHEEL_WAIT_SPIN_MS_PER_TURN = 1050
/** Final settle spin after the new batch replaces the old one. */
internal const val WHEEL_SETTLE_DURATION_MS = 950
/** Brief pause after landing, before the state counts as at rest. */
internal const val WHEEL_SETTLE_PAUSE_MS = 280L

/** Tick radii as fractions of the disc radius. The rotating ticks and the
 *  static top pointer share these, so both are drawn on one coordinate
 *  spec measured from the same disc centre. */
internal const val WHEEL_FILM_TICK_INNER_FRACTION = 0.848f
internal const val WHEEL_MINOR_TICK_INNER_FRACTION = 0.888f
internal const val WHEEL_TICK_OUTER_FRACTION = 0.952f
internal const val WHEEL_POINTER_TIP_FRACTION = WHEEL_TICK_OUTER_FRACTION
internal const val WHEEL_POINTER_BASE_FRACTION = 0.998f

/** Static top-pointer tip in disc coordinates: exactly on the vertical
 *  centre line (x = centre x), at the outer end of the tick that parks at
 *  the top — the same point the tick drawing uses for angle -90 degrees. */
internal fun wheelPointerTip(discSize: Size): Offset {
    val radius = discSize.minDimension / 2f
    return Offset(
        discSize.width / 2f,
        discSize.height / 2f - radius * WHEEL_POINTER_TIP_FRACTION,
    )
}

/** Clockwise travel from any current angle (the wait-spin is usually
 *  cancelled mid-turn) to the next exact landing on [target], plus
 *  [extraLoops] full turns. The landing angle is congruent to
 *  wheelRotationForIndex(target, size) mod 360, so the target tick parks
 *  exactly under the top pointer however far the wait-spin got. */
internal fun wheelSettleTotalDegrees(currentRotation: Float, target: Int, size: Int, extraLoops: Int = 1): Float {
    if (size <= 0) return extraLoops * 360f
    val base = wheelRotationForIndex(target, size)
    val delta = ((base - currentRotation) % 360f + 360f) % 360f
    return extraLoops * 360f + delta
}

internal fun wheelPickIndex(size: Int, lastIndex: Int, random: Random = Random.Default): Int {
    if (size == 0) return -1
    if (size == 1) return 0
    val pick = random.nextInt(size)
    return if (pick == lastIndex) (lastIndex + 1) % size else pick
}

internal fun wheelStepCount(size: Int, from: Int, target: Int, minSteps: Int = 18): Int {
    if (size == 0) return 0
    val start = from.coerceIn(0, size - 1)
    val goal = target.coerceIn(0, size - 1)
    val extra = ((goal - start - minSteps) % size + size) % size
    return minSteps + extra
}

/** Pool index whose tick sits at the top pointer when the disc is rotated
 *  by [rotationDegrees] clockwise. Ticks start at the top and go clockwise,
 *  so increasing rotation brings decreasing indices to the top. */
internal fun wheelIndexForRotation(rotationDegrees: Float, size: Int): Int {
    if (size == 0) return -1
    val step = 360f / size
    val raw = Math.round(-rotationDegrees / step)
    return ((raw % size) + size) % size
}

/** Rotation in degrees clockwise, normalised to [0,360), that parks the
 *  tick of pool [index] at the top pointer. */
internal fun wheelRotationForIndex(index: Int, size: Int): Float {
    if (size == 0) return 0f
    val step = 360f / size
    val r = (-index.coerceIn(0, size - 1) * step) % 360f
    return if (r < 0f) r + 360f else r
}

/** Total clockwise rotation for one draw: at least two full loops plus the
 *  forward delta that lands the disc exactly on [target]. */
internal fun wheelSpinTotalDegrees(size: Int, fromIndex: Int, target: Int, loops: Int = 2): Float {
    if (size <= 1) return loops * 360f
    val step = 360f / size
    val from = fromIndex.coerceIn(0, size - 1)
    val goal = target.coerceIn(0, size - 1)
    val deltaSteps = ((from - goal) % size + size) % size
    return loops * 360f + deltaSteps * step
}

/** "全X集 · 题材" line shown under the winning title. */
internal fun wheelMetaLine(s: HGSeries): String {
    val parts = ArrayList<String>()
    HomeFmt.progress(s)?.let { parts.add(it) }
    s.tags.firstOrNull()?.let { parts.add(it) }
    return parts.joinToString(" · ")
}

internal fun rankTwoDigitLabel(rank: Int): String? = if (rank in 1..24) "%02d".format(rank) else null

private suspend fun fetchWheelPool(pid: String, filterIds: List<String>): List<HGSeries> = withContext(Dispatchers.IO) {
    val prov = IdjApp.instance.plugins.video(pid)
    val out = ArrayList<HGSeries>()
    var offset = 0
    var session: String? = null
    repeat(3) {
        if (out.size >= WHEEL_POOL_LIMIT) return@withContext out
        val page = prov.filteredList(filterIds, offset, session, out.mapNotNull { app.iduanju.core.plugin.PluginVideo.parseSid(it.seriesId)?.second })
        val known = out.mapTo(HashSet()) { it.seriesId }
        val fresh = page.items.filter { known.add(it.seriesId) }
        out.addAll(fresh)
        if (!page.hasMore || fresh.isEmpty()) return@withContext out
        val next = page.nextOffset ?: (offset + fresh.size)
        if (next <= offset) return@withContext out
        offset = next
        session = page.sessionId
    }
    out
}

/** True random sampling for 换一批: probes the catalogue depth with doubling
 *  offsets, then fetches pages at random offsets and selects a fresh batch
 *  excluding the previous one. Uses only the existing filteredList
 *  offset/session/seenIds protocol. Plugins that ignore random offsets
 *  (the probe comes back as the first page) fall back to a sequential
 *  nextOffset walk collecting a deeper candidate pool. Bounded fetches;
 *  callers keep the old batch when this returns empty or throws. */
private suspend fun fetchWheelRandomBatch(
    pid: String,
    filterIds: List<String>,
    excludeIds: Set<String>,
    random: Random = Random.Default,
): List<HGSeries> = withContext(Dispatchers.IO) {
    val prov = IdjApp.instance.plugins.video(pid)
    val candidates = LinkedHashMap<String, HGSeries>()
    fun addAll(items: List<HGSeries>) {
        for (it in items) if (it.seriesId.isNotEmpty()) candidates.putIfAbsent(it.seriesId, it)
    }
    fun rawIds(ids: Collection<String>): List<String> =
        ids.mapNotNull { app.iduanju.core.plugin.PluginVideo.parseSid(it)?.second }
    suspend fun fetchPage(offset: Int, session: String?): HGPage {
        val seen = (rawIds(excludeIds) + rawIds(candidates.keys)).distinct()
        return prov.filteredList(filterIds, offset, session, seen)
    }
    suspend fun fetchQuiet(offset: Int, session: String?): HGPage? = try {
        fetchPage(offset, session)
    } catch (e: CancellationException) { throw e } catch (e: Exception) { null }

    val first = fetchPage(0, null)
    addAll(first.items)
    val pageSize = first.items.size
    if (pageSize == 0 || !first.hasMore) {
        return@withContext selectWheelBatch(candidates.values.toList(), excludeIds, random = random)
    }
    val align = maxOf(1, pageSize)
    val firstIds = first.items.map { it.seriesId }.toSet()

    // Depth probe at doubling offsets; also detects offset-ignoring plugins.
    var totalEstimate: Int? = null
    var offsetIgnored = false
    var multiplier = 1
    var probes = 0
    var lastProbeOffset = 0
    while (probes < 6) {
        val probeOffset = align * multiplier
        lastProbeOffset = probeOffset
        val page = fetchQuiet(probeOffset, null) ?: break
        val ids = page.items.map { it.seriesId }.toSet()
        if (ids.isNotEmpty() && ids == firstIds) { offsetIgnored = true; break }
        addAll(page.items)
        if (page.items.isEmpty() || !page.hasMore) {
            totalEstimate = probeOffset + page.items.size
            break
        }
        multiplier *= 2
        probes++
    }
    if (totalEstimate == null && !offsetIgnored) {
        totalEstimate = lastProbeOffset + align
    }

    suspend fun sequentialFill(maxSteps: Int) {
        var offset = first.nextOffset ?: align
        var session = first.sessionId
        var steps = 0
        while (steps < maxSteps && candidates.size < 160) {
            val page = fetchQuiet(offset, session) ?: return
            addAll(page.items)
            if (!page.hasMore || page.items.isEmpty()) return
            val next = page.nextOffset ?: (offset + page.items.size)
            if (next <= offset) return
            offset = next
            session = page.sessionId
            steps++
        }
    }

    if (offsetIgnored) {
        sequentialFill(9)
        return@withContext selectWheelBatch(candidates.values.toList(), excludeIds, random = random)
    }

    val total = totalEstimate ?: (align * 2)
    if (total > align) {
        for (off in wheelRandomOffsets(total, align, 5, random)) {
            val page = fetchQuiet(off, null) ?: continue
            addAll(page.items)
        }
    }
    val freshCount = candidates.keys.count { it !in excludeIds }
    if (freshCount < WHEEL_POOL_LIMIT) sequentialFill(6)
    selectWheelBatch(candidates.values.toList(), excludeIds, random = random)
}

internal fun wheelNearestRotationForIndex(currentRotation: Float, index: Int, size: Int): Float {
    if (size <= 0) return currentRotation
    val base = wheelRotationForIndex(index, size)
    var diff = (base - currentRotation) % 360f
    if (diff > 180f) diff -= 360f else if (diff < -180f) diff += 360f
    return currentRotation + diff
}

/** Rotation (degrees clockwise) nearest to [rotationDegrees] that parks
 *  some pool tick exactly at the top pointer — the snap target when a disc
 *  drag ends between two ticks. */
internal fun wheelNearestRotation(rotationDegrees: Float, size: Int): Float {
    if (size <= 0) return rotationDegrees
    return wheelNearestRotationForIndex(rotationDegrees, wheelIndexForRotation(rotationDegrees, size), size)
}

/** Disc rotation while dragging: a full-width horizontal drag turns the
 *  disc exactly one loop, so a leftward swipe (negative px) rotates
 *  counter-clockwise and advances to the next index. */
internal fun wheelDragRotation(startRotation: Float, dragPx: Float, discWidthPx: Float): Float =
    if (discWidthPx <= 0f) startRotation else startRotation + dragPx * 360f / discWidthPx

/** Pool key shared by the find page, the preload cache and the warm-up:
 *  plugin id + sorted filter ids. An empty filter set (the default pool)
 *  therefore ends with "|". */
internal fun wheelPoolKey(pid: String, filterIds: Collection<String>): String =
    pid + "|" + filterIds.filter { it.isNotEmpty() }.sorted().joinToString(",")

/** Warm-up order at app start: the currently selected plugin first, then the
 *  remaining filter-capable sources in their page order (deduped). */
internal fun wheelWarmCandidateIds(preferredId: String?, candidateIds: List<String>): List<String> =
    (listOfNotNull(preferredId) + candidateIds).distinct()

/** Centre-cover series for [item]: the item itself when it has a cover,
 *  otherwise the first pool entry with a usable cover, otherwise the item
 *  (title/meta always stay with the selected item). */
internal fun wheelCoverSeries(pool: List<HGSeries>, item: HGSeries): HGSeries =
    if (item.cover.isNotBlank()) item else pool.firstOrNull { it.cover.isNotBlank() } ?: item

/** Cover URL actually shown in the centre for [item] (its own, or the
 *  pool's first usable one when it has none). */
internal fun wheelDisplayCover(pool: List<HGSeries>, item: HGSeries): String =
    wheelCoverSeries(pool, item).cover

/** True when the cover that would be displayed for [item] is already in
 *  [readyCovers] (executed into Coil's cache), so showing it cannot flash
 *  the grey placeholder. */
internal fun wheelCoverReady(pool: List<HGSeries>, item: HGSeries, readyCovers: Set<String>): Boolean =
    wheelDisplayCover(pool, item).let { it.isNotBlank() && it in readyCovers }

/** Pool indices whose display cover is already loaded. The initial pick
 *  for a fresh entry is restricted to these whenever any exist, which is
 *  what guarantees the first frame shows a loaded cover, not a placeholder. */
internal fun wheelReadyCoverIndices(pool: List<HGSeries>, readyCovers: Set<String>): List<Int> =
    pool.indices.filter { wheelCoverReady(pool, pool[it], readyCovers) }

/** Random pick restricted to [candidates]; -1 when there are none. */
internal fun wheelPickIndexFrom(candidates: List<Int>, random: Random = Random.Default): Int =
    if (candidates.isEmpty()) -1 else candidates[random.nextInt(candidates.size)]

internal fun wheelCoverMemoryKey(cover: String): String = "wheel-cover:$cover"

/** Tick count for the dial: one long film tick per pool entry plus minor
 *  ticks subdividing each step, at least ~36 ticks total. Because the count
 *  is a multiple of the pool size, a parked disc always has a film tick
 *  exactly at the top pointer. */
internal fun wheelTickCount(poolSize: Int): Int {
    if (poolSize <= 0) return 36
    val subdiv = ((36 + poolSize - 1) / poolSize).coerceAtLeast(1)
    return poolSize * subdiv
}

/** Signed clockwise angle delta (degrees) of a finger moving from [prev] to
 *  [curr] around [center] in screen coordinates (y down, so the top-to-right
 *  quarter turn is +90). Near-centre moves are too noisy to angle, so they
 *  contribute nothing. */
internal fun wheelAngleDeltaDegrees(prev: Offset, curr: Offset, center: Offset): Float {
    val ax = prev.x - center.x; val ay = prev.y - center.y
    val bx = curr.x - center.x; val by = curr.y - center.y
    if (ax * ax + ay * ay < 144f || bx * bx + by * by < 144f) return 0f
    val cross = ax * by - ay * bx
    val dot = ax * bx + ay * by
    return Math.toDegrees(kotlin.math.atan2(cross, dot).toDouble()).toFloat()
}

/** Disc rotation after the finger has turned [totalClockwiseDegrees] around
 *  the centre: clockwise finger travel turns the disc clockwise. */
internal fun wheelDragRotationForAngle(startRotation: Float, totalClockwiseDegrees: Float): Float =
    startRotation + totalClockwiseDegrees

/** Whether the wheel still has to initialise for [poolKey] (first entry for
 *  this plugin/filter). Once started, returning from detail or another tab
 *  reuses the same batch and selection untouched. */
internal fun wheelShouldInitialize(startedKey: String?, poolKey: String): Boolean = startedKey != poolKey

internal fun wheelCoverRequest(context: android.content.Context, cover: String): ImageRequest =
    ImageRequest.Builder(context)
        .data(posterImageModel(cover))
        .size(360, 360)
        .memoryCacheKey(wheelCoverMemoryKey(cover))
        .build()

/** Loads [cover] into Coil's cache and only returns after the bytes are in
 *  (SuccessResult): the centre display uses the identical request + memory
 *  key, so a completed preload is what the first frame actually hits.
 *  Fire-and-forget enqueue was the 1.1.44 leak: the request sat in Coil's
 *  queue behind the other pool covers while the frame already showed the
 *  placeholder. */
internal suspend fun preloadWheelCover(context: android.content.Context, cover: String): Boolean {
    if (cover.isBlank()) return false
    val result = runCatching { context.imageLoader.execute(wheelCoverRequest(context, cover)) }.getOrNull()
    return result is SuccessResult
}

/** Executes loads for every distinct non-blank cover in [pool] (in parallel)
 *  and returns the set of cover URLs now confirmed in cache. */
internal suspend fun preloadWheelCovers(context: android.content.Context, pool: List<HGSeries>): Set<String> =
    coroutineScope {
        pool.map { it.cover }.filter { it.isNotBlank() }.distinct()
            .map { cover -> async { cover to preloadWheelCover(context, cover) } }
            .awaitAll()
            .filter { it.second }
            .map { it.first }
            .toSet()
    }

/** Wheel state kept in the find page's ViewModel (CategoryState), so the
 *  batch, rotation and landed selection survive pushing detail and popping
 *  back, and tab switches that dispose the composition. Only 换一批 changes
 *  the batch; entering a different plugin/filter (new poolKey) starts afresh. */
class DiscoverWheelState(initialRotation: Float = 0f) {
    var pool by mutableStateOf<List<HGSeries>>(emptyList())
    var startedKey by mutableStateOf<String?>(null)
    /** Pool key whose batch has actually been published (or settled empty)
     *  for it; the synchronous reveal gate reads this. */
    var loadedKey by mutableStateOf<String?>(null)
    var loading by mutableStateOf(false)
    var spinning by mutableStateOf(false)
    var landedIndex by mutableIntStateOf(-1)
    var message by mutableStateOf<String?>(null)
    var lastIndex by mutableIntStateOf(-1)
    var readyCovers by mutableStateOf<Set<String>>(emptySet())
    val rotation = Animatable(initialRotation)
    var job: Job? = null
    var settleJob: Job? = null
}

/** App-start preload for the find-page wheel: fetches the preferred (currently
 *  selected) filter-capable plugin's default-filter pool in the background and
 *  preloads its covers into Coil, so entering 找片 hits the cache and shows
 *  content at once. Fallback: when that plugin yields no usable pool, the
 *  first candidate (in warm order, at most [MAX_WARM_ATTEMPTS] tries) with a
 *  non-empty pool is cached under its own key and kept as the fallback batch
 *  for the default-filter entry. */
internal object DiscoverWheelPreload {
    private const val MAX_WARM_ATTEMPTS = 6
    @Volatile private var cachedKey: String? = null
    @Volatile private var cachedPool: List<HGSeries> = emptyList()
    @Volatile private var fallbackPool: List<HGSeries> = emptyList()
    @Volatile private var readyCovers: Set<String> = emptySet()
    @Volatile private var warmJob: Job? = null
    private val warmScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun cached(key: String): List<HGSeries>? =
        if (cachedKey == key) cachedPool.takeIf { it.isNotEmpty() } else null

    fun fallback(): List<HGSeries>? = fallbackPool.takeIf { it.isNotEmpty() }

    /** Covers confirmed loaded (executed to SuccessResult) by the warm-up. */
    fun readyCovers(): Set<String> = readyCovers

    /** Joins an in-flight warm-up so entering the find page early waits for
     *  covers to actually land instead of fetching again and flashing grey. */
    suspend fun awaitWarm() {
        runCatching { warmJob?.join() }
    }

    fun warm(context: android.content.Context, candidateIds: List<String>) {
        val appCtx = context.applicationContext
        warmJob?.cancel()
        warmJob = warmScope.launch {
            for (pid in candidateIds.take(MAX_WARM_ATTEMPTS)) {
                val key = wheelPoolKey(pid, emptyList())
                if (cached(key) != null) return@launch
                val fetched = try {
                    fetchWheelPool(pid, emptyList())
                } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyList() }
                if (fetched.isNotEmpty()) {
                    // Publish the pool only after its covers have actually
                    // been executed into cache: cached()/fallback() becoming
                    // non-null is the "ready to show at once" signal.
                    readyCovers = preloadWheelCovers(appCtx, fetched)
                    cachedPool = fetched; cachedKey = key; fallbackPool = fetched
                    return@launch
                }
            }
        }
    }
}

/** The find page's preferred plugin: the plugin half of the last settled
 *  home page key (e.g. "plugin:wabiHongguo"), when that plugin is among the
 *  find page's own candidates. Manual find-page picks win over this. */
internal fun discoverPreferredPluginId(lastHomePageKey: String?, candidateIds: Collection<String>): String? {
    val norm = lastHomePageKey
        ?.let(app.iduanju.data.SettingsStore::normalizeHomeKey)
        ?.takeIf { it.isNotBlank() } ?: return null
    val id = when {
        norm.startsWith("plugin:") -> norm.removePrefix("plugin:")
        else -> return null
    }
    return id.takeIf { it in candidateIds }
}

/** A fresh shuffled batch of the same pool for 换一批: same films, new
 *  random order on the disc. */
internal fun wheelShuffledBatch(pool: List<HGSeries>, random: Random = Random.Default): List<HGSeries> =
    if (pool.size <= 1) pool else pool.shuffled(random)

/** Picks a fresh batch for 换一批 from [candidates]: films of the
 *  previous batch ([excludeIds]) are used only as fill when there are not
 *  enough fresh ones, so a large catalogue yields a disjoint new batch. */
internal fun selectWheelBatch(
    candidates: List<HGSeries>,
    excludeIds: Set<String>,
    target: Int = WHEEL_POOL_LIMIT,
    random: Random = Random.Default,
): List<HGSeries> {
    if (target <= 0) return emptyList()
    val distinct = candidates.distinctBy { it.seriesId }.filter { it.seriesId.isNotEmpty() }
    if (distinct.isEmpty()) return emptyList()
    val fresh = distinct.filter { it.seriesId !in excludeIds }.shuffled(random)
    if (fresh.size >= target) return fresh.take(target)
    val stale = distinct.filter { it.seriesId in excludeIds }.shuffled(random)
    return (fresh + stale).take(target)
}

/** Random page-aligned offsets in [0, [totalEstimate]) for cross-page
 *  sampling; aligned to the observed page size so plugins that page by
 *  offset/page both understand them. */
internal fun wheelRandomOffsets(
    totalEstimate: Int,
    align: Int,
    count: Int,
    random: Random = Random.Default,
): List<Int> {
    if (totalEstimate <= 0 || count <= 0) return emptyList()
    val step = maxOf(1, align)
    val pages = maxOf(1, (totalEstimate + step - 1) / step)
    if (pages == 1) return listOf(0)
    val out = LinkedHashSet<Int>()
    var guard = 0
    while (out.size < minOf(count, pages) && guard < count * 4 + 8) {
        out.add(random.nextInt(pages) * step)
        guard++
    }
    if (out.isEmpty()) out.add(0)
    return out.toList()
}

/** The find page reveals the wheel and the grid/filter block together:
 *  both must be settled (ready with content, or finished empty/failed)
 *  before either shows real content. */
internal fun wheelRevealReady(wheelReady: Boolean, wheelSettled: Boolean, gridReady: Boolean): Boolean =
    gridReady && (wheelReady || wheelSettled)

/** The grid/filter block is ready once it has first-screen items or its
 *  first load has finished (empty, error or panel error all count, so the
 *  page never skeletons forever). */
internal fun wheelGridReady(hasItems: Boolean, loadFinished: Boolean): Boolean =
    hasItems || loadFinished

/** 真圆盘转盘: entering the find page independently fetches the pool for the
 *  current plugin + current filter (filteredList, never disturbing the grid
 *  paging state) and lands on a random pool item, shown before any tap. The
 *  disc itself turns with horizontal drags (finger-following rotation, snap
 *  to the nearest tick on release); 换一批 reshuffles the pool into a new
 *  batch and spins at least two clockwise loops (ease-in-out) onto a random
 *  item different from the previous landed one. The centre cover follows
 *  the tick at the top pointer and can be tapped to open its detail once
 *  the disc is at rest. The preview* params only exist so screenshot tests
 *  can render the not-yet-loaded, mid-drag, mid-spin and parked states. */
@Composable
internal fun DiscoverWheel(
    loadPool: suspend () -> List<HGSeries>,
    loadFreshBatch: (suspend (Set<String>) -> List<HGSeries>)? = null,
    contentReady: Boolean = true,
    poolKey: String,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
    initialPool: List<HGSeries> = emptyList(),
    wheelState: DiscoverWheelState? = null,
    previewLandedIndex: Int? = null,
    previewRotationDegrees: Float? = null,
    previewSpinning: Boolean = false,
    previewInitialIndex: Int? = null,
) {
    val c = IdjThemeColors
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    val state = wheelState ?: remember(poolKey) {
        DiscoverWheelState(previewRotationDegrees ?: 0f).apply {
            pool = initialPool
            if (previewLandedIndex != null) landedIndex = previewLandedIndex
            lastIndex = previewLandedIndex ?: previewInitialIndex ?: -1
        }
    }

    fun initialIndexFor(size: Int): Int? {
        if (previewLandedIndex != null) return previewLandedIndex
        if (previewInitialIndex != null) return previewInitialIndex
        if (previewRotationDegrees != null) return null
        val readyIdx = wheelReadyCoverIndices(state.pool, state.readyCovers)
        return if (readyIdx.isNotEmpty()) wheelPickIndexFrom(readyIdx) else wheelPickIndex(size, -1)
    }

    suspend fun landOnRandomInitial(size: Int) {
        val idx = initialIndexFor(size) ?: return
        state.lastIndex = idx
        if (previewRotationDegrees == null) state.rotation.snapTo(wheelRotationForIndex(idx, size))
    }

    LaunchedEffect(poolKey) {
        if (!wheelShouldInitialize(state.startedKey, poolKey)) {
            // Returning from detail / another tab: same batch, same film,
            // no re-random, no refetch. A spin interrupted by leaving the
            // page simply stops counting as spinning.
            state.spinning = false; state.job = null; state.settleJob?.cancel(); state.settleJob = null
            return@LaunchedEffect
        }
        state.startedKey = poolKey
        state.message = null
        if (previewRotationDegrees != null) {
            // Screenshot mid-drag/mid-spin states are fully parameterised.
            if (state.pool.isEmpty()) state.pool = initialPool
            state.loading = false
            state.loadedKey = poolKey
            return@LaunchedEffect
        }
        var seed = DiscoverWheelPreload.cached(poolKey)
            ?: if (poolKey.endsWith("|")) DiscoverWheelPreload.fallback() else null
            ?: initialPool.takeIf { it.isNotEmpty() }
        if (seed == null && initialPool.isEmpty()) {
            // Entering before the app-start warm-up finished: join it rather
            // than fetching again and showing a not-yet-loaded cover.
            state.loading = true
            DiscoverWheelPreload.awaitWarm()
            seed = DiscoverWheelPreload.cached(poolKey)
                ?: if (poolKey.endsWith("|")) DiscoverWheelPreload.fallback() else null
        }
        if (seed != null) {
            val warmedReady = DiscoverWheelPreload.readyCovers()
            if (warmedReady.isNotEmpty()) {
                state.readyCovers = state.readyCovers + warmedReady.intersect(seed.map { it.cover }.toSet())
            }
            state.pool = seed
            state.loading = false
            state.loadedKey = poolKey
            landOnRandomInitial(seed.size)
            // Finish any covers the warm-up did not confirm (e.g. a seed
            // supplied by previews / a pool fetched before this ready
            // tracking existed); the initial pick above already sits on a
            // confirmed cover whenever one exists.
            val more = preloadWheelCovers(context, seed)
            if (more.isNotEmpty()) state.readyCovers = state.readyCovers + more
        } else {
            state.loading = true
            try {
                val fetched = loadPool()
                if (fetched.isNotEmpty()) {
                    // Await the executes before the pool is shown: the first
                    // frame goes up with the selected cover already in cache.
                    state.readyCovers = preloadWheelCovers(context, fetched)
                }
                state.pool = fetched
                state.loadedKey = poolKey
                if (fetched.isNotEmpty()) landOnRandomInitial(fetched.size)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { state.message = "转盘加载失败，检查网络后重试"; state.loadedKey = poolKey }
            state.loading = false
        }
    }

    fun settleWheel() {
        if (state.pool.isEmpty()) return
        state.settleJob?.cancel()
        state.settleJob = scope.launch {
            val targetRot = wheelNearestRotation(state.rotation.value, state.pool.size)
            state.rotation.animateTo(targetRot, tween(durationMillis = 240, easing = FastOutSlowInEasing))
            val idx = wheelIndexForRotation(state.rotation.value, state.pool.size).coerceAtLeast(0)
            state.lastIndex = idx; state.landedIndex = idx
            val landedCover = state.pool.getOrNull(idx)?.let { wheelDisplayCover(state.pool, it) }.orEmpty()
            if (landedCover.isNotBlank() && landedCover !in state.readyCovers &&
                preloadWheelCover(context, landedCover)
            ) {
                state.readyCovers = state.readyCovers + landedCover
            }
        }
    }

    fun draw() {
        if (state.spinning) { state.job?.cancel(); state.job = null; state.spinning = false; return }
        state.job = scope.launch {
            state.spinning = true; state.landedIndex = -1; state.message = null
            try {
                var p = state.pool
                if (p.isEmpty()) {
                    state.loading = true
                    p = loadPool()
                    if (p.isNotEmpty()) state.readyCovers = preloadWheelCovers(context, p)
                    state.pool = p; state.loading = false; state.loadedKey = poolKey
                    if (p.isNotEmpty()) landOnRandomInitial(p.size)
                }
                if (p.isEmpty()) {
                    state.message = "这个片源暂无影片，换个筛选再试"
                    state.spinning = false
                    return@launch
                }
                val prevSeriesId = p.getOrNull(state.lastIndex)?.seriesId
                    ?: p.getOrNull(wheelIndexForRotation(state.rotation.value, p.size).coerceAtLeast(0))?.seriesId
                // 换一批 transition: keep the wheel turning on the current
                // batch while a genuinely new batch is sampled across the
                // catalogue (excluding the previous batch; reshuffle only
                // as a fallback). The target pick + its cover confirmation
                // also happen while the wait-spin is still running, so the
                // disc never freezes waiting. Only then is the old batch
                // replaced and the disc eased to an exact landing, with a
                // short pause at rest.
                val excludeIds = p.map { it.seriesId }.toSet()
                val loader: suspend (Set<String>) -> List<HGSeries> =
                    loadFreshBatch ?: { loadPool() }
                val picked = coroutineScope {
                    val sampleAsync = async {
                        try {
                            loader(excludeIds)
                        } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyList() }
                    }
                    val waitSpinJob = launch {
                        while (!sampleAsync.isCompleted) {
                            state.rotation.animateTo(
                                state.rotation.value + 360f,
                                tween(durationMillis = WHEEL_WAIT_SPIN_MS_PER_TURN, easing = LinearEasing),
                            )
                        }
                    }
                    var resultPool: List<HGSeries> = p
                    var resultTarget = 0
                    try {
                        val sampled = sampleAsync.await()
                        val newPool = sampled.ifEmpty { wheelShuffledBatch(p) }
                        resultPool = newPool
                        if (sampled.isNotEmpty()) {
                            scope.launch {
                                val more = preloadWheelCovers(context, newPool)
                                if (more.isNotEmpty()) state.readyCovers = state.readyCovers + more
                            }
                        }
                        var target = wheelPickIndex(newPool.size, -1)
                        var guard = 0
                        while (newPool.size > 1 && newPool.getOrNull(target)?.seriesId == prevSeriesId && guard < 8) {
                            target = wheelPickIndex(newPool.size, -1); guard++
                        }
                        if (newPool.size > 1 && newPool.getOrNull(target)?.seriesId == prevSeriesId) {
                            target = newPool.indexOfFirst { it.seriesId != prevSeriesId }.coerceAtLeast(0)
                        }
                        resultTarget = target
                        val targetCover = newPool.getOrNull(target)?.let { wheelDisplayCover(newPool, it) }.orEmpty()
                        if (targetCover.isNotBlank() && targetCover !in state.readyCovers &&
                            preloadWheelCover(context, targetCover)
                        ) {
                            state.readyCovers = state.readyCovers + targetCover
                        }
                    } finally {
                        waitSpinJob.cancel()
                        waitSpinJob.join()
                    }
                    resultPool to resultTarget
                }
                val (newPool, target) = picked
                state.pool = newPool; p = newPool
                val total = wheelSettleTotalDegrees(state.rotation.value, target, p.size, extraLoops = 1)
                state.rotation.animateTo(
                    state.rotation.value + total,
                    tween(durationMillis = WHEEL_SETTLE_DURATION_MS, easing = CubicBezierEasing(0.12f, 0.0f, 0.15f, 1.0f)),
                )
                state.lastIndex = target; state.landedIndex = target
                delay(WHEEL_SETTLE_PAUSE_MS)
            } catch (e: CancellationException) { state.spinning = false; throw e }
            catch (e: Exception) { state.message = "换一批失败，检查网络后重试" }
            state.spinning = false
        }
    }

    val poolSize = state.pool.size
    val displayIndex = wheelIndexForRotation(state.rotation.value, poolSize)
    val displayItem = state.pool.getOrNull(displayIndex.coerceAtLeast(0))
    val coverItem = displayItem?.let { wheelCoverSeries(state.pool, it) }
    val landedItem = if (state.landedIndex >= 0) state.pool.getOrNull(state.landedIndex) else null
    val isSpinning = state.spinning || previewSpinning
    val shownItem = landedItem ?: displayItem
    val tapItem = displayItem?.takeIf { !isSpinning && !state.loading }
    Column(
        modifier.fillMaxWidth().dsCard(SettingsListTokens.cardCorner).padding(14.dp),
    ) {
        if (!contentReady) {
            // Synchronous skeleton: the wheel block stays a skeleton until
            // the grid/filter first screen is ready too, then both reveal
            // together (the load effects above still run while hidden).
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Column(Modifier.weight(1f)) {
                    SkeletonBlock(Modifier.width(44.dp).height(12.dp), 4.dp)
                    SkeletonBlock(Modifier.padding(top = 8.dp).fillMaxWidth(0.85f).height(20.dp), 6.dp)
                    SkeletonBlock(Modifier.padding(top = 6.dp).fillMaxWidth(0.6f).height(20.dp), 6.dp)
                    SkeletonBlock(Modifier.padding(top = 8.dp).width(90.dp).height(12.dp), 4.dp)
                    SkeletonBlock(Modifier.padding(top = 14.dp).width(112.dp).height(44.dp), 22.dp)
                }
                Box(Modifier.size(176.dp).clip(CircleShape).background(c.glass).shimmer())
            }
        } else {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(Modifier.weight(1f)) {
                Text(
                    if (poolSize > 0) "%02d—%02d".format(displayIndex + 1, poolSize) else "—",
                    color = c.tertiary, fontSize = 12.sp,
                )
                Text(
                    when {
                        shownItem != null -> shownItem.title
                        state.loading -> "正在准备转盘…"
                        else -> "按当前筛选换一批好剧"
                    },
                    color = c.text, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 6.dp),
                )
                val meta = shownItem?.let { wheelMetaLine(it) }.orEmpty()
                if (meta.isNotEmpty()) {
                    Text(meta, color = c.secondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                }
                if (state.message != null) Text(state.message!!, color = c.secondary, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                GlassButton(
                    // Label and size never change while busy: only the
                    // shuffle icon swaps for a spinner and the button dims,
                    // so tapping 换一批 cannot suddenly grow it taller or
                    // wrap it onto two lines while the disc keeps turning.
                    "换一批",
                    Modifier.padding(top = 14.dp).height(42.dp).testTag("discover.wheel.draw"),
                    tone = ButtonTone.Primary,
                    size = ButtonSize.Regular,
                    icon = Icons.Rounded.Shuffle,
                    enabled = !state.loading && !isSpinning,
                    loading = isSpinning || (state.loading && state.pool.isEmpty()),
                ) { draw() }
            }
            Box(
                Modifier.size(176.dp).testTag("discover.wheel.disc")
                    .pointerInput(poolKey, poolSize) {
                        if (poolSize <= 1) return@pointerInput
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            val center = Offset(size.width / 2f, size.height / 2f)
                            var lastPos = down.position
                            var totalDelta = 0f
                            var claimed = false
                            var startRot = state.rotation.value
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) {
                                    if (claimed) { change.consume(); settleWheel() }
                                    break
                                }
                                totalDelta += wheelAngleDeltaDegrees(lastPos, change.position, center)
                                lastPos = change.position
                                if (!claimed && kotlin.math.abs(totalDelta) >= 3f) {
                                    claimed = true
                                    state.job?.cancel(); state.job = null
                                    state.settleJob?.cancel(); state.settleJob = null
                                    state.spinning = false; state.landedIndex = -1
                                    startRot = state.rotation.value
                                }
                                if (claimed) {
                                    val nextRotation = wheelDragRotationForAngle(startRot, totalDelta)
                                    scope.launch { state.rotation.snapTo(nextRotation) }
                                    change.consume()
                                }
                            }
                        }
                    },
            ) {
                // Dial face (bezel, soft tick track and the red clockwise
                // arc) is a generated image asset; the rotating ticks are
                // drawn here because they must stay pool-aligned (a film
                // tick parked exactly under the pointer for every pool
                // size) — thin, muted and short inside the image's track.
                // The static top pointer is drawn separately below on the
                // same centre/radius spec, so its head is dead centre on
                // the top tick by construction.
                Image(
                    painterResource(app.iduanju.R.drawable.wheel_dial_overlay),
                    contentDescription = null,
                    Modifier.fillMaxSize(),
                    contentScale = ContentScale.FillBounds,
                )
                Canvas(Modifier.fillMaxSize().graphicsLayer { rotationZ = state.rotation.value }) {
                    val discCenter = Offset(this.size.width / 2f, this.size.height / 2f)
                    val radius = this.size.minDimension / 2f
                    val tickCount = wheelTickCount(poolSize)
                    val subdiv = if (poolSize > 0) tickCount / poolSize else 1
                    for (i in 0 until tickCount) {
                        val isFilmTick = poolSize > 0 && i % subdiv == 0
                        val a = Math.toRadians(-90.0 + i * 360.0 / tickCount)
                        val inner = radius * (if (isFilmTick) WHEEL_FILM_TICK_INNER_FRACTION else WHEEL_MINOR_TICK_INNER_FRACTION)
                        drawLine(
                            color = c.text.copy(alpha = if (isFilmTick) 0.52f else 0.24f),
                            start = discCenter + Offset(cos(a).toFloat() * inner, sin(a).toFloat() * inner),
                            end = discCenter + Offset(cos(a).toFloat() * radius * WHEEL_TICK_OUTER_FRACTION, sin(a).toFloat() * radius * WHEEL_TICK_OUTER_FRACTION),
                            strokeWidth = (if (isFilmTick) 1.9f else 1.1f).dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                    }
                    drawCircle(
                        color = c.text.copy(alpha = 0.12f), radius = radius * 0.798f, center = discCenter,
                        style = Stroke(width = 1.5.dp.toPx()),
                    )
                }
                // Static top pointer, drawn after (above) the rotating
                // ticks on the same disc-centre/radius spec: its tip sits
                // exactly on the vertical centre line at the outer end of
                // the top tick, so a parked disc always points its selected
                // tick straight at the pointer head, dead centre.
                Canvas(Modifier.fillMaxSize()) {
                    val tip = wheelPointerTip(size)
                    val discRadius = size.minDimension / 2f
                    val baseY = size.height / 2f - discRadius * WHEEL_POINTER_BASE_FRACTION
                    val halfWidth = discRadius * 0.046f
                    val path = Path().apply {
                        moveTo(tip.x, tip.y)
                        lineTo(tip.x + halfWidth, baseY)
                        lineTo(tip.x - halfWidth, baseY)
                        close()
                    }
                    drawPath(path, c.text)
                }
                Box(
                    Modifier.align(Alignment.Center).size(134.dp).testTag("discover.wheel.cover")
                        .then(
                            if (tapItem != null) Modifier.pressClick(0.97f, label = tapItem.title) {
                                app.iduanju.data.Catalog.rememberPreview(tapItem.seriesId, tapItem.title, tapItem.cover)
                                onOpen(tapItem.seriesId)
                            } else Modifier,
                        ),
                ) {
                    if (displayItem != null && coverItem != null) {
                        Crossfade(targetState = coverItem.seriesId, animationSpec = tween(220), label = "wheelCover") { sid ->
                            val poolItem = state.pool.firstOrNull { it.seriesId == sid } ?: coverItem
                            val coverReq = remember(poolItem.cover) { wheelCoverRequest(context, poolItem.cover) }
                            AsyncImage(
                                coverReq, null,
                                Modifier.fillMaxSize().clip(CircleShape).background(c.glass),
                                contentScale = ContentScale.Crop,
                            )
                        }
                        if (state.landedIndex >= 0) {
                            Box(Modifier.matchParentSize().clip(CircleShape).border(3.dp, c.accent, CircleShape))
                        }
                    } else {
                        Box(Modifier.fillMaxSize().clip(CircleShape).background(c.glass), contentAlignment = Alignment.Center) {
                            if (state.loading) GlassSpinner(size = 22.dp)
                            else Text("暂无影片", color = c.secondary, fontSize = 12.sp)
                        }
                    }
                }
                // Static watch-glass layer (topmost, never rotates): a soft
                // diagonal sheen in the upper-left, a bright chamfer arc
                // catching the bezel edge and a faint shade arc on the
                // lower-right, all on the same centre/radius spec as the
                // ticks and pointer. Alphas stay low and no overall tint
                // is drawn over the disc, so the cover, ticks, pointer and
                // red arc underneath stay clear and readable. The bezel
                // arcs leave a gap at the top centre so nothing crosses
                // the pointer head.
                Canvas(Modifier.fillMaxSize()) {
                    val glassCenter = Offset(size.width / 2f, size.height / 2f)
                    val glassRadius = size.minDimension / 2f
                    // Broad soft sheen blob, upper-left (fades before the
                    // pointer at the top centre).
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Color.White.copy(alpha = 0.16f), Color.White.copy(alpha = 0f)),
                            center = glassCenter + Offset(-glassRadius * 0.38f, -glassRadius * 0.38f),
                            radius = glassRadius * 0.62f,
                        ),
                        center = glassCenter,
                        radius = glassRadius,
                    )
                    // Diagonal glass streak toward the centre, layered
                    // wide-to-narrow so its edges stay soft; it stops well
                    // short of the centre and never reaches the pointer.
                    val streakStart = glassCenter + Offset(-glassRadius * 0.66f, -glassRadius * 0.66f)
                    val streakEnd = glassCenter + Offset(-glassRadius * 0.22f, -glassRadius * 0.22f)
                    listOf(glassRadius * 0.20f to 0.05f, glassRadius * 0.13f to 0.08f, glassRadius * 0.06f to 0.11f).forEach { (strokeW, alpha) ->
                        drawLine(Color.White.copy(alpha = alpha), streakStart, streakEnd, strokeWidth = strokeW, cap = StrokeCap.Round)
                    }
                    // Chamfer ring catching the light, with a gap at the
                    // top centre (260..280 degrees) around the pointer.
                    val chamferStyle = Stroke(width = 1.5.dp.toPx())
                    drawArc(
                        color = Color.White.copy(alpha = 0.16f), startAngle = 180f, sweepAngle = 80f, useCenter = false,
                        topLeft = glassCenter - Offset(glassRadius * 0.972f, glassRadius * 0.972f),
                        size = Size(glassRadius * 0.972f * 2f, glassRadius * 0.972f * 2f),
                        style = chamferStyle,
                    )
                    drawArc(
                        color = Color.White.copy(alpha = 0.16f), startAngle = 280f, sweepAngle = 260f, useCenter = false,
                        topLeft = glassCenter - Offset(glassRadius * 0.972f, glassRadius * 0.972f),
                        size = Size(glassRadius * 0.972f * 2f, glassRadius * 0.972f * 2f),
                        style = chamferStyle,
                    )
                    // Bright bezel edge highlight along the top (same gap
                    // at the pointer), and a faint shade arc low-right for
                    // rim depth.
                    val bezelStyle = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Round)
                    drawArc(
                        color = Color.White.copy(alpha = 0.5f), startAngle = 180f, sweepAngle = 80f, useCenter = false,
                        topLeft = glassCenter - Offset(glassRadius * 0.985f, glassRadius * 0.985f),
                        size = Size(glassRadius * 0.985f * 2f, glassRadius * 0.985f * 2f),
                        style = bezelStyle,
                    )
                    drawArc(
                        color = Color.White.copy(alpha = 0.5f), startAngle = 280f, sweepAngle = 70f, useCenter = false,
                        topLeft = glassCenter - Offset(glassRadius * 0.985f, glassRadius * 0.985f),
                        size = Size(glassRadius * 0.985f * 2f, glassRadius * 0.985f * 2f),
                        style = bezelStyle,
                    )
                    drawArc(
                        color = Color.Black.copy(alpha = 0.14f), startAngle = 20f, sweepAngle = 110f, useCenter = false,
                        topLeft = glassCenter - Offset(glassRadius * 0.985f, glassRadius * 0.985f),
                        size = Size(glassRadius * 0.985f * 2f, glassRadius * 0.985f * 2f),
                        style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round),
                    )
                    // Soft inner shadow just outside the centre cover, so
                    // the glass sits over a recessed dial centre.
                    drawCircle(
                        color = Color.Black.copy(alpha = 0.10f),
                        radius = glassRadius * 0.782f,
                        center = glassCenter,
                        style = Stroke(width = 2.dp.toPx()),
                    )
                }
            }
        }
        }
    }
}

@Composable
private fun FilterPanel(p: HGPanel, selected: Map<String, String>, picks: List<Pair<String, String>>, onSelect: (HGFilterRow, String) -> Unit,
                        onRemove: (String) -> Unit, onReset: () -> Unit) {
    val c = IdjThemeColors
    Column(Modifier.fillMaxWidth().dsCard(SettingsListTokens.cardCorner).padding(start = 14.dp, top = 14.dp)) {
        p.rows.firstOrNull { it.type == "genre" }?.let { row ->
            val opts = listOf(HGFilterOption("", "全部")) + row.items
            SegmentedTabs(opts, opts.firstOrNull { it.id == (selected["genre"] ?: "") } ?: opts[0], { it.name }, { onSelect(row, it.id) },
                Modifier.padding(end = 14.dp, bottom = 8.dp))
        }
        p.rows.filter { it.type != "genre" }.forEach { row ->
            val opts = listOf(HGFilterOption("", "全部")) + row.items
            val cur = opts.firstOrNull { it.id == (selected[row.type] ?: "") } ?: opts[0]
            val useDropdown = row.type == "year" || row.name.contains("年份") || row.name.contains("年代")
            Row(Modifier.heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(row.name, color = c.tertiary, fontSize = 13.sp, maxLines = 1, modifier = Modifier.widthIn(min = 36.dp).padding(end = 6.dp))
                if (useDropdown) {
                    var open by remember(row.type) { mutableStateOf(false) }
                    val isAll = cur.id.isEmpty()
                    Box {
                        Row(
                            Modifier.heightIn(min = 32.dp).clip(CircleShape)
                                .background(if (isAll) c.glass else c.accent)
                                .pressClick(label = "选择${row.name}") { open = true }
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Text(if (isAll) "全部${row.name}" else cur.name, color = if (isAll) c.text else c.onAccent, fontSize = 13.sp, fontWeight = if (isAll) FontWeight.Medium else FontWeight.SemiBold)
                            Icon(Icons.Rounded.KeyboardArrowDown, null, Modifier.size(16.dp), tint = if (isAll) c.secondary else c.onAccent)
                        }
                        androidx.compose.material3.DropdownMenu(
                            expanded = open,
                            onDismissRequest = { open = false },
                            modifier = Modifier.heightIn(max = 360.dp),
                        ) {
                            opts.forEach { opt ->
                                val label = if (opt.id.isEmpty()) "全部${row.name}" else opt.name
                                androidx.compose.material3.DropdownMenuItem(
                                    text = { Text(label, color = if (opt.id == cur.id) c.accent else c.text, fontWeight = if (opt.id == cur.id) FontWeight.SemiBold else FontWeight.Normal) },
                                    onClick = { open = false; onSelect(row, opt.id) },
                                )
                            }
                        }
                    }
                    if (!isAll) {
                        Box(Modifier.padding(start = 4.dp).size(28.dp).clip(CircleShape).pressClick(label = "清除${row.name}") { onSelect(row, "") }, contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Close, null, Modifier.size(14.dp), tint = c.tertiary)
                        }
                    }
                } else {
                    ChipRow(opts, cur, { it.name }, { onSelect(row, it.id) },
                        neutral = { it.id.isEmpty() }, start = 0.dp)
                }
            }
        }
        Hairline(Modifier.padding(top = 6.dp))
        Row(Modifier.heightIn(min = 48.dp).padding(end = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Text("已选", color = c.tertiary, fontSize = 13.sp)
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                if (picks.isEmpty()) Text("全部剧集", color = c.tertiary, fontSize = 13.sp)
                picks.forEach { (t, name) ->
                    Row(Modifier.heightIn(min = 28.dp).clip(CircleShape).background(c.accentSoft).testTag("filter.pick.$name").pressClick(label = "移除 $name") { onRemove(t) }
                        .padding(start = 9.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(name, color = c.accent, fontSize = 12.sp)
                        Icon(Icons.Rounded.Close, null, Modifier.size(10.dp), tint = c.accent)
                    }
                }
            }
            Row(Modifier.graphicsLayer { alpha = if (picks.isEmpty()) 0.4f else 1f }.testTag("filter.reset").pressClick(enabled = picks.isNotEmpty(), label = "重置", onClick = onReset)
                .heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(Icons.Rounded.Refresh, null, Modifier.size(14.dp), tint = c.accent)
                Text("重置", color = c.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun StickyStrip(names: List<String>, backdrop: GlassBackdropState, onExpand: () -> Unit) {
    val c = IdjThemeColors
    Row(Modifier.fillMaxWidth().glassSurface(RoundedCornerShape(23.dp), backdrop = backdrop, shadowRadius = 15.dp).pointerInput(Unit) {}.heightIn(min = 46.dp).padding(start = 14.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Rounded.FilterList, null, Modifier.size(17.dp), tint = c.accent)
        Text(if (names.isEmpty()) "全部剧集" else names.joinToString(" · "), Modifier.weight(1f, fill = false), color = c.text, fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (names.isNotEmpty()) Box(Modifier.defaultMinSize(18.dp, 18.dp).clip(CircleShape).background(c.accent).padding(horizontal = 5.dp), contentAlignment = Alignment.Center) {
            Text("${names.size}", color = c.onAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.weight(1f))
        Row(Modifier.heightIn(min = 32.dp).clip(CircleShape).background(c.glass).testTag("filter.expand").pressClick(label = "展开筛选", onClick = onExpand).padding(start = 12.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text("展开", color = c.secondary, fontSize = 13.sp)
            Icon(Icons.Rounded.KeyboardArrowDown, null, Modifier.size(16.dp), tint = c.secondary)
        }
    }
}

/** Grid / shelf cell (`.cell`): poster + 14 sp title + 12 sp subtitle. */
@Composable
internal fun PosterCell(s: HGSeries, rank: Int?, subtitle: String? = null, onOpen: (String) -> Unit, modifier: Modifier = Modifier) {
    val c = IdjThemeColors
    Column(modifier.pressClick(0.97f, label = s.title) {
        app.iduanju.data.Catalog.rememberPreview(s.seriesId, s.title, s.cover)
        onOpen(s.seriesId)
    }) {
        PosterArt(s.cover, Modifier.fillMaxWidth().aspectRatio(3f / 4f), rank = rank, rankLabel = rank?.let { rankTwoDigitLabel(it) }, badge = HomeFmt.progress(s)?.let { DS.spaced(it) })
        Text(s.title, color = c.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 7.dp))
        val sub = subtitle ?: if (s.playCount > 0) DS.count(s.playCount) + "热度" else HomeFmt.meta(s)
        if (sub.isNotEmpty()) Text(sub, color = c.secondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
    }
}

/** Ranked row from #4 (`.rrow`): numeral · 62×84 poster · title, tags, episodes + heat. */
@Composable
internal fun RankRow(s: HGSeries, rank: Int, onOpen: (String) -> Unit) {
    val c = IdjThemeColors
    Row(Modifier.fillMaxWidth().pressClick(0.98f, label = s.title) {
        app.iduanju.data.Catalog.rememberPreview(s.seriesId, s.title, s.cover)
        onOpen(s.seriesId)
    }.padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.width(if (rank in 1..24) 30.dp else 26.dp), contentAlignment = Alignment.Center) { RankNumeral(rank, size = if (rank in 1..24) 18 else 20, twoDigit = rank in 1..24) }
        Box(Modifier.size(62.dp, 84.dp).clip(RoundedCornerShape(9.dp)).background(c.glass)) {
            AsyncImage(s.cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Column(Modifier.weight(1f)) {
            Text(s.title, color = c.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val tags = (s.tags + if (s.isNew) listOf("新剧") else emptyList()).take(3)
            if (tags.isNotEmpty()) Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) { tags.forEach { DSTag(it) } }
            Row(Modifier.padding(top = 7.dp), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                HomeFmt.progress(s)?.let { Text(DS.spaced(it), color = c.secondary, fontSize = 12.sp) }
                if (s.playCount > 0) {
                    Icon(Icons.Rounded.LocalFireDepartment, null, Modifier.size(12.dp), tint = c.accentWarm)
                    Text(DS.count(s.playCount), color = c.accentWarm, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

/** Board grids (BoardScreen) use the same redesigned cell. */
@Composable
internal fun NumberedPosterCell(s: HGSeries, rank: Int?, onOpen: (String) -> Unit) = PosterCell(s, rank, null, onOpen, Modifier.padding(bottom = 16.dp))


class CategoryState : androidx.lifecycle.ViewModel() {
    val scope get() = viewModelScope
    val filterMode = mutableStateOf(!(app.iduanju.BuildConfig.DEBUG && app.iduanju.ui.UiEvidence.page == "rank"))
    val filterPanelOpen = mutableStateOf(false)
    val rankPluginId = mutableStateOf("")
    val filterPluginId = mutableStateOf("")
    var rankPluginManual = false
    var filterPluginManual = false
    val selectedGroup = mutableStateOf("")
    val selectedCatId = mutableStateOf("")
    val rankCats = androidx.compose.runtime.mutableStateListOf<app.iduanju.core.cms.CMSCategory>()
    val panel = mutableStateOf<HGPanel?>(null)
    val panelErr = mutableStateOf<String?>(null)
    val selected = androidx.compose.runtime.mutableStateMapOf<String, String>()
    val names = androidx.compose.runtime.mutableStateMapOf<String, String>()
    val items = androidx.compose.runtime.mutableStateListOf<HGSeries>()
    val nextOffset = androidx.compose.runtime.mutableIntStateOf(0)
    val session = mutableStateOf<String?>(null)
    val hasMore = mutableStateOf(false)
    val loading = mutableStateOf(false)
    val err = mutableStateOf<String?>(null)
    val gen = androidx.compose.runtime.mutableIntStateOf(0)
    val panelGen = androidx.compose.runtime.mutableIntStateOf(0)
    var loadedKey: String? = null
    val grid = androidx.compose.foundation.lazy.grid.LazyGridState()
    val wheelState = DiscoverWheelState()
}
