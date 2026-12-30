package app.iduanju.ui.home

import app.iduanju.IdjApp
import androidx.compose.runtime.mutableStateMapOf
import app.iduanju.core.cms.CMSCategory
import app.iduanju.data.HomeFolder
import app.iduanju.plugin.PluginStore

/** 首页数据模型（原 HomeScreen.kt 中的页面列表、顶栏条目与插件子榜），手机端与电视端共用。 */

internal enum class HomePageKind(val label: String) {
    BUILTIN("内置"), CMS("采集站"), PLUGIN("插件"), FEATURE("功能");
    val isImported: Boolean get() = this == CMS || this == PLUGIN
}

/** One home page: a built-in source, a 采集站 or a plugin. [key] is stable across label / order changes. */
internal data class HomePageRef(
    val key: String,
    val rawLabel: String,
    val target: Any,
    val kind: HomePageKind,
) {
    val label: String get() = IdjApp.instance.settings.displayLabel(key, rawLabel)
    val canHideFromHome: Boolean get() = key != "empty-plugins"
}

internal sealed interface HomeTopEntry {
    val token: String
    data class Source(val page: HomePageRef) : HomeTopEntry {
        override val token: String get() = page.key
    }
    data class Folder(val folder: app.iduanju.data.HomeFolder, val members: List<HomePageRef>) : HomeTopEntry {
        override val token: String get() = "folder:" + folder.id
    }
}

internal fun homeTopBarEntries(allManageable: List<HomePageRef> = allManageableHomePages()): List<HomeTopEntry> {
    val settings = IdjApp.instance.settings
    val adultUnlocked = HomeAdultAccess.state.unlocked
    val byKey = allManageable.associateBy { it.key }
    val claimed = HashSet<String>()
    val lockedAdultKeys = settings.homeFolders.asSequence().filter { it.adult && !adultUnlocked }.flatMap { it.sourceKeys.asSequence() }.toSet()
    val validFolders = LinkedHashMap<String, Pair<app.iduanju.data.HomeFolder, List<HomePageRef>>>()

    for (f in settings.homeFolders) {
        val members = f.sourceKeys.mapNotNull { k ->
            val p = byKey[k]
            if (p != null && claimed.add(k)) p else null
        }
        if (f.adult && !adultUnlocked) continue
        if (members.isNotEmpty()) {
            validFolders[f.id] = f to members
        }
    }

    val rawTokens = ArrayList<String>()
    val seen = HashSet<String>()
    for (f in settings.homeFolders) {
        if (f.id in validFolders) {
            val tok = "folder:${f.id}"
            if (seen.add(tok)) rawTokens += tok
        }
    }
    for (p in allManageable) {
        if (p.key !in claimed && !settings.isHiddenOnHome(p.key)) {
            if (seen.add(p.key)) rawTokens += p.key
        }
    }

    val ordered = settings.orderedKeys(rawTokens)
    val out = ArrayList<HomeTopEntry>(ordered.size)
    for (tok in ordered) {
        if (tok.startsWith("folder:")) {
            val fid = tok.removePrefix("folder:")
            validFolders[fid]?.let { (f, m) -> out += HomeTopEntry.Folder(f, m) }
        } else {
            byKey[tok]?.let { out += HomeTopEntry.Source(it) }
        }
    }
    if (out.isEmpty()) {
        val safe = allManageable.firstOrNull { it.key !in lockedAdultKeys && !settings.isHiddenOnHome(it.key) }
            ?: HomePageRef(LOCKED_ADULT_HOME_PAGE_KEY, "内容已隐藏", "empty-plugins", HomePageKind.FEATURE)
        out += HomeTopEntry.Source(safe)
    }
    return out
}

internal data class HomeFolderSourceSelection(
    val selectedKeys: List<String>,
    val confirmedKeys: List<String>,
    val newlySelectedKeys: List<String>,
)

internal data class PendingHomeFolderMove(
    val sourceKeys: List<String>,
    val confirmedSourceKeys: List<String>,
    val movePlan: Map<String, Set<String>>,
)

internal fun pendingHomeFolderMove(
    folder: HomeFolder,
    movePlan: Map<String, Set<String>>,
): PendingHomeFolderMove = PendingHomeFolderMove(
    sourceKeys = folder.sourceKeys.toList(),
    confirmedSourceKeys = folder.confirmedSourceKeys.toList(),
    movePlan = movePlan.mapValues { (_, ownerIds) -> ownerIds.toSet() },
)

