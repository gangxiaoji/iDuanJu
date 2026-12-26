package app.iduanju.ui.home

import app.iduanju.data.HomeFolder
import app.iduanju.data.HomeFolderPlaybackOrigin
import app.iduanju.data.LibraryStore
import app.iduanju.data.SettingsStore
import app.iduanju.data.confirmedHomeSourceKeyForHistorySid
import app.iduanju.data.sourceKeyOfSid
import app.iduanju.data.WatchProgress
import app.iduanju.data.visibleHistoryForAdultFolderIds
import app.iduanju.data.mergedSeasonHistory
import app.iduanju.IdjApp
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Process-local access gate. A new process always starts locked; this state is never persisted. */
internal class HomeAdultAccessState(
    private val requiredTaps: Int = REQUIRED_TAPS,
    private val windowMillis: Long = WINDOW_MILLIS,
) {
    var unlocked by mutableStateOf(false)
        private set
    private val tapTimes = ArrayList<Long>(requiredTaps)

    fun recordHomeTap(nowMillis: Long) {
        if (tapTimes.lastOrNull()?.let { nowMillis < it } == true) tapTimes.clear()
        tapTimes.removeAll { nowMillis - it > windowMillis }
        tapTimes += nowMillis
        if (tapTimes.size >= requiredTaps) {
            val wasUnlocked = unlocked
            unlocked = !unlocked
            tapTimes.clear()
            if (!wasUnlocked && unlocked) {
                // Adult partitions become readable only now; repair any stock rows
                // misattributed between adult partitions (the startup repair runs
                // locked and deliberately never loads them).
                runCatching {
                    val app = IdjApp.instance
                    app.library.repairMisattributedHistoryRows(app.settings.homeFolders, adultUnlocked = true)
                }
            }
        }
    }

    fun interruptSequence() { tapTimes.clear() }

    private companion object {
        const val REQUIRED_TAPS = 5
        const val WINDOW_MILLIS = 3_000L
    }
}

/** One singleton per process. */
internal object HomeAdultAccess { val state = HomeAdultAccessState() }

internal const val LOCKED_ADULT_HOME_PAGE_KEY = "hidden-adult-folder"

internal fun visibleHomeFolders(folders: List<HomeFolder>, adultUnlocked: Boolean): List<HomeFolder> =
    if (adultUnlocked) folders else folders.filterNot { it.adult }

/**
 * Source keys effectively claimed by a locked adult folder, in folder order:
 * the first folder listing a key owns it (same claim rule as
 * [homeTopBarEntries]), so a key an earlier ordinary folder already claimed
 * stays ordinary, while a key a locked adult folder claimed first is hidden.
 * Empty whenever the adult gate is unlocked.
 */
internal fun lockedAdultClaimedSourceKeys(
    folders: List<HomeFolder>,
    adultUnlocked: Boolean,
): Set<String> {
    if (adultUnlocked) return emptySet()
    val claimed = HashSet<String>()
    val hidden = HashSet<String>()
    for (folder in folders) {
        for (key in folder.sourceKeys) {
            if (claimed.add(key) && folder.adult) hidden += key
        }
    }
    return hidden
}

/**
 * Manageable home pages with locked-adult-claimed sources removed. Ordinary
 * hidden-on-home sources stay (their 已收起 management is the caller's job);
 * only the locked adult folder's effective members disappear, name, counts
 * and search included.
 */
internal fun visibleManageableHomePages(
    allItems: List<HomePageRef>,
    folders: List<HomeFolder>,
    adultUnlocked: Boolean,
): List<HomePageRef> {
    val hidden = lockedAdultClaimedSourceKeys(folders, adultUnlocked)
    if (hidden.isEmpty()) return allItems
    return allItems.filterNot { it.key in hidden }
}

internal fun adultHomeFolderIds(folders: List<HomeFolder>): Set<String> =
    folders.asSequence().filter { it.adult }.map { it.id }.toSet()

