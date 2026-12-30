package app.iduanju.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

data class HomeFolder(
    val id: String,
    val name: String,
    val icon: String = "folder",
    val sourceKeys: List<String> = emptyList(),
    val lastActiveKey: String? = null,
    val locked: Boolean = false,
    /** Set only by an explicit checkbox in the folder editor; absent legacy fields default to false. */
    val adult: Boolean = false,
    /** Keys explicitly selected or safely migrated from uniquely-owned adult-folder membership. */
    val confirmedSourceKeys: List<String> = emptyList(),
)

/** Treat uniquely-owned sources in an adult folder as legacy-history scope; leave shared ownership ambiguous. */
internal fun confirmUniqueAdultFolderSourceKeys(
    folders: List<HomeFolder>,
    onlyFolderIds: Set<String>? = null,
): List<HomeFolder> {
    val ownerCounts = folders.asSequence()
        .flatMap { folder -> folder.sourceKeys.asSequence().distinct() }
        .groupingBy { it }
        .eachCount()
    return folders.map { folder ->
        if (!folder.adult || (onlyFolderIds != null && folder.id !in onlyFolderIds)) return@map folder
        val currentKeys = folder.sourceKeys.toSet()
        val confirmed = (folder.confirmedSourceKeys.filter { it in currentKeys } +
            folder.sourceKeys.filter { ownerCounts[it] == 1 }).distinct()
        if (confirmed == folder.confirmedSourceKeys) folder
        else folder.copy(confirmedSourceKeys = confirmed)
    }
}

/** Current owners of selected keys, excluding the folder being edited; read-only until a move is confirmed. */
internal fun homeFolderSourceMoveConflicts(
    folders: List<HomeFolder>,
    targetFolderId: String?,
    sourceKeys: Collection<String>,
): Map<String, List<HomeFolder>> {
    val requested = sourceKeys.map { SettingsStore.normalizeHomeKey(it) }.toSet()
    return requested.mapNotNull { key ->
        val owners = folders.filter { it.id != targetFolderId && key in it.sourceKeys }
        if (owners.isEmpty()) null else key to owners
    }.toMap()
}

internal fun homeFolderSourceMovePlan(
    folders: List<HomeFolder>,
    targetFolderId: String?,
    sourceKeys: Collection<String>,
): Map<String, Set<String>> = homeFolderSourceMoveConflicts(folders, targetFolderId, sourceKeys)
    .mapValues { (_, owners) -> owners.map { it.id }.toSet() }

/** Explicit navigation context used only when real playback progress is recorded. */
data class HomeFolderPlaybackOrigin(val folderId: String, val adult: Boolean)

/** Shared tab ordering and labels for phone navigation, tablet rails, TV rails and Sync v2. */
object BottomTabPrefs {
    const val KEY_HOME = "home"
    const val KEY_TVBOX = "tvbox"
    const val KEY_DISCOVER = "discover"
    const val KEY_MUSIC = "music"
    const val KEY_NOVEL = "novel"
    const val KEY_PROFILE = "profile"
    const val MAX_LABEL_LENGTH = 12

    // Keep the existing Android order; TVBox is only shown when its existing visibility switch is on.
    val DEFAULT_ORDER: List<String> = listOf(KEY_HOME, KEY_TVBOX, KEY_DISCOVER, KEY_MUSIC, KEY_NOVEL, KEY_PROFILE)
    val DEFAULT_LABELS: Map<String, String> = mapOf(
        KEY_HOME to "首页", KEY_TVBOX to "TVBox", KEY_DISCOVER to "找剧",
        KEY_MUSIC to "音乐", KEY_NOVEL to "小说", KEY_PROFILE to "我的",
    )
    private val TV_CANONICAL_KEYS = listOf(KEY_HOME, KEY_DISCOVER, KEY_PROFILE)

    fun routeForKey(key: String): String? = when (key) {
        KEY_HOME -> "home"
        KEY_TVBOX -> "tvbox"
        KEY_DISCOVER -> "category"
        KEY_MUSIC -> "music"
        KEY_NOVEL -> "novel"
        KEY_PROFILE -> "profile"
        else -> null
    }

    fun keyForRoute(route: String): String? = when (route) {
        "home" -> KEY_HOME
        "tvbox" -> KEY_TVBOX
        "category" -> KEY_DISCOVER
        "music" -> KEY_MUSIC
        "novel" -> KEY_NOVEL
        "profile" -> KEY_PROFILE
        else -> null
    }

    fun orderedKeys(savedOrder: List<String>, showMusic: Boolean, showNovel: Boolean, showTVBox: Boolean): List<String> {
        val visible = buildList {
            add(KEY_HOME)
            if (showTVBox) add(KEY_TVBOX)
            add(KEY_DISCOVER)
            if (showMusic) add(KEY_MUSIC)
            if (showNovel) add(KEY_NOVEL)
            add(KEY_PROFILE)
        }
        if (savedOrder.isEmpty()) return visible
        val visibleSet = visible.toHashSet()
        val out = ArrayList<String>(visible.size)
        for (raw in savedOrder) {
            val key = raw.trim()
            if (key in visibleSet && key !in out) out.add(key)
        }
        visible.filterNot { it in out }.forEach(out::add)
        return out
    }