internal fun resolvePendingHomeFolderMove(
    currentDraft: HomeFolder,
    pending: PendingHomeFolderMove?,
    confirm: Boolean,
): Pair<HomeFolder, Map<String, Set<String>>>? {
    if (!confirm || pending == null) return null
    return currentDraft.copy(
        sourceKeys = pending.sourceKeys,
        confirmedSourceKeys = pending.confirmedSourceKeys,
    ) to pending.movePlan
}

internal fun initialHomeFolderSourceSelection(folder: HomeFolder?, seedKey: String?): HomeFolderSourceSelection {
    val selected = folder?.sourceKeys?.distinct() ?: seedKey?.let(::listOf).orEmpty()
    val confirmed = folder?.confirmedSourceKeys?.filter { it in selected }?.distinct()
        ?: seedKey?.let(::listOf).orEmpty()
    val newlySelected = if (folder == null) seedKey?.let(::listOf).orEmpty() else emptyList()
    return HomeFolderSourceSelection(selected, confirmed, newlySelected)
}

/** Re-selecting a candidate confirms its exact stable key; no aliasing or prefix migration occurs. */
internal fun toggleHomeFolderSourceSelection(state: HomeFolderSourceSelection, key: String): HomeFolderSourceSelection =
    if (key in state.selectedKeys) HomeFolderSourceSelection(
        state.selectedKeys - key, state.confirmedKeys - key, state.newlySelectedKeys - key,
    ) else HomeFolderSourceSelection(
        state.selectedKeys + key, (state.confirmedKeys + key).distinct(), (state.newlySelectedKeys + key).distinct(),
    )

internal fun removeUnmatchedHomeFolderSource(state: HomeFolderSourceSelection, key: String): HomeFolderSourceSelection =
    HomeFolderSourceSelection(state.selectedKeys - key, state.confirmedKeys - key, state.newlySelectedKeys - key)

/** 编辑文件夹的候选列表顺序：已选元素按文件夹内既有顺序排在最上面，未选元素保持片源原有顺序。 */
internal fun homeFolderCandidatesInDisplayOrder(
    candidates: List<HomePageRef>,
    selectedKeys: List<String>,
): List<HomePageRef> {
    val byKey = candidates.associateBy { it.key }
    val selected = selectedKeys.distinct().mapNotNull { byKey[it] }
    val selectedSet = selected.map { it.key }.toSet()
    return selected + candidates.filter { it.key !in selectedSet }
}

/** 在已选元素内部调序（offset=-1 上移 / +1 下移）；越界或未知 key 不变，不影响确认/新选标记。 */
internal fun moveHomeFolderSourceSelection(
    state: HomeFolderSourceSelection,
    key: String,
    offset: Int,
): HomeFolderSourceSelection {
    val index = state.selectedKeys.indexOf(key)
    if (index < 0 || state.selectedKeys.size < 2) return state
    val target = (index + offset).coerceIn(0, state.selectedKeys.lastIndex)
    if (target == index) return state
    val reordered = state.selectedKeys.toMutableList().apply { add(target, removeAt(index)) }
    return state.copy(selectedKeys = reordered)
}

/** 在已选元素内部按目标下标调序；下标钳制在已选范围内，不影响选中集合与确认/新选标记。 */
internal fun reorderHomeFolderSourceSelection(
    state: HomeFolderSourceSelection,
    key: String,
    targetIndex: Int,
): HomeFolderSourceSelection {
    val index = state.selectedKeys.indexOf(key)
    if (index < 0 || state.selectedKeys.size < 2) return state
    val target = targetIndex.coerceIn(0, state.selectedKeys.lastIndex)
    if (target == index) return state
    val reordered = state.selectedKeys.toMutableList().apply { add(target, removeAt(index)) }
    return state.copy(selectedKeys = reordered)
}

/** 把已选元素移到目标已选元素之后/之前（拖动与相邻已选行换位用）；不改变选中集合。 */
internal fun moveHomeFolderSourceSelectionToTarget(
    state: HomeFolderSourceSelection,
    key: String,
    targetKey: String,
    afterTarget: Boolean,
): HomeFolderSourceSelection {
    val index = state.selectedKeys.indexOf(key)
    val targetIndex = state.selectedKeys.indexOf(targetKey)
    if (index < 0 || targetIndex < 0 || index == targetIndex) return state
    val without = state.selectedKeys.toMutableList().apply { removeAt(index) }
    val insertAt = (without.indexOf(targetKey) + if (afterTarget) 1 else 0).coerceIn(0, without.size)
    without.add(insertAt, key)
    return if (without == state.selectedKeys) state else state.copy(selectedKeys = without)
}