internal fun adultHomeFolderSourceKeys(folders: List<HomeFolder>): Set<String> =
    folders.asSequence().filter { it.adult }.flatMap { folder ->
        folder.confirmedSourceKeys.asSequence().filter { key ->
            key in folder.sourceKeys && folders.count { key in it.sourceKeys } == 1
        }
    }.toSet()

internal fun homeFolderSourceKeysForId(folders: List<HomeFolder>, folderId: String?): Set<String> =
    folders.firstOrNull { it.id == folderId }?.let { folder ->
        folder.confirmedSourceKeys.filter { key ->
            key in folder.sourceKeys && folders.count { key in it.sourceKeys } == 1
        }.toSet()
    }.orEmpty()

/**
 * Resolve the playback origin for writes that arrive without an explicit home origin
 * (search, category, library and profile entries). Only the folder that exclusively owns
 * the sid's confirmed source key qualifies; ambiguous or unconfirmed ownership stays
 * unassigned. Downstream persistence still drops adult origins while the gate is locked.
 */
internal fun homeFolderOriginForSeriesId(
    folders: List<HomeFolder>,
    sid: String,
): HomeFolderPlaybackOrigin? {
    val sourceKey = app.iduanju.data.confirmedHomeSourceKeyForHistorySid(
        LibraryStore.normalizePortableSid(sid),
    ) ?: return null
    val owners = folders.filter { folder -> sourceKey in homeFolderSourceKeysForId(folders, folder.id) }
    val owner = owners.singleOrNull() ?: return null
    return HomeFolderPlaybackOrigin(owner.id, owner.adult)
}

/**
 * Resolve the origin a playback-progress write may use. A route/page origin only
 * counts when its folder actually owns this sid's source key: a Continue Watching
 * card tapped on the primary (e.g. hongguo) page carries that page's folder, which
 * does not own a cross-folder record's source, and letting it win rewrites an
 * adult-folder record into an ordinary-folder one that no longer hides when the
 * adult folder locks again. Invalid route origins fall back to the unique
 * confirmed owner (same rule as [homeFolderOriginForSeriesId]), else null so the
 * writer can inherit the stored row's attribution.
 */
internal fun playbackOriginForHistoryWrite(
    folders: List<HomeFolder>,
    sid: String,
    routeOrigin: HomeFolderPlaybackOrigin?,
): HomeFolderPlaybackOrigin? {
    val normalizedSid = LibraryStore.normalizePortableSid(sid)
    val wanted = SettingsStore.normalizeHomeKey(
        confirmedHomeSourceKeyForHistorySid(normalizedSid) ?: sourceKeyOfSid(normalizedSid),
    )
    val routeFolder = routeOrigin?.folderId?.takeIf { it.isNotBlank() }
        ?.let { id -> folders.firstOrNull { it.id == id } }
    if (routeFolder != null &&
        routeFolder.sourceKeys.any { SettingsStore.normalizeHomeKey(it) == wanted }
    ) {
        return HomeFolderPlaybackOrigin(routeFolder.id, routeFolder.adult)
    }
    return homeFolderOriginForSeriesId(folders, sid)
}

/**
 * Folders that do not own this sid's source key. An ordinary-history row attributed to
 * one of these folders cannot be a legitimate watch from that folder's own page; it is
 * the misattributed duplicate a page-folder rewrite used to leave behind.
 */
internal fun misattributedOrdinaryHistoryFolderIds(
    folders: List<HomeFolder>,
    sid: String,
): Set<String> {
    val normalizedSid = LibraryStore.normalizePortableSid(sid)
    val wanted = SettingsStore.normalizeHomeKey(
        confirmedHomeSourceKeyForHistorySid(normalizedSid) ?: sourceKeyOfSid(normalizedSid),
    )
    return folders.asSequence()
        .filter { folder -> folder.sourceKeys.none { SettingsStore.normalizeHomeKey(it) == wanted } }
        .map { it.id }
        .toSet()
}