    fun orderedTvTabKeys(savedOrder: List<String>): List<String> {
        if (savedOrder.isEmpty()) return TV_CANONICAL_KEYS
        val out = ArrayList<String>(TV_CANONICAL_KEYS.size)
        for (raw in savedOrder) {
            val key = raw.trim()
            if (key in TV_CANONICAL_KEYS && key !in out) out.add(key)
        }
        TV_CANONICAL_KEYS.filterNot { it in out }.forEach(out::add)
        return out
    }

    fun displayLabel(labels: Map<String, String>, key: String, defaultLabel: String = DEFAULT_LABELS[key] ?: key): String =
        labels[key]?.trim()?.take(MAX_LABEL_LENGTH)?.takeIf(String::isNotEmpty) ?: defaultLabel

    fun sanitizeOrder(raw: List<String>): List<String> = raw.map(String::trim).filter(String::isNotEmpty).distinct()

    /** Preserve hidden Android tabs and desktop-only keys such as `comic` and `telegram`. */
    fun mergeOrderPreservingForeign(existingOrder: List<String>, newVisibleOrder: List<String>): List<String> {
        val cleanNew = sanitizeOrder(newVisibleOrder)
        val visibleSet = cleanNew.toHashSet()
        val extras = existingOrder.map(String::trim).filter { it.isNotEmpty() && it !in visibleSet }.distinct()
        return cleanNew + extras
    }

    fun updateLabel(existingLabels: Map<String, String>, key: String, label: String?): Map<String, String> {
        val cleanKey = key.trim()
        if (cleanKey.isEmpty()) return existingLabels
        val cleanLabel = label?.trim().orEmpty().take(MAX_LABEL_LENGTH)
        val next = LinkedHashMap(existingLabels)
        if (cleanLabel.isEmpty() || cleanLabel == DEFAULT_LABELS[cleanKey]) next.remove(cleanKey) else next[cleanKey] = cleanLabel
        return next
    }

    /** Do not truncate desktop-only labels while loading or round-tripping shared preferences. */
    fun sanitizeLabels(raw: Map<String, String>): Map<String, String> = LinkedHashMap<String, String>().apply {
        raw.forEach { (rawKey, value) ->
            val key = rawKey.trim()
            val label = if (key in DEFAULT_LABELS) value.trim().take(MAX_LABEL_LENGTH) else value
            if (key.isNotEmpty() && label.isNotEmpty()) put(key, label)
        }
    }
}

/** Offline-download concurrency defaults and bounds (boss 22:56: adjustable,
 *  default 5 simultaneous episodes and 16 segments per episode). Kept as a pure
 *  object so defaults/clamps are unit-testable without Android. */
object DownloadParallelPrefs {
    const val DEFAULT_PARALLEL_EPISODES = 5
    const val DEFAULT_THREADS_PER_EPISODE = 16
    const val MAX_PARALLEL_EPISODES = 10
    const val MAX_THREADS_PER_EPISODE = 32

    fun clampParallelEpisodes(value: Int): Int = value.coerceIn(1, MAX_PARALLEL_EPISODES)
    fun clampThreadsPerEpisode(value: Int): Int = value.coerceIn(1, MAX_THREADS_PER_EPISODE)
}

/** Public hygiene: optional player device override "did,iid" — never hard-coded. */
class SettingsStore(ctx: Context) {
    private val sp = ctx.getSharedPreferences("idj", Context.MODE_PRIVATE)

    var showChannelsTab by mutableStateOf(sp.getBoolean("stv.home.showChannels", true))
        private set
    var showMangaTab by mutableStateOf(sp.getBoolean("stv.home.showManga", true))
        private set
    var showNovelTab by mutableStateOf(sp.getBoolean("stv.home.showNovel", true))
        private set
    var showMusicTab by mutableStateOf(sp.getBoolean("stv.home.showMusic", true))
        private set
    var showTVBoxTab by mutableStateOf(sp.getBoolean("stv.home.showTVBox", false))
        private set
    var autoRefreshSubscriptions by mutableStateOf(sp.getBoolean(KEY_AUTO_REFRESH_SUBS, true))
        private set
    private val bottomTabOrderState = mutableStateOf(readStringList(KEY_BOTTOM_TAB_ORDER))
    val bottomTabOrder: List<String> get() = bottomTabOrderState.value
    private val bottomTabLabelsState = mutableStateOf(BottomTabPrefs.sanitizeLabels(readRawStringMap(KEY_BOTTOM_TAB_LABELS)))
    val bottomTabLabels: Map<String, String> get() = bottomTabLabelsState.value
    var enableCMS by mutableStateOf(sp.getBoolean("stv.sources.enableCMS", false))
        private set
    /** Default OFF: prevents untrusted TVBox spider JARs from executing native code or writing .so files unless opted in. */
    var allowTVBoxJar by mutableStateOf(sp.getBoolean("stv.tvbox.allowJar", false))
        private set
    /** Default ON: blocks TVBox JAR archives that bundle native .so / ELF binaries. */
    var blockTVBoxJarSo by mutableStateOf(sp.getBoolean("stv.tvbox.blockJarSo", true))
        private set
    var homeOrder by mutableStateOf<List<String>>(readStringList(KEY_HOME_ORDER))
        private set
    var homeHidden by mutableStateOf<Set<String>>(readStringList(KEY_HOME_HIDDEN).toSet() - "hongguo")
        private set
    var homeFolders by mutableStateOf<List<HomeFolder>>(readFolders())
        private set
    var homeAliases by mutableStateOf<Map<String, String>>(readStringMap(KEY_HOME_ALIASES))
        private set
    var pinnedSearchSources by mutableStateOf<List<String>>(readStringList(KEY_PINNED_SEARCH))
        private set
    /** Last settled home page (group + source), restored on cold start; null until first settle/save. */
    var lastHomePageKey by mutableStateOf(
        sp.getString(KEY_HOME_LAST_PAGE, null)?.takeIf { it.isNotBlank() }?.let(::normalizeHomeKey),
    )
        private set
    var unlockedFolderIds by mutableStateOf<Set<String>>(emptySet())
        private set