/** 置顶：把已选元素移到已选顺序第一位；已在第一位或未知 key 不变。 */
internal fun pinHomeFolderSourceSelectionToTop(
    state: HomeFolderSourceSelection,
    key: String,
): HomeFolderSourceSelection = reorderHomeFolderSourceSelection(state, key, 0)

/** Folder picker includes the built-in source independently of any same-named plugin. */
internal fun homeFolderSourceCandidates(allManageable: List<HomePageRef> = allManageableHomePages()): List<HomePageRef> =
    if (allManageable.any { it.key == "huangguo" }) allManageable else allManageable +
        HomePageRef("huangguo", HomeSource.huangguo.label, HomeSource.huangguo, HomePageKind.BUILTIN)

/** All enabled sources/features eligible for Home, including folded ones, in user's persisted custom order. */
internal fun allManageableHomePages(): List<HomePageRef> {
    val app = IdjApp.instance
    val adult = app.cms.adultUnlocked
    fun built(s: HomeSource, kind: HomePageKind = HomePageKind.FEATURE) = HomePageRef(s.name, s.label, s, kind)
    val dynamicSources = buildList {
        app.plugins.visible(adult).filter { PluginStore.isPlayableVideoType(it.type) }
            .forEach { add(HomePageRef("plugin:" + it.id, it.name, it, HomePageKind.PLUGIN)) }
        if (app.settings.enableCMS) {
            app.cms.visibleSites.filterNot { it.origin.equals("TVBox", ignoreCase = true) || it.origin.startsWith("TVBox") }
                .forEach { add(HomePageRef("cms:" + it.key, it.name, it, HomePageKind.CMS)) }
        }
    }
    val raw = buildList {
        if (dynamicSources.isEmpty()) add(HomePageRef("empty-plugins", "发现", "empty-plugins", HomePageKind.FEATURE))
        else addAll(dynamicSources)
        if (app.settings.homeFolders.any { "huangguo" in it.sourceKeys }) add(built(HomeSource.huangguo, HomePageKind.BUILTIN))
        if (app.settings.showChannelsTab) add(built(HomeSource.channels, HomePageKind.FEATURE))
        if (app.settings.showMangaTab) add(built(HomeSource.manga, HomePageKind.FEATURE))
    }
    val byKey = raw.associateBy { it.key }
    return app.settings.orderedKeys(raw.map { it.key }).mapNotNull { byKey[it] }
}

internal fun homePages(): List<HomePageRef> {
    val settings = IdjApp.instance.settings
    val all = allManageableHomePages()
    val entries = homeTopBarEntries(all)
    val flat = buildList {
        for (e in entries) {
            when (e) {
                is HomeTopEntry.Source -> add(e.page)
                is HomeTopEntry.Folder -> {
                    if (!e.folder.locked || e.folder.id in settings.unlockedFolderIds) {
                        addAll(e.members)
                    }
                }
            }
        }
    }
    if (flat.isNotEmpty()) return flat
    val lockedAdultKeys = settings.homeFolders.asSequence().filter { it.adult && !HomeAdultAccess.state.unlocked }
        .flatMap { it.sourceKeys.asSequence() }.toSet()
    return listOf(all.firstOrNull { it.key !in lockedAdultKeys && !settings.isHiddenOnHome(it.key) }
        ?: HomePageRef(LOCKED_ADULT_HOME_PAGE_KEY, "内容已隐藏", "empty-plugins", HomePageKind.FEATURE))
}

/**
 * Cold-start restore target (boss 15:19): index of the last settled home page
 * in [pages]. [pages] already excludes hidden-on-home sources and locked or
 * locked-adult folder members (see [homePages]), so a saved key that is absent
 * (hidden, locked, adult locked, deleted) safely falls back to the first
 * visible page (index 0) and never resurrects a hidden page.
 * Missing/blank keys also start at 0.
 */
