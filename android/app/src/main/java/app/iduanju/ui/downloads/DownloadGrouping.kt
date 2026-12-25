package app.iduanju.ui.downloads

import app.iduanju.data.VideoDownloadState
import app.iduanju.data.VideoDownloadTask

/**
 * Pure grouping for the Download Management page: one group per series
 * ([VideoDownloadTask.sid] + [VideoDownloadTask.vid]), episodes ascending inside
 * the group, groups that still contain unfinished tasks first, fully completed
 * groups after. Kept free of Compose/Android so ordering and visibility rules
 * are unit-testable.
 */

/** Tasks the locked adult folder must not leak: hidden entirely while locked. */
fun visibleDownloadTasks(
    tasks: List<VideoDownloadTask>,
    adultUnlocked: Boolean,
    adultFolderIds: Set<String>,
): List<VideoDownloadTask> = tasks.filter {
    adultUnlocked || (!it.homeFolderAdult && it.homeFolderId !in adultFolderIds)
}

/** All tasks of one series (used by the detail/player "view this series' downloads" jumps). */
fun tasksForSeries(tasks: List<VideoDownloadTask>, sid: String): List<VideoDownloadTask> =
    tasks.filter { it.sid == sid }

data class DownloadSeriesGroup(
    val key: String,
    val sid: String,
    val vid: String,
    /** Header fields come from the group's tasks themselves (first non-blank wins). */
    val title: String,
    val cover: String,
    /** Episodes ascending (then creation time), whatever their download state. */
    val tasks: List<VideoDownloadTask>,
) {
    /** Any unfinished task (queued/downloading/paused/failed) puts the whole group in the front section. */
    val active: Boolean get() = tasks.any { it.state != VideoDownloadState.COMPLETED }
    val totalCount: Int get() = tasks.size
    val completedCount: Int get() = tasks.count { it.state == VideoDownloadState.COMPLETED }
    val failedCount: Int get() = tasks.count { it.state == VideoDownloadState.FAILED }
    val downloadedBytes: Long get() = tasks.sumOf { it.downloaded }
    /** Sum of known file sizes; only meaningful as a denominator when > 0. */
    val totalBytes: Long get() = tasks.filter { it.total > 0 }.sumOf { it.total }
    val latestUpdatedAt: Long get() = tasks.maxOfOrNull { it.updatedAt } ?: 0L

    /**
     * Overall progress of the unfinished tasks: byte ratio when sizes are known,
     * else HLS segment ratio, else null (indeterminate).
     */
    val activeProgress: Float?
        get() {
            val unfinished = tasks.filter { it.state != VideoDownloadState.COMPLETED }
            if (unfinished.isEmpty()) return null
            val bytes = unfinished.filter { it.total > 0 }
            if (bytes.isNotEmpty()) {
                val done = bytes.sumOf { it.downloaded }.toFloat()
                val all = bytes.sumOf { it.total }.toFloat()
                if (all > 0f) return (done / all).coerceIn(0f, 1f)
            }
            val segTotal = unfinished.sumOf { it.segmentsTotal }
            if (segTotal > 0) {
                return (unfinished.sumOf { it.segmentsDone }.toFloat() / segTotal).coerceIn(0f, 1f)
            }
            return null
        }
}

/**
 * Groups [tasks] by series. Active groups come first, completed groups after;
 * inside each section groups sort by most recently updated task (newest first).
 * The same series never appears twice: a mixed group (some episodes done, some
 * still downloading) stays one group in the front section.
 */
fun groupDownloadTasks(tasks: List<VideoDownloadTask>): List<DownloadSeriesGroup> {
    val bySeries = tasks.groupBy { it.sid + "|" + it.vid }
    val groups = bySeries.map { (key, list) ->
        val ordered = list.sortedWith(compareBy<VideoDownloadTask> { it.ep }.thenBy { it.createdAt })
        DownloadSeriesGroup(
            key = key,
            sid = ordered.firstOrNull()?.sid.orEmpty(),
            vid = ordered.firstOrNull()?.vid.orEmpty(),
            title = ordered.firstOrNull { it.title.isNotBlank() }?.title.orEmpty(),
            cover = ordered.firstOrNull { it.cover.isNotBlank() }?.cover.orEmpty(),
            tasks = ordered,
        )
    }
    return groups.sortedWith(
        compareByDescending<DownloadSeriesGroup> { it.active }
            .thenByDescending { it.latestUpdatedAt }
            .thenBy { it.key },
    )
}