/** Exact folder IDs take precedence; blank-ID legacy rows use only a confirmed SID/source-key match. */
internal fun visibleHistoryForHome(
    history: List<WatchProgress>,
    adultUnlocked: Boolean,
    adultFolderIds: Set<String>,
    adultFolderSourceKeys: Set<String> = emptySet(),
): List<WatchProgress> = mergedSeasonHistory(visibleHistoryForAdultFolderIds(history, adultFolderIds, adultUnlocked, adultFolderSourceKeys))

/** A locked adult folder never invokes its history loader. */
internal fun adultFolderHistory(
    adultUnlocked: Boolean,
    folderId: String,
    loader: () -> List<WatchProgress>,
    folderSourceKeys: Set<String> = emptySet(),
): List<WatchProgress> = if (!adultUnlocked) emptyList() else loader().filter { row ->
    row.homeGroupId == folderId || (row.homeGroupId.isBlank() &&
        app.iduanju.data.confirmedHomeSourceKeyForHistorySid(row.seriesId)?.let(folderSourceKeys::contains) == true)
}

/** Ordinary shelves remain usable; adult shelves are scoped and lazy until the process-local gate opens. */
internal fun historyForHomeFolder(
    folderId: String?,
    folderAdult: Boolean,
    adultUnlocked: Boolean,
    adultFolderIds: Set<String>,
    loader: () -> List<WatchProgress>,
    adultFolderSourceKeys: Set<String> = emptySet(),
    folderSourceKeys: Set<String> = emptySet(),
): List<WatchProgress> = if (folderAdult) {
    if (folderId.isNullOrBlank()) emptyList() else adultFolderHistory(adultUnlocked, folderId, loader, folderSourceKeys)
} else {
    visibleHistoryForHome(loader(), adultUnlocked, adultFolderIds, adultFolderSourceKeys)
}

/** Shared history surfaces call this accessor; locked adult partitions are not loaded or observed. */
/** Exact-sid consumers (source switching) must see every season row, not the merged display list. */
internal fun LibraryStore.visibleHomeHistoryUnmerged(): List<WatchProgress> =
    visibleHistoryUnmerged(
        adultHomeFolderIds(IdjApp.instance.settings.homeFolders),
        HomeAdultAccess.state.unlocked,
        adultHomeFolderSourceKeys(IdjApp.instance.settings.homeFolders),
    )

internal fun LibraryStore.visibleHomeHistory(): List<WatchProgress> =
    visibleHistory(
        adultHomeFolderIds(IdjApp.instance.settings.homeFolders),
        HomeAdultAccess.state.unlocked,
        adultHomeFolderSourceKeys(IdjApp.instance.settings.homeFolders),
    )

/** Continue-watching UI has a dedicated exact-folder-ID filter, including pre-marking rows. */
internal fun LibraryStore.visibleHomeContinueWatching(
    folderId: String? = null,
    folderAdult: Boolean = false,
): List<WatchProgress> = visibleContinueWatching(
    adultHomeFolderIds(IdjApp.instance.settings.homeFolders),
    HomeAdultAccess.state.unlocked,
    folderId,
    folderAdult,
    adultHomeFolderSourceKeys(IdjApp.instance.settings.homeFolders),
    homeFolderSourceKeysForId(IdjApp.instance.settings.homeFolders, folderId),
)

/** Single-record reads used by UI share the same exact-folder-ID gate as history lists. */
internal fun LibraryStore.visibleHomeProgress(seriesId: String): WatchProgress? =
    visibleProgress(
        adultHomeFolderIds(IdjApp.instance.settings.homeFolders),
        HomeAdultAccess.state.unlocked,
        seriesId,
        adultHomeFolderSourceKeys(IdjApp.instance.settings.homeFolders),
    )

internal data class HomeSourceProgressMatch(
    val progress: WatchProgress,
    val origin: HomeFolderPlaybackOrigin?,
)