internal fun homeInitialPageIndex(pages: List<HomePageRef>, lastKey: String?): Int {
    if (pages.isEmpty() || lastKey.isNullOrBlank()) return 0
    val norm = app.iduanju.data.SettingsStore.normalizeHomeKey(lastKey)
    if (norm.isBlank()) return 0
    val idx = pages.indexOfFirst { it.key == norm }
    return if (idx >= 0) idx else 0
}

internal fun homeFolderEntryForPageKey(
    entries: List<HomeTopEntry>,
    pageKey: String,
): HomeTopEntry.Folder? = entries.filterIsInstance<HomeTopEntry.Folder>()
    .firstOrNull { entry -> entry.members.any { it.key == pageKey } }

/**
 * When a pager settle crosses into a different folder than the last settled page, the edge
 * page the swipe lands on is only a transit stop: redirect to that folder's remembered
 * source instead. Same-folder settles, standalone targets, equal/invalid indices and
 * explicit choices that already target the remembered source return null (no redirect).
 * A never-visited folder, or one whose remembered source is gone/hidden, falls back to
 * its first available member.
 */
internal fun homeGroupEntryRedirectIndex(
    pages: List<HomePageRef>,
    entries: List<HomeTopEntry>,
    fromIndex: Int,
    toIndex: Int,
): Int? {
    if (fromIndex !in pages.indices || toIndex !in pages.indices || fromIndex == toIndex) return null
    val fromFolder = homeFolderEntryForPageKey(entries, pages[fromIndex].key)
    val toFolder = homeFolderEntryForPageKey(entries, pages[toIndex].key) ?: return null
    if (fromFolder?.folder?.id == toFolder.folder.id) return null
    val memberKeys = toFolder.members.map { it.key }
    val rememberedKey = toFolder.folder.lastActiveKey
        ?.let(app.iduanju.data.SettingsStore::normalizeHomeKey)
        ?.takeIf { it in memberKeys }
        ?: memberKeys.firstOrNull()
        ?: return null
    val targetIndex = pages.indexOfFirst { it.key == rememberedKey }
    return targetIndex.takeIf { it >= 0 && it != toIndex }
}

internal fun homeEntryLandingIndex(pages: List<HomePageRef>, entry: HomeTopEntry): Int? =
    when (entry) {
        is HomeTopEntry.Source -> pages.indexOfFirst { it.key == entry.page.key }.takeIf { it >= 0 }
        is HomeTopEntry.Folder -> {
            val present = entry.members.map { it.key }.filter { k -> pages.any { it.key == k } }
            if (present.isEmpty()) null else {
                val remembered = entry.folder.lastActiveKey
                    ?.let(app.iduanju.data.SettingsStore::normalizeHomeKey)
                    ?.takeIf { it in present }
                    ?: present.first()
                pages.indexOfFirst { it.key == remembered }.takeIf { it >= 0 }
            }
        }
    }

/**
 * Pager pages are top entries (groups / standalone sources), one page per
 * entry, so a cross-group swipe lands directly on that entry's page — whose
 * inner content is the entry's remembered plugin — instead of first settling
 * on the physically adjacent plugin page and then instant-jumping (the
 * torn half-and-half frame the boss reported 2026-12-29). Locked folders
 * stay out of the pager until unlocked, exactly as their members stay out
 * of the flat page list; [fallbackPage] covers the all-locked corner.
 */
internal fun homePagerEntries(
    entries: List<HomeTopEntry>,
    unlockedFolderIds: Set<String>,
    fallbackPage: HomePageRef? = null,
): List<HomeTopEntry> {
    val visible = entries.filter {
        it !is HomeTopEntry.Folder || !it.folder.locked || it.folder.id in unlockedFolderIds
    }
    if (visible.isNotEmpty()) return visible
    return fallbackPage?.let { listOf(HomeTopEntry.Source(it)) } ?: entries
}

/** Pager index of the entry that owns [pageKey] (a folder member or the standalone source itself). */
internal fun homeEntryIndexForPageKey(entries: List<HomeTopEntry>, pageKey: String): Int? =
    entries.indexOfFirst { e ->
        when (e) {
            is HomeTopEntry.Source -> e.page.key == pageKey
            is HomeTopEntry.Folder -> e.members.any { it.key == pageKey }
        }
    }.takeIf { it >= 0 }

/**
 * The plugin page an entry renders: the session [selectedKey] when it is
 * still a member, else the folder's persisted remembered source, else the
 * first member. Standalone sources always render their own page.
 */
