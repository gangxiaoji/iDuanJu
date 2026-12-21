package app.iduanju.ui.home

import app.iduanju.data.HomeFolder
import app.iduanju.data.HomeFolderPlaybackOrigin
import app.iduanju.data.LibraryStore
import app.iduanju.data.WatchProgress
import app.iduanju.data.visibleHistoryForAdultFolderIds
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
            unlocked = !unlocked
            tapTimes.clear()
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

internal fun adultHomeFolderIds(folders: List<HomeFolder>): Set<String> =
    folders.asSequence().filter { it.adult }.map { it.id }.toSet()

/** Hides rows only when their exact folder ID is currently explicitly marked 18+. */
internal fun visibleHistoryForHome(
    history: List<WatchProgress>,
    adultUnlocked: Boolean,
    adultFolderIds: Set<String>,
): List<WatchProgress> = visibleHistoryForAdultFolderIds(history, adultFolderIds, adultUnlocked)

/** A locked adult folder never invokes its history loader. */
internal fun adultFolderHistory(
    adultUnlocked: Boolean,
    folderId: String,
    loader: () -> List<WatchProgress>,
): List<WatchProgress> = if (!adultUnlocked) emptyList() else loader().filter { it.homeGroupId == folderId }

/** Ordinary shelves remain usable; adult shelves are scoped and lazy until the process-local gate opens. */
internal fun historyForHomeFolder(
    folderId: String?,
    folderAdult: Boolean,
    adultUnlocked: Boolean,
    adultFolderIds: Set<String>,
    loader: () -> List<WatchProgress>,
): List<WatchProgress> = if (folderAdult) {
    if (folderId.isNullOrBlank()) emptyList() else adultFolderHistory(adultUnlocked, folderId, loader)
} else {
    visibleHistoryForHome(loader(), adultUnlocked, adultFolderIds)
}

/** Shared history surfaces call this accessor; locked adult partitions are not loaded or observed. */
internal fun LibraryStore.visibleHomeHistory(): List<WatchProgress> =
    visibleHistory(adultHomeFolderIds(IdjApp.instance.settings.homeFolders), HomeAdultAccess.state.unlocked)

/** Continue-watching UI has a dedicated exact-folder-ID filter, including pre-marking rows. */
internal fun LibraryStore.visibleHomeContinueWatching(
    folderId: String? = null,
    folderAdult: Boolean = false,
): List<WatchProgress> = visibleContinueWatching(
    adultHomeFolderIds(IdjApp.instance.settings.homeFolders),
    HomeAdultAccess.state.unlocked,
    folderId,
    folderAdult,
)

/** Single-record reads used by UI share the same exact-folder-ID gate as history lists. */
internal fun LibraryStore.visibleHomeProgress(seriesId: String): WatchProgress? =
    visibleProgress(adultHomeFolderIds(IdjApp.instance.settings.homeFolders), HomeAdultAccess.state.unlocked, seriesId)

/** Folder-scoped player/detail reads use current adult-folder IDs, including pre-marking rows. */
internal fun LibraryStore.progressForHomeFolder(
    seriesId: String,
    origin: HomeFolderPlaybackOrigin?,
): WatchProgress? = progressForFolder(
    seriesId,
    origin,
    HomeAdultAccess.state.unlocked,
    adultHomeFolderIds(IdjApp.instance.settings.homeFolders),
)

internal fun LibraryStore.clearVisibleHomeHistory(
    adultUnlocked: Boolean = HomeAdultAccess.state.unlocked,
    adultFolderIds: Set<String> = adultHomeFolderIds(IdjApp.instance.settings.homeFolders),
) {
    clearHistory(
        keepAdultPartitions = !adultUnlocked,
        preserveOrdinaryHistoryFolderIds = if (adultUnlocked) emptySet() else adultFolderIds,
    )
}