/** Resolve a source-switch target only within folders that own its confirmed source key. */
internal fun LibraryStore.visibleHomeProgressForSource(
    seriesId: String,
    currentOrigin: HomeFolderPlaybackOrigin?,
): HomeSourceProgressMatch? {
    val folders = IdjApp.instance.settings.homeFolders
    val folderById = folders.associateBy { it.id }
    val normalizedSid = LibraryStore.normalizePortableSid(seriesId)
    val sourceKey = app.iduanju.data.confirmedHomeSourceKeyForHistorySid(normalizedSid)
    val matchingFolders = sourceKey?.let { key ->
        folders.filter { key in homeFolderSourceKeysForId(folders, it.id) }
    }.orEmpty()
    val rows = visibleHomeHistoryUnmerged().filter { LibraryStore.normalizePortableSid(it.seriesId) == normalizedSid }

    val currentFolderRow = currentOrigin?.folderId?.takeIf { it.isNotBlank() }?.let { folderId ->
        rows.firstOrNull { it.homeGroupId == folderId }
    }
    val sourceFolderRows = rows.filter { row ->
        row.homeGroupId.isNotBlank() && matchingFolders.any { it.id == row.homeGroupId }
    }
    val currentFolder = currentOrigin?.let { folderById[it.folderId] }
    val currentFolderOwnsSource = sourceKey != null && currentFolder?.let {
        sourceKey in homeFolderSourceKeysForId(folders, it.id)
    } == true
    val legacyRow = if (currentFolderOwnsSource || matchingFolders.size == 1) {
        rows.firstOrNull { row ->
            row.homeGroupId.isBlank() && sourceKey != null &&
                app.iduanju.data.confirmedHomeSourceKeyForHistorySid(row.seriesId) == sourceKey
        }
    } else null
    val row = currentFolderRow ?: sourceFolderRows.singleOrNull() ?: legacyRow ?: return null

    val matchedFolder = if (row.homeGroupId.isNotBlank()) folderById[row.homeGroupId] else when {
        currentFolderOwnsSource -> currentFolder
        matchingFolders.size == 1 -> matchingFolders.single()
        else -> null
    }
    val origin = if (row.homeGroupId.isNotBlank()) {
        HomeFolderPlaybackOrigin(row.homeGroupId, matchedFolder?.adult ?: row.homeGroupAdult)
    } else {
        matchedFolder?.let { HomeFolderPlaybackOrigin(it.id, it.adult) } ?: currentOrigin
    }
    return HomeSourceProgressMatch(row, origin)
}

/** Folder-scoped player/detail reads use current adult-folder IDs, including pre-marking rows. */
internal fun LibraryStore.progressForHomeFolder(
    seriesId: String,
    origin: HomeFolderPlaybackOrigin?,
): WatchProgress? = progressForFolder(
    seriesId,
    origin,
    HomeAdultAccess.state.unlocked,
    adultHomeFolderIds(IdjApp.instance.settings.homeFolders),
    adultHomeFolderSourceKeys(IdjApp.instance.settings.homeFolders),
    homeFolderSourceKeysForId(IdjApp.instance.settings.homeFolders, origin?.folderId),
)

internal fun LibraryStore.clearVisibleHomeHistory(
    adultUnlocked: Boolean = HomeAdultAccess.state.unlocked,
    adultFolderIds: Set<String> = adultHomeFolderIds(IdjApp.instance.settings.homeFolders),
    adultFolderSourceKeys: Set<String> = adultHomeFolderSourceKeys(IdjApp.instance.settings.homeFolders),
) {
    clearHistory(
        keepAdultPartitions = !adultUnlocked,
        preserveOrdinaryHistoryFolderIds = if (adultUnlocked) emptySet() else adultFolderIds,
        preserveOrdinaryHistorySourceKeys = if (adultUnlocked) emptySet() else adultFolderSourceKeys,
    )
}