internal fun homeEntrySelectedPage(entry: HomeTopEntry, selectedKey: String?): HomePageRef? =
    when (entry) {
        is HomeTopEntry.Source -> entry.page
        is HomeTopEntry.Folder -> {
            val members = entry.members
            if (members.isEmpty()) null else {
                val chosen = selectedKey?.takeIf { k -> members.any { it.key == k } }
                    ?: entry.folder.lastActiveKey
                        ?.let(app.iduanju.data.SettingsStore::normalizeHomeKey)
                        ?.takeIf { k -> members.any { it.key == k } }
                    ?: members.first().key
                members.firstOrNull { it.key == chosen } ?: members.first()
            }
        }
    }

/**
 * Session selections seeded when HomeScreen is (re)created — returning from
 * detail/player/downloads disposes it, so `remember` state is gone and only
 * persisted keys survive (boss 2026-12-30, C100553-T838.M1: pick the 3rd
 * plugin in a group, open it, come back, and home showed the 1st again).
 * A same-entry pick updates the folder's lastActiveKey at pick time while
 * lastHomePageKey only follows at pager settle, so seeding solely from
 * lastHomePageKey resurrects the pre-pick plugin and overrides lastActiveKey
 * in [homeEntrySelectedPage]. Seed every folder from its persisted
 * lastActiveKey; the last-home key only fills a folder whose remembered
 * source is missing or gone.
 */
internal fun homeEntrySeedSelections(
    entries: List<HomeTopEntry>,
    lastHomePageKey: String?,
): Map<String, String> {
    val lastKey = lastHomePageKey
        ?.let(app.iduanju.data.SettingsStore::normalizeHomeKey)
        ?.takeIf { it.isNotBlank() }
    val out = mutableMapOf<String, String>()
    for (entry in entries.filterIsInstance<HomeTopEntry.Folder>()) {
        val memberKeys = entry.members.map { it.key }
        val remembered = entry.folder.lastActiveKey
            ?.let(app.iduanju.data.SettingsStore::normalizeHomeKey)
            ?.takeIf { it in memberKeys }
        val seeded = remembered ?: lastKey?.takeIf { it in memberKeys }
        if (seeded != null) out[entry.token] = seeded
    }
    return out
}

/**
 * True when a restored/landing scroll position is a near-top residual rather
 * than a real remembered position (boss 2026-12-29, A2511754): item 0 with any
 * offset, or item 1 (the hero, below the always-emitted 0dp-when-warm top
 * spacer) at zero/small offset. Such positions render at the very top but
 * report "scrolled" (index > 0), which pins the melt header band over the
 * poster until the user pulls down to true zero. Landing snaps these to
 * item 0 / offset 0; deeper remembered positions are untouched. A negative
 * [secondItemMaxOffsetPx] restricts this to item 0 (poster grids).
 */
internal fun homeNormalizedRestoreIndex(firstIndex: Int, firstOffset: Int, secondItemMaxOffsetPx: Int): Pair<Int, Int> =
    if (homeNearTopResidual(firstIndex, firstOffset, secondItemMaxOffsetPx)) 0 to 0 else firstIndex to firstOffset

internal fun homeNearTopResidual(firstIndex: Int, firstOffset: Int, secondItemMaxOffsetPx: Int): Boolean =
    when {
        firstIndex == 0 -> firstOffset > 0
        firstIndex == 1 -> firstOffset in 0..secondItemMaxOffsetPx
        else -> false
    }

/**
 * Whether a spacer-topped home list (FeedPage / PluginEditorialPage: item 0
 * is the always-emitted top spacer, 0dp once the hero is warm; item 1 is
 * the hero) has scrolled past the very top, for the pinned-header report.
 * At the exact top the lazy list may report item 1 / offset 0 (the 0dp
 * spacer has no extent), which renders at the very top but must NOT count
 * as scrolled — counting it pinned the light melt band over the poster on
 * a new group's first landing frame until a light slide re-reported
 * (boss 2026-12-29 A2520739/A2520740). Item 1 with a real offset, and any
 * deeper item, still count as scrolled so the header pins normally.
 */
internal fun homeListScrolledPastTop(firstIndex: Int, firstOffset: Int): Boolean =
    if (firstIndex <= 1) firstOffset > 12 else true