    /**
     * Invoked after every ownership-changing homeFolders publication (create, edit,
     * move, remove, dissolve, sync replace). IdjApp registers the history repair here
     * so a source reassigned in this session is re-attributed immediately instead of
     * only at the next cold start.
     */
    @Volatile
    var onHomeFoldersChanged: (() -> Unit)? = null

    private fun publishHomeFolders(next: List<HomeFolder>) {
        homeFolders = next
        writeFolders(next)
        runCatching { onHomeFoldersChanged?.invoke() }
    }

    fun updateShowChannelsTab(on: Boolean) { showChannelsTab = on; sp.edit().putBoolean("stv.home.showChannels", on).apply() }
    fun updateShowMangaTab(on: Boolean) { showMangaTab = on; sp.edit().putBoolean("stv.home.showManga", on).apply() }
    fun updateShowNovelTab(on: Boolean) { showNovelTab = on; sp.edit().putBoolean("stv.home.showNovel", on).apply() }
    fun updateShowMusicTab(on: Boolean) { showMusicTab = on; sp.edit().putBoolean("stv.home.showMusic", on).apply() }
    fun updateShowTVBoxTab(on: Boolean) { showTVBoxTab = on; sp.edit().putBoolean("stv.home.showTVBox", on).apply() }
    fun updateAutoRefreshSubscriptions(on: Boolean) { autoRefreshSubscriptions = on; sp.edit().putBoolean(KEY_AUTO_REFRESH_SUBS, on).apply() }
    fun orderedBottomTabKeys(
        showMusic: Boolean = showMusicTab,
        showNovel: Boolean = showNovelTab,
        showTVBox: Boolean = showTVBoxTab,
    ): List<String> = BottomTabPrefs.orderedKeys(bottomTabOrder, showMusic, showNovel, showTVBox)

    fun bottomTabDisplayLabel(key: String, defaultLabel: String = BottomTabPrefs.DEFAULT_LABELS[key] ?: key): String =
        BottomTabPrefs.displayLabel(bottomTabLabels, key, defaultLabel)

    fun setBottomTabOrder(order: List<String>) {
        val baseOrder = bottomTabOrderState.value.ifEmpty { BottomTabPrefs.DEFAULT_ORDER }
        val merged = BottomTabPrefs.mergeOrderPreservingForeign(baseOrder, order)
        if (merged == bottomTabOrderState.value) return
        bottomTabOrderState.value = merged
        writeStringList(KEY_BOTTOM_TAB_ORDER, merged)
    }

    fun replaceBottomTabOrderFromSync(order: List<String>) {
        val clean = BottomTabPrefs.sanitizeOrder(order)
        bottomTabOrderState.value = clean
        writeStringList(KEY_BOTTOM_TAB_ORDER, clean)
    }

    fun setBottomTabLabel(key: String, label: String?) {
        val next = BottomTabPrefs.updateLabel(bottomTabLabelsState.value, key, label)
        if (next == bottomTabLabelsState.value) return
        bottomTabLabelsState.value = next
        writeRawStringMap(KEY_BOTTOM_TAB_LABELS, next)
    }

    fun replaceBottomTabLabelsFromSync(labels: Map<String, String>) {
        val clean = BottomTabPrefs.sanitizeLabels(labels)
        bottomTabLabelsState.value = clean
        writeRawStringMap(KEY_BOTTOM_TAB_LABELS, clean)
    }

    fun resetBottomTabs() {
        bottomTabOrderState.value = emptyList()
        bottomTabLabelsState.value = emptyMap()
        // Explicit empty values are portable reset markers; removing these keys would retain stale cloud values.
        writeStringList(KEY_BOTTOM_TAB_ORDER, emptyList())
        writeRawStringMap(KEY_BOTTOM_TAB_LABELS, emptyMap())
    }
    fun updateEnableCMS(on: Boolean) { enableCMS = on; sp.edit().putBoolean("stv.sources.enableCMS", on).apply() }
    fun updateAllowTVBoxJar(on: Boolean) { allowTVBoxJar = on; sp.edit().putBoolean("stv.tvbox.allowJar", on).apply() }
    fun updateBlockTVBoxJarSo(on: Boolean) { blockTVBoxJarSo = on; sp.edit().putBoolean("stv.tvbox.blockJarSo", on).apply() }

    fun isHiddenOnHome(key: String): Boolean = key != "hongguo" && key in homeHidden

