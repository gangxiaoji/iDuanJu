package app.iduanju.ui.downloads

import app.iduanju.data.VideoDownloadState
import app.iduanju.data.VideoDownloadTask
import app.iduanju.data.seasonMergeBaseKey
import app.iduanju.data.sourceKeyOfSid

/**
 * Pure grouping for Download Management: one series row per viewer-visible
 * drama, episodes ascending inside that drama's page.
 *
 * A download task's `vid` is per-episode (and can differ again across season
 * entries), so it must never be part of the series identity — the 1.1.4
 * grouping keyed on `sid + vid` and split one drama into one header per
 * episode (boss screenshot 21:45: same title/cover, ep1 and ep2 each got
 * their own "已完成 0/1 集" header). The identity here mirrors the history
 * merge rule in LibraryStore: same source + same season-stripped base title
 * is one series; titles that cannot merge fall back to the exact sid.
 * Kept free of Compose/Android so ordering and visibility are unit-testable.
 */

/** Tasks the locked adult folder must not leak: hidden entirely while locked. */
fun visibleDownloadTasks(
    tasks: List<VideoDownloadTask>,
    adultUnlocked: Boolean,
    adultFolderIds: Set<String>,
): List<VideoDownloadTask> = tasks.filter {
    adultUnlocked || (!it.homeFolderAdult && it.homeFolderId !in adultFolderIds)
}

/**
 * Viewer-visible series identity for one task/detail: `source + base title`
 * when the title can merge across seasons (history rule), else the exact sid.
 * Deliberately never uses vid/episode fields.
 */
fun downloadSeriesKey(sid: String, title: String): String {
    val base = seasonMergeBaseKey(title)
    return if (base != null) "series\u0000" + sourceKeyOfSid(sid) + "\u0000" + base
    else "sid\u0000" + sid
}

/**
 * Series key for a detail/player sid. [titleHint] (the loaded detail title)
 * wins; otherwise the title stored on any task of that exact sid is used, so
 * the key still matches the outer row even before the detail finishes loading.
 */
fun downloadSeriesKeyForSid(
    tasks: List<VideoDownloadTask>,
    sid: String,
    titleHint: String = "",
): String {
    val title = titleHint.takeIf { it.isNotBlank() }
        ?: effectiveTitlesBySid(tasks)[sid].orEmpty()
    return downloadSeriesKey(sid, title)
}

/**
 * Newest non-blank title stored for each exact sid. A task whose own title is
 * blank (older/partial records) must still join the group of its titled
 * siblings on the same sid instead of falling back to the sid-only key while
 * they use the series key — that split is what failed
 * headerFieldsComeFromNewestNonBlankTask.
 */
private fun effectiveTitlesBySid(tasks: List<VideoDownloadTask>): Map<String, String> =
    tasks.filter { it.title.isNotBlank() }
        .groupBy { it.sid }
        .mapValues { (_, list) ->
            list.sortedWith(
                compareByDescending<VideoDownloadTask> { it.updatedAt }
                    .thenByDescending { it.createdAt }
                    .thenByDescending { it.id },
            ).first().title
        }

/** Series key for one task, borrowing its sid's effective title when its own is blank. */
private fun taskSeriesKey(task: VideoDownloadTask, effectiveTitlesBySid: Map<String, String>): String {
    val title = task.title.takeIf { it.isNotBlank() } ?: effectiveTitlesBySid[task.sid].orEmpty()
    return downloadSeriesKey(task.sid, title)
}

/** All tasks of one viewer-visible series, episodes ascending. */
fun tasksForSeriesKey(tasks: List<VideoDownloadTask>, seriesKey: String): List<VideoDownloadTask> {
    val effectiveTitles = effectiveTitlesBySid(tasks)
    return tasks.filter { taskSeriesKey(it, effectiveTitles) == seriesKey }
        .sortedWith(compareBy<VideoDownloadTask> { it.ep }.thenBy { it.createdAt }.thenBy { it.id })
}

data class DownloadSeriesGroup(
    val key: String,
    /** Sid of the most recently updated task; playback/download-more act on real sids. */
    val sid: String,
    /** Header fields come from the group's newest non-blank task values. */
    val title: String,
    val cover: String,
    /** Episodes ascending (then creation time), whatever their download state. */
    val tasks: List<VideoDownloadTask>,
) {
    /** Any unfinished task (queued/downloading/paused/failed) puts the row in the front section. */
    val active: Boolean get() = tasks.any { it.state != VideoDownloadState.COMPLETED }
    val totalCount: Int get() = tasks.size
    /** 未完成集数（含等待/下载中/已暂停/失败），与剧内页每集状态逐集对应。 */
    val activeCount: Int get() = tasks.count { it.state != VideoDownloadState.COMPLETED }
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
                return (unfinished.sumOf { it.segmentsDone }.toFloat() / segTotal).toFloat().coerceIn(0f, 1f)
            }
            return null
        }
}

/**
 * Groups [tasks] into one row per viewer-visible series. Active rows come
 * first, completed-only rows after; inside each section rows sort by most
 * recently updated task (newest first). The same drama never appears twice:
 * a mixed row (some episodes done, some still downloading) stays one row in
 * the front section, and different vid/season sids of the same drama merge.
 */
fun groupDownloadTasks(tasks: List<VideoDownloadTask>): List<DownloadSeriesGroup> {
    val effectiveTitles = effectiveTitlesBySid(tasks)
    val bySeries = tasks.groupBy { taskSeriesKey(it, effectiveTitles) }
    val groups = bySeries.map { (key, list) ->
        val ordered = list.sortedWith(
            compareBy<VideoDownloadTask> { it.ep }.thenBy { it.createdAt }.thenBy { it.id },
        )
        val newestFirst = list.sortedWith(
            compareByDescending<VideoDownloadTask> { it.updatedAt }
                .thenByDescending { it.createdAt }
                .thenByDescending { it.id },
        )
        DownloadSeriesGroup(
            key = key,
            sid = newestFirst.firstOrNull()?.sid.orEmpty(),
            title = newestFirst.firstOrNull { it.title.isNotBlank() }?.title.orEmpty(),
            cover = newestFirst.firstOrNull { it.cover.isNotBlank() }?.cover.orEmpty(),
            tasks = ordered,
        )
    }
    return groups.sortedWith(
        compareByDescending<DownloadSeriesGroup> { it.active }
            .thenByDescending { it.latestUpdatedAt }
            .thenBy { it.key },
    )
}