/**
 * Per-entry scroll epochs for the home pager (boss 2026-12-30): a group that
 * was hidden and is shown again must land at the very top on its first entry
 * after reappearing, not wherever a transient first composition left it.
 * Tokens present at tracker creation keep epoch 0; a token that appears
 * later, or reappears after an absence, gets a fresh epoch. Consumers key
 * their saved scroll state by the epoch, so a new epoch starts at the top
 * while a continuously visible group's remembered position is untouched.
 * Returns the assignments changed by each update.
 */
internal class HomeEntryEpochTracker(initialTokens: Collection<String>) {
    private val epochs = mutableMapOf<String, Int>()
    private var lastSeen: Set<String> = initialTokens.toSet()
    private var counter = 0

    init {
        initialTokens.forEach { epochs[it] = 0 }
    }

    fun epochFor(token: String): Int = epochs[token] ?: 0

    fun snapshot(): Map<String, Int> = epochs.toMap()

    fun onTokensChanged(tokens: Collection<String>): List<Pair<String, Int>> {
        val now = tokens.toSet()
        val changed = mutableListOf<Pair<String, Int>>()
        for (t in now) {
            if (t !in epochs || t !in lastSeen) {
                val e = ++counter
                epochs[t] = e
                changed += t to e
            }
        }
        lastSeen = now
        return changed
    }
}

/**
 * Grid restore with entry epochs: a bucket written under another epoch (the
 * group was hidden/shown since, or this is its first showing) restores to
 * the very top; the current epoch keeps the normalized remembered position.
 */
internal fun homeGridRestoreIndex(
    bucketEpoch: Int,
    currentEpoch: Int,
    firstIndex: Int,
    firstOffset: Int,
): Pair<Int, Int> =
    if (bucketEpoch != currentEpoch) 0 to 0
    else homeNormalizedRestoreIndex(firstIndex, firstOffset, -1)

/**
 * List-page analogue of [homeGridRestoreIndex] (FeedPage / PluginEditorialPage):
 * a bucket written under another epoch — the group was hidden/shown since, or
 * this is its first showing — restores to the very top; the current epoch
 * keeps the remembered position with the usual near-top normalization
 * ([secondItemMaxOffsetPx] px, 48dp in composition). Without the epoch check
 * the list saver restored the pre-hide deep position verbatim, so a group
 * shown again landed at its category row instead of the top (boss
 * 2026-12-30 10:45, 1.1.30 real device).
 */
internal fun homeListRestoreIndex(
    bucketEpoch: Int,
    currentEpoch: Int,
    firstIndex: Int,
    firstOffset: Int,
    secondItemMaxOffsetPx: Int,
): Pair<Int, Int> =
    if (bucketEpoch != currentEpoch) 0 to 0
    else homeNormalizedRestoreIndex(firstIndex, firstOffset, secondItemMaxOffsetPx)

/**
 * True when this composition is the first entry under a fresh epoch: the
 * bucket was last written under another epoch (group hidden/shown since, or
 * never written). Such an entry must land at the very top even if some other
 * restore path (the LazyList/LazyGrid saver in the pager) resurrects the
 * pre-hide position around the init-time [homeListRestoreIndex] /
 * [homeGridRestoreIndex] decision — boss 2026-12-30 12:19 on 1.1.32: first
 * click into a just-shown hidden group still landed at the category row,
 * while leaving and coming back landed at the top.
 */
internal fun homeFreshEpochEntry(bucketEpoch: Int, currentEpoch: Int): Boolean =
    bucketEpoch != currentEpoch

/**
 * Bucket/saver key for a native feed page. Includes the source label so two
 * sources sharing a tab label (e.g. 红果/ AI剧 tabs) never reuse one
 * LazyListState or bucket: switching to a never-loaded source inside a group
 * must start from its own (fresh) bucket, not the previous source's position.
 */
internal fun homeFeedListBucketKey(sourceLabel: String, tabSubLabel: String): String =
    "feed:$sourceLabel:$tabSubLabel"

/**
 * Whether a fresh-epoch entry still needs its one-shot snap to the very top
 * at a recheck moment (first layout, pager settle, or hero warm flip).
 * Item 1 at offset 0 with a warm hero is the true top (the 0dp topspacer
 * reports no extent), so it must not trigger a redundant scroll; grids pass
 * heroVisible = null and use the strict item-0 rule. Visited pages
 * (freshEpochEntry = false) never snap — their positions are retained.
 */