    fun setHomeHidden(key: String, hidden: Boolean) {
        if (key == "hongguo") return
        val next = if (hidden) homeHidden + key else homeHidden - key
        if (next == homeHidden) return
        homeHidden = next
        writeStringList(KEY_HOME_HIDDEN, next.sorted())
    }

    fun setHomeHiddenBatch(keys: Collection<String>, hidden: Boolean) {
        val valid = keys.filter { it != "hongguo" }
        if (valid.isEmpty()) return
        val next = if (hidden) homeHidden + valid else homeHidden - valid.toSet()
        if (next == homeHidden) return
        homeHidden = next
        writeStringList(KEY_HOME_HIDDEN, next.sorted())
    }

    fun clearHomeHidden() {
        if (homeHidden.isEmpty()) return
        homeHidden = emptySet()
        sp.edit().remove(KEY_HOME_HIDDEN).apply()
    }

    fun orderedKeys(activeKeys: List<String>): List<String> {
        val order = homeOrder
        if (order.isEmpty()) return activeKeys
        val rank = HashMap<String, Int>(order.size)
        order.forEachIndexed { idx, k -> rank.putIfAbsent(k, idx) }
        val known = activeKeys.filter { it in rank }.sortedBy { rank[it]!! }
        val fresh = activeKeys.filter { it !in rank }
        return known + fresh
    }

    fun updateHomeOrder(orderedVisibleKeys: List<String>) {
        val visibleSet = orderedVisibleKeys.toHashSet()
        val hiddenSaved = homeOrder.filter { it !in visibleSet }
        val merged = orderedVisibleKeys + hiddenSaved
        if (merged == homeOrder) return
        homeOrder = merged
        writeStringList(KEY_HOME_ORDER, merged)
    }

    fun resetHomeOrder() {
        if (homeOrder.isEmpty()) return
        homeOrder = emptyList()
        sp.edit().remove(KEY_HOME_ORDER).apply()
    }

    private fun readStringList(key: String): List<String> = runCatching {
        val arr = org.json.JSONArray(sp.getString(key, "[]") ?: "[]")
        buildList { for (i in 0 until arr.length()) arr.optString(i).takeIf { it.isNotBlank() }?.let(::add) }
    }.getOrDefault(emptyList())

    private fun writeStringList(key: String, values: List<String>) {
        sp.edit().putString(key, org.json.JSONArray(values).toString()).apply()
    }

    @Synchronized
    fun reloadFromPrefs() {
        showChannelsTab = sp.getBoolean("stv.home.showChannels", true)
        showMangaTab = sp.getBoolean("stv.home.showManga", true)
        showNovelTab = sp.getBoolean("stv.home.showNovel", true)
        showMusicTab = sp.getBoolean("stv.home.showMusic", true)
        showTVBoxTab = sp.getBoolean("stv.home.showTVBox", false)
        autoRefreshSubscriptions = sp.getBoolean(KEY_AUTO_REFRESH_SUBS, true)
        enableCMS = sp.getBoolean("stv.sources.enableCMS", false)
        allowTVBoxJar = sp.getBoolean("stv.tvbox.allowJar", false)
        blockTVBoxJarSo = sp.getBoolean("stv.tvbox.blockJarSo", true)
        bottomTabOrderState.value = readStringList(KEY_BOTTOM_TAB_ORDER)
        bottomTabLabelsState.value = BottomTabPrefs.sanitizeLabels(readRawStringMap(KEY_BOTTOM_TAB_LABELS))
        homeOrder = readStringList(KEY_HOME_ORDER)
        homeHidden = readStringList(KEY_HOME_HIDDEN).toSet() - "hongguo"
        homeFolders = readFolders()
        homeAliases = readStringMap(KEY_HOME_ALIASES)
        pinnedSearchSources = readStringList(KEY_PINNED_SEARCH)
        lastHomePageKey = sp.getString(KEY_HOME_LAST_PAGE, null)?.takeIf { it.isNotBlank() }?.let(::normalizeHomeKey)
    }

    fun displayLabel(key: String, fallback: String): String =
        homeAliases[key]?.takeIf { it.isNotBlank() } ?: fallback

    fun setSourceAlias(key: String, alias: String?) {
        val clean = alias?.trim().orEmpty().take(24)
        val next = LinkedHashMap(homeAliases)
        if (clean.isEmpty()) next.remove(key) else next[key] = clean
        homeAliases = next
        writeStringMap(KEY_HOME_ALIASES, next)
    }

    fun setHomeAliasesBulk(incoming: Map<String, String>) {
        if (incoming.isEmpty()) return
        val next = LinkedHashMap(homeAliases)
        incoming.forEach { (k, v) ->
            val nk = normalizeHomeKey(k)
            val cv = v.trim().take(24)
            if (nk.isNotEmpty() && cv.isNotEmpty()) next[nk] = cv
        }
        homeAliases = next
        writeStringMap(KEY_HOME_ALIASES, next)
    }

