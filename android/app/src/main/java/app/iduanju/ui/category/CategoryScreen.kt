package app.iduanju.ui.category

import androidx.compose.foundation.background
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.iduanju.IdjApp
import app.iduanju.core.hongguo.HGPanel
import app.iduanju.core.hongguo.HGRankGenre
import app.iduanju.core.hongguo.HGRankSub
import app.iduanju.core.hongguo.HGSeries
import app.iduanju.ui.home.HomeFmt
import app.iduanju.ui.home.rootBottomInset
import app.iduanju.ui.profile.SettingsListTokens
import app.iduanju.ui.theme.IdjThemeColors
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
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
    val activeRankPlugin = rankPlugins.firstOrNull { it.id == selectedRankPluginId } ?: rankPlugins.firstOrNull()
    val activeFilterPlugin = filterPlugins.firstOrNull { it.id == selectedFilterPluginId } ?: filterPlugins.firstOrNull()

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
                                            if (filterMode) selectedFilterPluginId = p.id else { selectedRankPluginId = p.id; rankCats.clear() }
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
                                poolKey = wheelPid.orEmpty() + "|" + wheelIds.joinToString(","),
                                onOpen = onOpenDetail,
                            )
                        }
                    }
                    item("allfilmtitle", full, "allfilmtitle") {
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
                    if (filterPanelOpen) item("panel", full, "panel") {

                        Column(Modifier.padding(top = 22.dp, bottom = 16.dp)) {
                            val p = panel
                            when {
                                p != null -> FilterPanel(p, selected, picks, ::selectOption, onRemove = { t -> p.rows.firstOrNull { it.type == t }?.let { selectOption(it, "") } }, onReset = ::resetAll)
                                panelErr != null -> ErrorState("加载失败", note = panelErr) { scope.launch { loadPanel(); if (panel != null) load(true) } }
                                else -> SkeletonBlock(Modifier.fillMaxWidth().height(230.dp), 20.dp)
                            }
                        }
                    }
                    items(count, key = { items[it].seriesId }, contentType = { "poster" }) { i ->
                        val s = items[i]
                        PosterCell(s, null, s.tags.take(2).joinToString(" · ").ifEmpty { null }, onOpenDetail, Modifier.padding(bottom = 16.dp))
                    }
                    if (count == 0 && loading) items(cols * 2, key = { "skeleton$it" }, contentType = { "skeleton" }) { PosterSkeleton(Modifier.padding(bottom = 16.dp)) }
                }
            }
            item("footer", full, "footer") {
                Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                    when {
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

/** 抽一部真圆盘转盘: entering the find page independently fetches the pool
 *  for the current plugin + current filter (filteredList, never disturbing
 *  the grid paging state), so a selected cover and title are already shown
 *  before any tap. Tapping 抽一部 spins the ticked disc clockwise with an
 *  ease-in-out (accelerate, then decelerate) through at least two loops and
 *  parks a random pick at the top pointer; the centre cover crossfades and
 *  the title/meta follow the tick at the pointer. Tapping the parked cover
 *  opens its detail. The preview* params only exist so screenshot tests can
 *  render the spinning and parked states the animation passes through. */
@Composable
internal fun DiscoverWheel(
    loadPool: suspend () -> List<HGSeries>,
    poolKey: String,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
    initialPool: List<HGSeries> = emptyList(),
    previewLandedIndex: Int? = null,
    previewRotationDegrees: Float? = null,
    previewSpinning: Boolean = false,
) {
    val c = IdjThemeColors
    val scope = rememberCoroutineScope()
    var pool by remember(poolKey) { mutableStateOf(initialPool) }
    var loading by remember(poolKey) { mutableStateOf(initialPool.isEmpty()) }
    var spinning by remember(poolKey) { mutableStateOf(false) }
    var landedIndex by remember(poolKey) { mutableStateOf(previewLandedIndex) }
    var message by remember(poolKey) { mutableStateOf<String?>(null) }
    var lastIndex by remember(poolKey) { mutableIntStateOf(previewLandedIndex ?: -1) }
    var job by remember(poolKey) { mutableStateOf<Job?>(null) }
    val rotation = remember(poolKey) { Animatable(previewRotationDegrees ?: 0f) }

    fun restingRotation(size: Int): Float =
        previewRotationDegrees ?: wheelRotationForIndex(previewLandedIndex ?: 0, size)

    DisposableEffect(poolKey) {
        onDispose { job?.cancel() }
    }
    LaunchedEffect(poolKey) {
        job?.cancel(); job = null; spinning = false; message = null
        if (pool.isNotEmpty()) {
            rotation.snapTo(restingRotation(pool.size))
            loading = false
        } else {
            loading = true
            try {
                val fetched = loadPool()
                pool = fetched
                if (fetched.isNotEmpty()) rotation.snapTo(restingRotation(fetched.size))
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { message = "转盘加载失败，检查网络后重试" }
            loading = false
        }
    }

    fun draw() {
        if (spinning) { job?.cancel(); job = null; spinning = false; return }
        job = scope.launch {
            spinning = true; landedIndex = null; message = null
            try {
                var p = pool
                if (p.isEmpty()) {
                    loading = true
                    p = loadPool(); pool = p; loading = false
                    if (p.isNotEmpty()) rotation.snapTo(restingRotation(p.size))
                }
                if (p.isEmpty()) {
                    message = "这个片源暂无可抽影片，换个筛选再试"
                    spinning = false
                    return@launch
                }
                val fromIndex = wheelIndexForRotation(rotation.value, p.size).coerceAtLeast(0)
                val target = wheelPickIndex(p.size, lastIndex)
                val total = wheelSpinTotalDegrees(p.size, fromIndex, target)
                rotation.animateTo(
                    rotation.value + total,
                    tween(durationMillis = WHEEL_SPIN_DURATION_MS, easing = CubicBezierEasing(0.85f, 0.0f, 0.15f, 1.0f)),
                )
                lastIndex = target; landedIndex = target
            } catch (e: CancellationException) { spinning = false; throw e }
            catch (e: Exception) { message = "抽取失败，检查网络后重试" }
            spinning = false
        }
    }

    val poolSize = pool.size
    val displayIndex = wheelIndexForRotation(rotation.value, poolSize)
    val displayItem = pool.getOrNull(displayIndex.coerceAtLeast(0))
    val landedItem = landedIndex?.let { pool.getOrNull(it) }
    val isSpinning = spinning || previewSpinning
    val shownItem = landedItem ?: displayItem
    Column(
        modifier.fillMaxWidth().dsCard(SettingsListTokens.cardCorner).padding(14.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(Modifier.weight(1f)) {
                Text(
                    if (poolSize > 0) "%02d—%02d".format(displayIndex + 1, poolSize) else "—",
                    color = c.tertiary, fontSize = 12.sp,
                )
                Text(
                    when {
                        shownItem != null -> shownItem.title
                        loading -> "正在准备转盘…"
                        else -> "按当前筛选随机抽一部"
                    },
                    color = c.text, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 6.dp),
                )
                val meta = shownItem?.let { wheelMetaLine(it) }.orEmpty()
                if (meta.isNotEmpty()) {
                    Text(meta, color = c.secondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                }
                if (message != null) Text(message!!, color = c.secondary, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                GlassButton(
                    when {
                        isSpinning -> "转动中…"
                        loading && pool.isEmpty() -> "准备中…"
                        landedIndex != null -> "再抽一部"
                        else -> "抽一部"
                    },
                    Modifier.padding(top = 14.dp).testTag("discover.wheel.draw"),
                    tone = ButtonTone.Primary,
                    size = ButtonSize.Regular,
                    icon = Icons.Rounded.Shuffle,
                    enabled = !loading && !isSpinning,
                ) { draw() }
            }
            Box(Modifier.size(168.dp).testTag("discover.wheel.disc")) {
                Canvas(Modifier.fillMaxSize().graphicsLayer { rotationZ = rotation.value }) {
                    val discCenter = Offset(this.size.width / 2f, this.size.height / 2f)
                    val radius = this.size.minDimension / 2f
                    drawCircle(color = c.card, radius = radius, center = discCenter)
                    drawCircle(color = c.secondary.copy(alpha = 0.35f), radius = radius, center = discCenter, style = Stroke(width = 2.dp.toPx()))
                    val tickCount = if (poolSize > 0) maxOf(poolSize, 24) else 24
                    for (i in 0 until tickCount) {
                        val a = Math.toRadians(-90.0 + i * 360.0 / tickCount)
                        val longTick = i % 5 == 0
                        val inner = if (longTick) radius * 0.82f else radius * 0.88f
                        drawLine(
                            color = c.secondary.copy(alpha = if (longTick) 0.9f else 0.55f),
                            start = discCenter + Offset(cos(a).toFloat() * inner, sin(a).toFloat() * inner),
                            end = discCenter + Offset(cos(a).toFloat() * radius * 0.97f, sin(a).toFloat() * radius * 0.97f),
                            strokeWidth = (if (longTick) 2.5f else 1.5f).dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                    }
                }
                Box(
                    Modifier.align(Alignment.Center).size(104.dp).testTag("discover.wheel.cover")
                        .then(
                            if (landedItem != null) Modifier.pressClick(0.97f, label = landedItem.title) {
                                app.iduanju.data.Catalog.rememberPreview(landedItem.seriesId, landedItem.title, landedItem.cover)
                                onOpen(landedItem.seriesId)
                            } else Modifier,
                        ),
                ) {
                    if (displayItem != null) {
                        Crossfade(targetState = displayItem.seriesId, animationSpec = tween(220), label = "wheelCover") { sid ->
                            val poolItem = pool.firstOrNull { it.seriesId == sid } ?: displayItem
                            PosterArt(poolItem.cover, Modifier.fillMaxSize().clip(CircleShape))
                        }
                        if (landedIndex != null) {
                            Box(Modifier.matchParentSize().clip(CircleShape).border(3.dp, c.accent, CircleShape))
                        }
                    } else {
                        Box(Modifier.fillMaxSize().clip(CircleShape).background(c.glass), contentAlignment = Alignment.Center) {
                            if (loading) GlassSpinner(size = 22.dp)
                            else Text("暂无影片", color = c.secondary, fontSize = 12.sp)
                        }
                    }
                }
                Canvas(Modifier.align(Alignment.TopCenter).size(18.dp)) {
                    val w = this.size.width
                    val h = this.size.height
                    val path = Path().apply {
                        moveTo(0f, 0f)
                        lineTo(w, 0f)
                        lineTo(w / 2f, h)
                        close()
                    }
                    drawPath(path, c.accent)
                }
                Canvas(Modifier.align(Alignment.TopEnd).offset(x = 6.dp, y = (-8).dp).size(58.dp)) {
                    val stroke = 5.dp.toPx()
                    val arcSize = Size(this.size.width - stroke, this.size.height - stroke)
                    val topLeft = Offset(stroke / 2f, stroke / 2f)
                    drawArc(
                        color = Color(0xFFE5484D), startAngle = -75f, sweepAngle = 68f, useCenter = false,
                        topLeft = topLeft, size = arcSize,
                        style = Stroke(width = stroke, cap = StrokeCap.Round),
                    )
                    val endA = Math.toRadians(-7.0)
                    val cx = topLeft.x + arcSize.width / 2f
                    val cy = topLeft.y + arcSize.height / 2f
                    val rad = arcSize.width / 2f
                    val ex = cx + cos(endA).toFloat() * rad
                    val ey = cy + sin(endA).toFloat() * rad
                    val tx = -sin(endA).toFloat()
                    val ty = cos(endA).toFloat()
                    val nx = cos(endA).toFloat()
                    val ny = sin(endA).toFloat()
                    val aw = 9.dp.toPx()
                    val ah = 7.dp.toPx()
                    val tip = Offset(ex + tx * aw, ey + ty * aw)
                    val b1 = Offset(ex - nx * ah, ey - ny * ah)
                    val b2 = Offset(ex + nx * ah - tx * 2.dp.toPx(), ey + ny * ah - ty * 2.dp.toPx())
                    val path = Path().apply {
                        moveTo(tip.x, tip.y)
                        lineTo(b1.x, b1.y)
                        lineTo(b2.x, b2.y)
                        close()
                    }
                    drawPath(path, Color(0xFFE5484D))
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
}