internal fun homeFreshSnapNeedsScroll(
    freshEpochEntry: Boolean,
    heroVisible: Boolean?,
    totalItems: Int,
    firstIndex: Int,
    firstOffset: Int,
): Boolean {
    if (!freshEpochEntry || totalItems <= 0) return false
    if (firstIndex == 0 && firstOffset == 0) return false
    if (heroVisible == true && firstIndex == 1 && firstOffset == 0) return false
    return true
}

/**
 * First-entry flicker (boss 2026-12-30 on 1.1.37, main item already landing
 * at the true top): a grid page whose hero is expected first laid out
 * chips / continue-watching / skeleton posters under the header, then when
 * the first real page arrived the hero item and the 0dp top padding were
 * inserted above them, so the page sat at the wrong place for ~1s and then
 * visibly jumped to the poster. While the first load is still in flight the
 * page must already hold the final hero structure (hero-sized skeleton at
 * the very top, 0dp top padding, chips/watching deferred), so real items
 * swap in place at (0,0). A completed load with fewer items than the hero
 * needs, or an error/verify state, falls back to the plain structure.
 */
internal fun homeGridHeroPending(
    heroExpected: Boolean,
    itemCount: Int,
    loading: Boolean,
    loaded: Boolean,
    hasErrorState: Boolean,
): Boolean = heroExpected && itemCount == 0 && !hasErrorState && (loading || !loaded)

/** True when the top inset is already the immersive 0dp: either the real
 *  hero is shown, or its skeleton placeholder occupies the hero's place
 *  while the first load is pending. List pages collapse their topspacer on
 *  the same condition so warming the hero no longer shifts the page up by
 *  the header height a moment after first entry. */
internal fun homeHeroTopZero(heroVisible: Boolean, heroPending: Boolean): Boolean =
    heroVisible || heroPending

/**
 * Saver-restore counterpart of the bucket restore rules above. The home
 * savers store the entry epoch alongside [index, offset]; a value saved
 * under another epoch (the group was hidden/shown since) restores to the
 * very top instead of the saved position, while a same-epoch value keeps
 * the position with the usual near-top normalization. Legacy two-element
 * saves (no epoch element) normalize as before. Without the epoch check
 * the saver silently bypassed the bucket/init epoch decision on the first
 * click into a just-shown group (boss 2026-12-30 12:19, 1.1.32).
 */
internal fun homeSaverRestoreIndex(
    savedIndex: Int,
    savedOffset: Int,
    savedEpoch: Int?,
    currentEpoch: Int,
    secondItemMaxOffsetPx: Int,
): Pair<Int, Int> =
    if (savedEpoch != null && savedEpoch != currentEpoch) 0 to 0
    else homeNormalizedRestoreIndex(savedIndex, savedOffset, secondItemMaxOffsetPx)

/**
 * Index whose plugin name the top bar may show after a swipe settles.
 * Boss 1.0.98 verdict: during a cross-group swipe the label first flashed
 * the transient edge plugin, then the landing group's remembered plugin.
 * The label now holds the previous name during the gesture and switches
 * exactly once, here, to the settled landing page (redirect target when
 * the settle crosses a group, the explicit target for selector jumps).
 */
internal fun homeSettledLabelIndex(
    pages: List<HomePageRef>,
    entries: List<HomeTopEntry>,
    fromIndex: Int,
    toIndex: Int,
    pendingExplicitJumpPage: Int = -1,
): Int {
    if (toIndex !in pages.indices) return fromIndex.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
    if (pendingExplicitJumpPage == toIndex) return toIndex
    return homeSwipeRedirectIndex(pages, entries, fromIndex, toIndex) ?: toIndex
}

private fun homeEntryIndexForPage(entries: List<HomeTopEntry>, pages: List<HomePageRef>, pageIndex: Int): Int? {
    val key = pages.getOrNull(pageIndex)?.key ?: return null
    return entries.indexOfFirst { e ->
        when (e) {
            is HomeTopEntry.Folder -> e.members.any { it.key == key }
            is HomeTopEntry.Source -> e.page.key == key
        }
    }.takeIf { it >= 0 }
}

/**
 * Boss ruling (T439/T451): a horizontal swipe switches GROUP, never a plugin
 * inside the group. Same-group settles step to the adjacent entry in the
 * swipe direction (bouncing back at the ends); cross-group settles land on
 * the target group's remembered source. Explicit jumps (selector etc.) are
 * filtered by the caller via pendingExplicitJumpPage and never reach here.
 */