    @Synchronized
    fun createFolder(
        name: String,
        icon: String = "folder",
        sourceKeys: List<String>,
        locked: Boolean = false,
        insertNearKey: String? = null,
        adult: Boolean = false,
        confirmedSourceKeys: List<String> = emptyList(),
        movePlan: Map<String, Set<String>> = emptyMap(),
    ): HomeFolder {
        val cleanName = name.trim().take(20).ifEmpty { "新建文件夹" }
        val normKeys = sourceKeys.map(::normalizeHomeKey).filter { it.isNotBlank() }.distinct()
        val normKeySet = normKeys.toSet()
        val confirmed = confirmedSourceKeys.map(::normalizeHomeKey).filter { it in normKeySet }.distinct()
        val normalizedMovePlan = movePlan.mapKeys { normalizeHomeKey(it.key) }.filterKeys { it in normKeySet }
        check(movePlanMatchesCurrentOwners(null, normKeySet, emptySet(), normalizedMovePlan)) {
            "Folder source ownership changed; a new confirmation is required."
        }
        val fid = "f_" + java.util.UUID.randomUUID().toString().replace("-", "").take(8)
        val cleanedExisting = homeFolders.mapNotNull { f ->
            val remove = normalizedMovePlan.filterValues { f.id in it }.keys
            val remaining = f.sourceKeys.filterNot { it in remove }
            if (remaining.isEmpty()) null else f.copy(
                sourceKeys = remaining,
                confirmedSourceKeys = f.confirmedSourceKeys.filterNot { it in remove },
                lastActiveKey = f.lastActiveKey?.takeIf { it in remaining } ?: remaining.first(),
            )
        }
        val folder = HomeFolder(id = fid, name = cleanName, icon = icon, sourceKeys = normKeys, lastActiveKey = normKeys.firstOrNull(), locked = locked, adult = adult, confirmedSourceKeys = confirmed)
        val nextFolders = cleanedExisting + folder
        if (locked) unlockedFolderIds = unlockedFolderIds - fid
        publishHomeFolders(nextFolders)
        setHomeHiddenBatch(normKeys, false)

        val token = "folder:$fid"
        val curOrder = homeOrder.toMutableList()
        val idx = insertNearKey?.let { curOrder.indexOf(it) } ?: -1
        if (idx >= 0) curOrder.add(idx, token) else curOrder.add(0, token)
        homeOrder = curOrder
        writeStringList(KEY_HOME_ORDER, curOrder)
        return folder
    }

    /** Creates from the folder editor only when its confirmed owner snapshot is still current. */
    @Synchronized
    fun tryCreateFolderWithMovePlan(
        name: String,
        icon: String = "folder",
        sourceKeys: List<String>,
        locked: Boolean = false,
        insertNearKey: String? = null,
        adult: Boolean = false,
        confirmedSourceKeys: List<String> = emptyList(),
        movePlan: Map<String, Set<String>> = emptyMap(),
    ): HomeFolder? {
        val normKeys = sourceKeys.map(::normalizeHomeKey).filter { it.isNotBlank() }.distinct()
        val normalizedMovePlan = movePlan.mapKeys { normalizeHomeKey(it.key) }.filterKeys { it in normKeys }
        if (!movePlanMatchesCurrentOwners(null, normKeys.toSet(), emptySet(), normalizedMovePlan)) return null
        return createFolder(name, icon, sourceKeys, locked, insertNearKey, adult, confirmedSourceKeys, movePlan)
    }

    @Synchronized
    fun updateFolder(updated: HomeFolder, movePlan: Map<String, Set<String>> = emptyMap()): Boolean {
        val currentFolder = homeFolders.firstOrNull { it.id == updated.id } ?: return false
        val normKeys = updated.sourceKeys.map(::normalizeHomeKey).filter { it.isNotBlank() }.distinct()
        if (normKeys.isEmpty()) {
            dissolveFolder(updated.id, foldMembers = false)
            return true
        }
        val normKeySet = normKeys.toSet()
        val confirmed = updated.confirmedSourceKeys.map(::normalizeHomeKey).filter { it in normKeySet }.distinct()
        val normalizedMovePlan = movePlan.mapKeys { normalizeHomeKey(it.key) }.filterKeys { it in normKeySet }
        if (!movePlanMatchesCurrentOwners(
                updated.id,
                normKeySet,
                currentFolder.sourceKeys.map(::normalizeHomeKey).toSet(),
                normalizedMovePlan,
            )
        ) return false
        val cleanName = updated.name.trim().take(20).ifEmpty { "文件夹" }
        val resolvedLast = updated.lastActiveKey?.let(::normalizeHomeKey)?.takeIf { it in normKeys } ?: normKeys.first()
        val next = homeFolders.mapNotNull { f ->
            if (f.id == updated.id) {
                updated.copy(name = cleanName, sourceKeys = normKeys, confirmedSourceKeys = confirmed, lastActiveKey = resolvedLast)
            } else {
                val remove = normalizedMovePlan.filterValues { f.id in it }.keys
                val rem = f.sourceKeys.filterNot { it in remove }
                if (rem.isEmpty()) null else f.copy(
                    sourceKeys = rem,
                    confirmedSourceKeys = f.confirmedSourceKeys.filterNot { it in remove },
                    lastActiveKey = f.lastActiveKey?.takeIf { it in rem } ?: rem.first(),
                )
            }
        }
        val savedFolders = if (updated.adult) {
            confirmUniqueAdultFolderSourceKeys(next, setOf(updated.id))
        } else next
        if (updated.locked) unlockedFolderIds = unlockedFolderIds - updated.id
        publishHomeFolders(savedFolders)
        setHomeHiddenBatch(normKeys, false)
        return true
    }

    @Synchronized
    fun replaceFoldersFromSync(folders: List<HomeFolder>) {
        val normalized = folders.mapNotNull { f ->
            val keys = f.sourceKeys.map(::normalizeHomeKey).filter { it.isNotBlank() }.distinct()
            if (keys.isEmpty()) null else f.copy(
                name = f.name.trim().take(20).ifEmpty { "文件夹" },
                sourceKeys = keys,
                confirmedSourceKeys = f.confirmedSourceKeys.map(::normalizeHomeKey).filter { it in keys }.distinct(),
                lastActiveKey = f.lastActiveKey?.let(::normalizeHomeKey)?.takeIf { it in keys } ?: keys.first(),
            )
        }
        // Old sync snapshots may carry an explicit empty confirmation array; migrate only unique adult-folder sources.
        val migrated = confirmUniqueAdultFolderSourceKeys(normalized)
        // 空列表也照写：同步结果里没有文件夹即表示全部删除
        publishHomeFolders(migrated)
    }

    @Synchronized
    fun moveSourceToFolder(sourceKey: String, folderId: String) {
        val norm = normalizeHomeKey(sourceKey)
        if (homeFolders.none { it.id == folderId }) return
        val next = homeFolders.mapNotNull { f ->
            if (f.id == folderId) {
                val keys = (f.sourceKeys.filterNot { it == norm } + norm).distinct()
                f.copy(sourceKeys = keys, confirmedSourceKeys = (f.confirmedSourceKeys + norm).distinct(), lastActiveKey = norm)
            } else {
                val rem = f.sourceKeys.filterNot { it == norm }
                if (rem.isEmpty()) null else f.copy(sourceKeys = rem, confirmedSourceKeys = f.confirmedSourceKeys.filterNot { it == norm }, lastActiveKey = f.lastActiveKey?.takeIf { it in rem } ?: rem.first())
            }
        }
        publishHomeFolders(next)
        setHomeHidden(norm, false)
    }

    @Synchronized
    fun removeSourceFromFolder(sourceKey: String) {
        val norm = normalizeHomeKey(sourceKey)
        val next = homeFolders.mapNotNull { f ->
            if (norm !in f.sourceKeys) f
            else {
                val rem = f.sourceKeys.filterNot { it == norm }
                if (rem.isEmpty()) null else f.copy(
                    sourceKeys = rem,
                    confirmedSourceKeys = f.confirmedSourceKeys.filterNot { it == norm },
                    lastActiveKey = f.lastActiveKey?.takeIf { it in rem } ?: rem.first(),
                )
            }
        }
        if (next != homeFolders) {
            val aliveTokens = next.map { "folder:${it.id}" }.toSet()
            publishHomeFolders(next)
            val cleanedOrder = homeOrder.filter { !it.startsWith("folder:") || it in aliveTokens }
            if (cleanedOrder != homeOrder) {
                homeOrder = cleanedOrder
                writeStringList(KEY_HOME_ORDER, cleanedOrder)
            }
        }
    }

    @Synchronized
    fun setFolderLastActive(folderId: String, sourceKey: String) {
        val norm = normalizeHomeKey(sourceKey)
        val currentFolder = homeFolders.firstOrNull { it.id == folderId } ?: return
        if (norm !in currentFolder.sourceKeys) return
        val next = homeFolders.map { f ->
            if (f.id == folderId && f.lastActiveKey != norm) f.copy(lastActiveKey = norm) else f
        }
        if (next != homeFolders) {
            homeFolders = next
            writeFolders(next)
        }
    }

    @Synchronized
    fun saveLastHomePageKey(key: String) {
        if (key.isBlank()) { clearLastHomePageKey(); return }
        val norm = normalizeHomeKey(key)
        if (norm.isBlank() || norm == lastHomePageKey) return
        lastHomePageKey = norm
        sp.edit().putString(KEY_HOME_LAST_PAGE, norm).apply()
    }

    @Synchronized
    fun clearLastHomePageKey() {
        if (lastHomePageKey == null) return
        lastHomePageKey = null
        sp.edit().remove(KEY_HOME_LAST_PAGE).apply()
    }

    @Synchronized
    fun dissolveFolder(folderId: String, foldMembers: Boolean = false) {
        val target = homeFolders.firstOrNull { it.id == folderId } ?: return
        val next = homeFolders.filterNot { it.id == folderId }
        unlockedFolderIds = unlockedFolderIds - folderId
        publishHomeFolders(next)
        val token = "folder:$folderId"
        val curOrder = homeOrder.toMutableList()
        val pos = curOrder.indexOf(token)
        if (pos >= 0) {
            curOrder.removeAt(pos)
            val toInsert = target.sourceKeys.filterNot { it in curOrder }
            curOrder.addAll(pos.coerceAtMost(curOrder.size), toInsert)
            homeOrder = curOrder
            writeStringList(KEY_HOME_ORDER, curOrder)
        }
        if (foldMembers) setHomeHiddenBatch(target.sourceKeys, true)
    }

    private fun movePlanMatchesCurrentOwners(
        targetFolderId: String?,
        targetKeys: Set<String>,
        previouslyOwnedTargetKeys: Set<String>,
        normalizedMovePlan: Map<String, Set<String>>,
    ): Boolean {
        val keysToCheck = (targetKeys - previouslyOwnedTargetKeys) + normalizedMovePlan.keys
        return keysToCheck.all { key ->
            val currentOwners = homeFolders.asSequence()
                .filter { it.id != targetFolderId && key in it.sourceKeys }
                .map { it.id }
                .toSet()
            currentOwners == normalizedMovePlan[key].orEmpty()
        }
    }