internal fun homeSwipeRedirectIndex(
    pages: List<HomePageRef>,
    entries: List<HomeTopEntry>,
    fromIndex: Int,
    toIndex: Int,
): Int? {
    if (fromIndex !in pages.indices || toIndex !in pages.indices || fromIndex == toIndex) return null
    val dir = if (toIndex > fromIndex) 1 else -1
    val fromEntryIdx = homeEntryIndexForPage(entries, pages, fromIndex)
    val toEntryIdx = homeEntryIndexForPage(entries, pages, toIndex) ?: return null
    val targetEntryIdx: Int = if (fromEntryIdx == toEntryIdx) {
        var idx = toEntryIdx + dir
        while (idx in entries.indices && homeEntryLandingIndex(pages, entries[idx]) == null) idx += dir
        if (idx !in entries.indices) return fromIndex.takeIf { it != toIndex }
        idx
    } else toEntryIdx
    val landing = homeEntryLandingIndex(pages, entries[targetEntryIdx])
        ?: return fromIndex.takeIf { it != toIndex }
    return landing.takeIf { it != toIndex }
}

internal sealed interface PluginSubTab {
    val id: String
    val label: String
    data class Group(override val id: String, override val label: String, val boards: List<BoardSpec.Plugin>) : PluginSubTab
    data class ActorRank(val pluginId: String) : PluginSubTab {
        override val id get() = "actor:$pluginId"
        override val label get() = "剧星榜"
    }
}

internal object PluginEditorialCache {
    val categories = mutableStateMapOf<String, List<app.iduanju.core.cms.CMSCategory>>()
    val selectedTab = mutableStateMapOf<String, Int>()
    fun invalidate(pluginId: String) {
        categories.remove(pluginId)
        selectedTab.remove(pluginId)
    }
}

internal fun buildPluginSubTabs(p: PluginStore.Installed, cats: List<app.iduanju.core.cms.CMSCategory>): List<PluginSubTab> {
    if (cats.isEmpty()) return emptyList()
    val groups = LinkedHashMap<String, Pair<String, MutableList<BoardSpec.Plugin>>>()
    fun addBoard(key: String, label: String, b: BoardSpec.Plugin) {
        groups.getOrPut(key) { label to mutableListOf() }.second.add(b)
    }

    val hasExplicitGroup = cats.any { !it.group.isNullOrBlank() }
    val dottedCount = cats.count { it.name.contains('·') }
    val rankCount = cats.count { it.isRank }

    when {
        hasExplicitGroup -> cats.forEach { c ->
            val g = c.group?.trim().orEmpty().ifEmpty { "推荐" }
            val tabLabel = if (g == "全部") "全部榜单" else g
            val raw = c.name.trim()
            val title = if (c.isRank && !raw.endsWith("榜")) "${raw}榜" else raw
            addBoard(g, tabLabel, BoardSpec.Plugin(p.id, c.id, title, c.isRank))
        }
        dottedCount >= 2 -> cats.forEach { c ->
            val parts = c.name.split('·', limit = 2).map { it.trim() }
            val g = if (parts.size == 2 && parts[0].isNotEmpty()) parts[0] else "全部"
            val suffix = if (parts.size == 2 && parts[1].isNotEmpty()) parts[1] else c.name.trim()
            val tabLabel = if (g == "全部") "全部榜单" else g
            val prefix = if (g == "全部") "" else g
            val rankSuffix = if (c.isRank && !suffix.endsWith("榜")) "${suffix}榜" else suffix
            addBoard(g, tabLabel, BoardSpec.Plugin(p.id, c.id, prefix + rankSuffix, c.isRank))
        }
        rankCount >= 2 -> cats.filter { it.isRank }.forEach { c ->
            val title = if (c.name.endsWith("榜")) c.name else "${c.name}榜"
            addBoard("榜单", "全部榜单", BoardSpec.Plugin(p.id, c.id, title, true))
        }
    }
    if (groups.isEmpty()) return emptyList()
    val out = mutableListOf<PluginSubTab>()
    groups.forEach { (k, pair) -> out += PluginSubTab.Group(k, pair.first, pair.second) }
    if (IdjApp.instance.plugins.hasCapability(p.id, "peopleRank")) {
        out += PluginSubTab.ActorRank(p.id)
    }
    return out
}