    fun markFolderUnlocked(folderId: String, unlocked: Boolean = true) {
        unlockedFolderIds = if (unlocked) unlockedFolderIds + folderId else unlockedFolderIds - folderId
    }

    fun relockFolders() {
        if (unlockedFolderIds.isNotEmpty()) unlockedFolderIds = emptySet()
    }

    fun pinTopBarToken(token: String, visibleTokens: List<String>) {
        val next = listOf(token) + visibleTokens.filterNot { it == token }
        if (!token.startsWith("folder:")) setHomeHidden(token, false)
        updateHomeOrder(next)
    }

    fun isPinnedSearch(sourceKey: String): Boolean = sourceKey in pinnedSearchSources

    fun togglePinnedSearch(sourceKey: String) {
        val next = if (sourceKey in pinnedSearchSources) pinnedSearchSources - sourceKey else listOf(sourceKey) + pinnedSearchSources
        pinnedSearchSources = next
        writeStringList(KEY_PINNED_SEARCH, next)
    }

    fun setPinnedSearchSourcesBulk(list: List<String>) {
        pinnedSearchSources = list.distinct()
        writeStringList(KEY_PINNED_SEARCH, pinnedSearchSources)
    }

    private fun readFolders(): List<HomeFolder> = runCatching {
        val raw = org.json.JSONArray(sp.getString(KEY_HOME_FOLDERS, "[]") ?: "[]")
        val parsed = parseHomeFoldersWithoutMigration(raw)
        val migrated = confirmUniqueAdultFolderSourceKeys(parsed)
        val hasLegacyAdultFolder = (0 until raw.length()).any { index ->
            raw.optJSONObject(index)?.let { it.optBoolean("adult", false) && !it.has("confirmedSourceKeys") } == true
        }
        if (hasLegacyAdultFolder || migrated != parsed) writeFolders(migrated)
        migrated
    }.getOrDefault(emptyList())

    private fun writeFolders(list: List<HomeFolder>) {
        sp.edit().putString(KEY_HOME_FOLDERS, homeFoldersToJson(list).toString()).apply()
    }

    private fun readStringMap(key: String): Map<String, String> = runCatching {
        val obj = org.json.JSONObject(sp.getString(key, "{}") ?: "{}")
        val out = LinkedHashMap<String, String>()
        val iter = obj.keys()
        while (iter.hasNext()) {
            val k = iter.next()
            val v = obj.optString(k).trim()
            if (k.isNotBlank() && v.isNotBlank()) out[normalizeHomeKey(k)] = v
        }
        out
    }.getOrDefault(emptyMap())

    private fun writeStringMap(key: String, map: Map<String, String>) {
        val obj = org.json.JSONObject()
        map.forEach { (k, v) -> obj.put(k, v) }
        sp.edit().putString(key, obj.toString()).apply()
    }

    private fun readRawStringMap(key: String): Map<String, String> = runCatching {
        val obj = org.json.JSONObject(sp.getString(key, "{}") ?: "{}")
        LinkedHashMap<String, String>().apply {
            val iter = obj.keys()
            while (iter.hasNext()) {
                val mapKey = iter.next()
                val value = obj.optString(mapKey)
                if (mapKey.isNotBlank() && value.isNotEmpty()) put(mapKey, value)
            }
        }
    }.getOrDefault(emptyMap())

    private fun writeRawStringMap(key: String, map: Map<String, String>) {
        val obj = org.json.JSONObject()
        map.forEach { (mapKey, value) -> obj.put(mapKey, value) }
        sp.edit().putString(key, obj.toString()).apply()
    }

    companion object {
        private const val KEY_HOME_ORDER = "stv.home.sourceOrder"
        private const val KEY_HOME_HIDDEN = "stv.home.hiddenSources"
        internal const val KEY_HOME_FOLDERS = "stv.home.folders"
        private const val KEY_HOME_ALIASES = "stv.home.sourceAliases"
        private const val KEY_HOME_LAST_PAGE = "stv.home.lastPageKey"
        private const val KEY_PINNED_SEARCH = "stv.search.pinnedSources"
        const val KEY_AUTO_REFRESH_SUBS = "stv.plugins.autoRefreshSubs"
        const val KEY_LAST_AUTO_REFRESH_SUBS_AT = "stv.plugins.lastAutoRefreshSubsAt"
        const val KEY_BOTTOM_TAB_ORDER = "stv.home.bottomTabOrder"
        const val KEY_BOTTOM_TAB_LABELS = "stv.home.bottomTabLabels"

        fun normalizeHomeKey(raw: String): String {
            val t = raw.trim()
            if (t.startsWith("folder:")) return t
            if (t.startsWith("site:")) return t.removePrefix("site:")
            if (t.startsWith("builtin:")) return t.removePrefix("builtin:")
            if (t.startsWith("plugin:") || t.startsWith("cms:")) return t
            // Huangguo is a built-in HomeSource; keep it distinct from explicit plugin:huangguo.
            if (t in setOf("hongguo", "huangguo", "channels", "manga", "novel", "music")) return t
            if (t.startsWith("cms_")) return "cms:$t"
            return "plugin:$t"
        }

        internal fun parseHomeFolders(arr: org.json.JSONArray): List<HomeFolder> =
            confirmUniqueAdultFolderSourceKeys(parseHomeFoldersWithoutMigration(arr))

        internal fun parseHomeFoldersWithoutMigration(arr: org.json.JSONArray): List<HomeFolder> = buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id").trim()
                val name = o.optString("name").trim()
                if (id.isEmpty() || name.isEmpty()) continue
                val keys = o.optJSONArray("sourceKeys")?.let { sourceKeys ->
                    (0 until sourceKeys.length()).mapNotNull { sourceKeys.optString(it).takeIf(String::isNotBlank)?.let(::normalizeHomeKey) }.distinct()
                }.orEmpty()
                if (keys.isEmpty()) continue
                val last = o.optString("lastActiveKey").takeIf(String::isNotBlank)?.let(::normalizeHomeKey)
                add(HomeFolder(
                    id = id,
                    name = name,
                    icon = o.optString("icon", "folder").ifBlank { "folder" },
                    sourceKeys = keys,
                    lastActiveKey = last ?: keys.first(),
                    locked = o.optBoolean("locked", false),
                    adult = o.optBoolean("adult", false),
                    confirmedSourceKeys = o.optJSONArray("confirmedSourceKeys")?.let { confirmed ->
                        (0 until confirmed.length()).mapNotNull { confirmed.optString(it).takeIf(String::isNotBlank)?.let(::normalizeHomeKey) }
                            .filter { it in keys }.distinct()
                    }.orEmpty(),
                ))
            }
        }

        internal fun homeFoldersToJson(folders: List<HomeFolder>): org.json.JSONArray = org.json.JSONArray().apply {
            folders.forEach { f ->
                put(org.json.JSONObject()
                    .put("id", f.id)
                    .put("name", f.name)
                    .put("icon", f.icon)
                    .put("sourceKeys", org.json.JSONArray(f.sourceKeys))
                    .put("lastActiveKey", f.lastActiveKey ?: "")
                    .put("locked", f.locked)
                    .put("adult", f.adult)
                    .put("confirmedSourceKeys", org.json.JSONArray(f.confirmedSourceKeys.filter { it in f.sourceKeys }.distinct())))
            }
        }
    }

    fun playerDeviceOverride(): Pair<String, String>? {
        val s = sp.getString("hg.purePlayerDevice", null) ?: return null
        val p = s.split(",", limit = 2).map { it.trim() }
        return if (p.size == 2 && p[0].isNotEmpty() && p[1].isNotEmpty()) p[0] to p[1] else null
    }

    fun setPlayerDeviceOverride(did: String?, iid: String?) {
        if (did.isNullOrBlank() || iid.isNullOrBlank()) sp.edit().remove("hg.purePlayerDevice").apply()
        else sp.edit().putString("hg.purePlayerDevice", "$did,$iid").apply()
    }

    /** Developer option: let the player/media download follow the system proxy (default off = iOS parity). */
    var playerUsesSystemProxy: Boolean
        get() = sp.getBoolean("dev.playerSystemProxy", false)
        set(v) { sp.edit().putBoolean("dev.playerSystemProxy", v).apply(); app.iduanju.core.hongguo.HGNet.playerUsesSystemProxy = v }

    var adStripEnabled: Boolean
        get() = sp.getBoolean("stv.hls.adstrip", sp.getBoolean("adStrip", true))
        set(v) { sp.edit().putBoolean("stv.hls.adstrip", v).apply() }

    var prefetchEnabled: Boolean
        get() = sp.getBoolean("prefetchEnabled", true)
        set(v) { sp.edit().putBoolean("prefetchEnabled", v).apply() }

    var playbackCacheMB: Int
        get() = sp.getInt("playbackCacheMB", 600).coerceIn(100, 2000)
        set(v) { sp.edit().putInt("playbackCacheMB", v.coerceIn(100, 2000)).apply() }

    /** 同时下载的集数上限（默认 5，1..10）；无已保存值（含从 1.1.5 升级的首开）取默认。 */
    var downloadParallelEpisodes: Int
        get() = DownloadParallelPrefs.clampParallelEpisodes(
            sp.getInt("downloadParallelEpisodes", DownloadParallelPrefs.DEFAULT_PARALLEL_EPISODES),
        )
        set(v) {
            sp.edit().putInt("downloadParallelEpisodes", DownloadParallelPrefs.clampParallelEpisodes(v)).apply()
        }

    /** 每集下载线程数（默认 16，1..32）；只作用于新启动的任务，HLS 分片并发拉取。 */
    var downloadThreadsPerEpisode: Int
        get() = DownloadParallelPrefs.clampThreadsPerEpisode(
            sp.getInt("downloadThreadsPerEpisode", DownloadParallelPrefs.DEFAULT_THREADS_PER_EPISODE),
        )
        set(v) {
            sp.edit().putInt("downloadThreadsPerEpisode", DownloadParallelPrefs.clampThreadsPerEpisode(v)).apply()
        }

    var danmakuArea: Float
        get() = sp.getFloat("danmakuArea", 1f / 3f)
        set(v) { sp.edit().putFloat("danmakuArea", v).apply() }
}
