package app.iduanju.ui.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.iduanju.IdjApp
import app.iduanju.core.hongguo.HGEpisode
import app.iduanju.core.hongguo.HGSeriesDetail
import app.iduanju.data.Catalog
import app.iduanju.data.HomeFolderPlaybackOrigin
import app.iduanju.data.VideoDownloadState
import app.iduanju.data.VideoDownloadStore
import app.iduanju.data.VideoDownloadTask
import app.iduanju.ui.components.GlassBottomSheet
import app.iduanju.ui.components.ButtonTone
import app.iduanju.ui.components.GlassButton
import app.iduanju.ui.components.GlassDialog
import app.iduanju.ui.components.GlassToast
import app.iduanju.ui.components.GlassTextButton
import app.iduanju.ui.components.EpisodeNames
import app.iduanju.ui.components.PosterArt
import app.iduanju.ui.components.dsCard
import app.iduanju.ui.components.ToneChip
import app.iduanju.ui.detail.EpisodeGroups
import app.iduanju.ui.home.adultHomeFolderSourceKeys
import app.iduanju.ui.player.StartLinePlanner
import app.iduanju.ui.player.VideoDownloads
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import app.iduanju.ui.profile.SettingsListPage
import app.iduanju.ui.profile.Group
import app.iduanju.ui.profile.RowDivider
import app.iduanju.ui.components.GlassSlider
import kotlin.math.roundToInt
import app.iduanju.ui.theme.IdjThemeColors

/** One-shot handoff: this drama's download page asks the detail page underneath
 *  to reopen its download sheet (used by the "下载更多集数" button). Both the
 *  representative sid and the viewer-visible series key are carried so season
 *  entries of the same drama still reopen the right detail page. */
object DownloadSheetRequest {
    @Volatile var sid: String? = null
    @Volatile var seriesKey: String? = null
}

private fun formatBytes(n: Long): String = when {
    n >= 1024L * 1024 -> "%.1f MB".format(n / 1048576.0)
    n >= 1024L -> "${n / 1024} KB"
    n > 0 -> "$n B"
    else -> "0 B"
}

private fun kindLabel(kind: String): String = when (kind) {
    "hls" -> "HLS"
    "mp4Cenc" -> "加密流"
    "dash" -> "DASH 双轨"
    "mp4Clear" -> "直链"
    else -> kind
}

private fun statusText(task: VideoDownloadTask): String = when (task.state) {
    VideoDownloadState.QUEUED -> "等待下载"
    VideoDownloadState.DOWNLOADING -> when {
        task.kind == "hls" && task.segmentsTotal > 0 ->
            "分片 ${task.segmentsDone}/${task.segmentsTotal} · 已下 ${formatBytes(task.downloaded)}"
        task.total > 0 -> "已下 ${formatBytes(task.downloaded)} / ${formatBytes(task.total)} · ${(task.progress * 100).toInt()}%"
        task.downloaded > 0 -> "已下 ${formatBytes(task.downloaded)}"
        else -> "下载中…"
    }
    VideoDownloadState.PAUSED ->
        if (task.downloaded > 0) "已暂停 · 已下 ${formatBytes(task.downloaded)}" else "已暂停"
    VideoDownloadState.FAILED -> task.error.ifBlank { "下载失败" }
    VideoDownloadState.COMPLETED ->
        if (task.downloaded > 0) "下载完成 · ${formatBytes(task.downloaded)}" else "下载完成"
}

/** Outer-row summary: the two counts the boss reads at a glance. */
private fun groupCountsSummary(group: DownloadSeriesGroup): String =
    "下载中 ${group.activeCount} 集 · 已完成 ${group.completedCount} 集"

/** Inner-page header summary (counts plus size/progress when known). */
private fun groupHeaderSummary(group: DownloadSeriesGroup): String {
    val parts = ArrayList<String>()
    parts += groupCountsSummary(group)
    if (group.downloadedBytes > 0) parts += formatBytes(group.downloadedBytes)
    if (group.active) {
        val p = group.activeProgress
        parts += if (p != null) "进行中 ${(p * 100).toInt()}%" else "下载中"
    }
    if (group.failedCount > 0) parts += "失败 ${group.failedCount} 集"
    return parts.joinToString(" · ")
}


internal fun downloadPickerLocked(state: VideoDownloadState): Boolean =
    state != VideoDownloadState.FAILED

internal fun downloadPickerStateLabel(state: VideoDownloadState): String = when (state) {
    VideoDownloadState.QUEUED -> "等待下载"
    VideoDownloadState.DOWNLOADING -> "下载中"
    VideoDownloadState.PAUSED -> "已暂停"
    VideoDownloadState.COMPLETED -> "已完成"
    VideoDownloadState.FAILED -> "失败 · 可重选"
}

internal fun downloadPickerExistingStates(
    eps: List<HGEpisode>,
    tasks: List<VideoDownloadTask>,
): Map<Int, VideoDownloadState> {
    if (eps.isEmpty() || tasks.isEmpty()) return emptyMap()
    val byVidEp = tasks.groupBy { it.vid to it.ep }
    val byEp = tasks.groupBy { it.ep }
    val out = LinkedHashMap<Int, VideoDownloadState>()
    eps.forEachIndexed { idx, ep ->
        val cand = byVidEp[ep.vid to ep.ep]?.takeIf { it.isNotEmpty() } ?: byEp[ep.ep].orEmpty()
        val pick = cand.filter { it.state != VideoDownloadState.FAILED }.maxByOrNull { it.updatedAt }
            ?: cand.maxByOrNull { it.updatedAt }
        pick?.let { out[idx] = it.state }
    }
    return out
}

/**
 * Selectable indices in the picker list: everything not locked (1.1.7).
 * FAILED rows stay selectable, already-downloading/waiting/paused/completed
 * rows are locked. 「全选」assigns exactly this set, so it can never create
 * duplicate tasks for locked episodes or count them as new selections.
 */
internal fun downloadPickerSelectableIndices(
    episodeCount: Int,
    lockedIndices: Set<Int>,
): Set<Int> = (0 until episodeCount).filter { it !in lockedIndices }.toSet()

/** Indices that actually create new tasks on confirm: selected minus locked. */
internal fun downloadPickerNewSelection(
    selected: Set<Int>,
    lockedIndices: Set<Int>,
): Set<Int> = selected - lockedIndices

/**
 * Inclusive selectable range between the two taps of 「区间选」 (boss 09:24):
 * tap order does not matter (reverse taps auto-swap), tapping the same
 * episode twice yields just that episode. Locked episodes inside the range
 * (and locked anchors themselves) are positional only — they are never in
 * the returned set, so they never create tasks or inflate the count.
 * FAILED episodes are not locked, hence stay reselectable inside a range.
 */
internal fun downloadPickerRangeSelection(
    startIndex: Int,
    endIndex: Int,
    episodeCount: Int,
    lockedIndices: Set<Int>,
): Set<Int> {
    if (episodeCount <= 0) return emptySet()
    if (startIndex !in 0 until episodeCount || endIndex !in 0 until episodeCount) return emptySet()
    val lo = minOf(startIndex, endIndex)
    val hi = maxOf(startIndex, endIndex)
    return (lo..hi).filter { it !in lockedIndices }.toSet()
}

/** Outcome of one tap while 「区间选」 is armed: first tap only arms the
 *  anchor, second tap completes the range (selection to ADD, anchor cleared).
 *  Tapping the anchor episode itself completes a one-episode range. */
internal data class DownloadPickerRangeTap(
    val addedIndices: Set<Int>,
    val nextAnchor: Int?,
    val rangeComplete: Boolean,
)

internal fun downloadPickerRangeTap(
    anchor: Int?,
    tappedIndex: Int,
    episodeCount: Int,
    lockedIndices: Set<Int>,
): DownloadPickerRangeTap {
    if (episodeCount <= 0 || tappedIndex !in 0 until episodeCount) {
        return DownloadPickerRangeTap(emptySet(), anchor, false)
    }
    if (anchor == null || anchor !in 0 until episodeCount) {
        return DownloadPickerRangeTap(emptySet(), tappedIndex, false)
    }
    return DownloadPickerRangeTap(
        addedIndices = downloadPickerRangeSelection(anchor, tappedIndex, episodeCount, lockedIndices),
        nextAnchor = null,
        rangeComplete = true,
    )
}


/** 「反选」 (boss 10:12 follow-up): flip every selectable episode — checked
 *  selectable episodes uncheck, unchecked selectable episodes (including FAILED
 *  reselectable ones) check. Locked episodes are outside [selectableIndices]
 *  and filtered again here, so they keep their locked display, never count as
 *  new selections and can never create duplicate tasks. */
internal fun downloadPickerInvertedSelection(
    selected: Set<Int>,
    selectableIndices: Set<Int>,
    lockedIndices: Set<Int>,
): Set<Int> = selectableIndices - selected - lockedIndices

/**
 * Download concurrency settings (moved 1.1.7 from SourcesScreen per boss
 * 00:10: they belong on the Download Management page, not duplicated).
 * Defaults/ranges/persistence unchanged: 5 episodes (1-10), 16 threads (1-32).
 * Extracted so screenshot tests render the exact production group.
 */
@Composable
internal fun DownloadSettingsGroup(
    parallelEpisodes: Int,
    threadsPerEpisode: Int,
    onParallelChange: (Int) -> Unit,
    onParallelFinished: (Int) -> Unit,
    onThreadsChange: (Int) -> Unit,
    onThreadsFinished: (Int) -> Unit,
) {
    val c = IdjThemeColors
    Group(
        "下载设置",
        footer = "同时下载集数调大后，排队中的集数会立即开始下载；调小只停止新启动，已在下载的集数不会被中断。线程数只对新开始的任务生效；HLS 按线程数并发拉取分片，直链、加密流与 DASH 双轨的轨道仍是单流下载，多集之间按同时下载集数并行。",
    ) {
        Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("同时下载集数", color = c.text, fontSize = 16.sp, modifier = Modifier.weight(1f))
                Text("$parallelEpisodes 集", color = c.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            GlassSlider(
                parallelEpisodes.toFloat(),
                { onParallelChange(it.roundToInt()) },
                valueRange = 1f..10f,
                steps = 8,
                onValueChangeFinished = { onParallelFinished(parallelEpisodes) },
                label = "同时下载集数",
                valueText = { "${it.roundToInt()} 集" },
            )
        }
        RowDivider()
        Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("每集下载线程数", color = c.text, fontSize = 16.sp, modifier = Modifier.weight(1f))
                Text("$threadsPerEpisode 线程", color = c.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            GlassSlider(
                threadsPerEpisode.toFloat(),
                { onThreadsChange(it.roundToInt()) },
                valueRange = 1f..32f,
                steps = 30,
                onValueChangeFinished = { onThreadsFinished(threadsPerEpisode) },
                label = "每集下载线程数",
                valueText = { "${it.roundToInt()} 线程" },
            )
        }
    }
}

/**
 * Offline-download manager, two levels (boss 21:45 correction):
 * - outer ([seriesKey] == null): one row per drama — cover, name, and
 *   "下载中 X 集 · 已完成 Y 集"; tapping a row opens that drama's page.
 * - inner ([seriesKey] from a row / detail entry / player jump): only that
 *   drama's tasks, episodes ascending, with [focusEp] located and marked.
 * Tasks from a locked adult folder stay completely out of both levels.
 */
@Composable
fun DownloadsScreen(
    onBack: () -> Unit,
    onOpenPlayer: (String, Int, HomeFolderPlaybackOrigin?) -> Unit,
    seriesKey: String? = null,
    focusEp: Int? = null,
    onOpenSeries: (String) -> Unit = {},
) {
    val c = IdjThemeColors
    val ia = IdjApp.instance
    val ctx = LocalContext.current
    LaunchedEffect(Unit) {
        VideoDownloadStore.init(ctx)
        VideoDownloads.backfillCompletedCovers(ctx)
    }
    val tasks by VideoDownloadStore.tasks.collectAsState()
    val adultUnlocked = ia.cms.adultUnlocked
    val adultFolderIds = remember(ia.settings.homeFolders) {
        ia.settings.homeFolders.filter { it.adult }.map { it.id }.toSet()
    }
    val visible = visibleDownloadTasks(tasks, adultUnlocked, adultFolderIds)
    val groups = groupDownloadTasks(visible) { VideoDownloads.effectiveCover(ctx, it) }
    // Watched-episode labels (next-version Telegram feedback): mapped from the
    // same adult-filtered history the shelves use, computed during composition
    // so it stays reactive to the snapshot history list. A locked adult drama
    // is already out of [visible], so it can never gain a watched label.
    val watchedBySeries = downloadWatchedBySeries(
        visible,
        ia.library.visibleHistoryUnmerged(
            adultFolderIds, adultUnlocked,
            adultHomeFolderSourceKeys(ia.settings.homeFolders),
        ),
    )
    val group = seriesKey?.let { key -> groups.firstOrNull { it.key == key } }
    val focusIndex = if (group != null && focusEp != null) {
        group.tasks.indexOfFirst { it.ep == focusEp }
    } else {
        -1
    }
    // Inner page opens already scrolled so the focused episode is on screen
    // (player "查看本集下载" lands on the episode the user is watching).
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = if (group != null && focusIndex >= 0) focusIndex + 1 else 0,
    )
    val pageTitle = group?.title?.takeIf { it.isNotBlank() } ?: "下载管理"
    // Inner-page "下载更多集数" (1.1.6): open this drama's episode picker in place
    // instead of popping to the outer list. The old DownloadSheetRequest handoff
    // only worked when a matching detail page sat underneath; entered from the
    // outer list it popped one level and orphaned the request (boss 22:55).
    val pickerScope = rememberCoroutineScope()
    var pickerOpen by remember(seriesKey) { mutableStateOf(false) }
    var deleteSeriesOpen by remember(seriesKey) { mutableStateOf(false) }
    var pickerLoading by remember(seriesKey) { mutableStateOf(false) }
    var pickerDetail by remember(seriesKey) { mutableStateOf<HGSeriesDetail?>(null) }
    var pickerEps by remember(seriesKey) { mutableStateOf<List<HGEpisode>>(emptyList()) }
    var pickerStartEp by remember(seriesKey) { mutableIntStateOf(1) }
    var downloadParallel by remember { mutableIntStateOf(ia.settings.downloadParallelEpisodes) }
    var downloadThreads by remember { mutableIntStateOf(ia.settings.downloadThreadsPerEpisode) }

    SettingsListPage(pageTitle, onBack, spacing = 12.dp, listState = listState) {
        if (seriesKey == null) {
            item("downloads-settings") {
                DownloadSettingsGroup(
                    parallelEpisodes = downloadParallel,
                    threadsPerEpisode = downloadThreads,
                    onParallelChange = { downloadParallel = it },
                    onParallelFinished = { ia.settings.downloadParallelEpisodes = it },
                    onThreadsChange = { downloadThreads = it },
                    onThreadsFinished = { ia.settings.downloadThreadsPerEpisode = it },
                )
            }
            if (groups.isEmpty()) {
                item("downloads-empty") {
                    Column(Modifier.fillMaxWidth().dsCard(18.dp).padding(20.dp)) {
                        Text("还没有下载任务", color = c.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "在详情页或播放器里选择集数下载后会显示在这里。下载保存在应用专属目录，完成后可离线播放。",
                            color = c.secondary, fontSize = 13.sp, lineHeight = 19.sp,
                        )
                    }
                }
            }
            items(groups, key = { "series-" + it.key }) { g ->
                DownloadSeriesRow(g, watchedBySeries[g.key]) { onOpenSeries(g.key) }
            }
        } else if (group == null) {
            item("downloads-series-empty") {
                Column(Modifier.fillMaxWidth().dsCard(18.dp).padding(20.dp)) {
                    Text("本剧暂无可见下载任务", color = c.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "下载过的集数会显示在这里。如果本剧在锁定的成人文件夹里，解锁后即可见。",
                        color = c.secondary, fontSize = 13.sp, lineHeight = 19.sp,
                    )
                }
            }
        } else {
            item("downloads-series-header") {
                Column(Modifier.fillMaxWidth().dsCard(18.dp).padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (group.cover.isNotBlank()) {
                            PosterArt(group.cover, Modifier.size(44.dp, 58.dp), corner = 8.dp)
                        } else {
                            Box(
                                Modifier.size(44.dp, 58.dp).clip(RoundedCornerShape(8.dp)).background(c.glass),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(kindLabel(group.tasks.firstOrNull()?.kind.orEmpty()), color = c.secondary, fontSize = 11.sp)
                            }
                        }
                        Spacer(Modifier.size(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                group.title.ifBlank { "未命名" },
                                color = c.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(3.dp))
                            Text(
                                groupHeaderSummary(group),
                                color = c.secondary, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            )
                            watchedBySeries[group.key]?.let { watched ->
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    watched.label,
                                    color = c.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        GlassTextButton("删除本剧下载", color = c.favorite) { deleteSeriesOpen = true }
                        GlassTextButton(if (pickerLoading) "加载选集…" else "下载更多集数") {
                            if (!pickerLoading && group.sid.isNotBlank()) {
                                pickerScope.launch {
                                    pickerLoading = true
                                    try {
                                        val detail = Catalog.load(group.sid)
                                        if (detail.isLive) {
                                            GlassToast.show("直播内容不支持下载")
                                        } else {
                                            val lineIndex = StartLinePlanner.chooseIndex(
                                                detail.lines.map { it.id to it.episodes.isNotEmpty() },
                                                null, ia.library.preferredLine(group.sid), false,
                                            )
                                            val eps = detail.lines.getOrNull(lineIndex)?.episodes
                                                ?.takeIf { it.isNotEmpty() } ?: detail.episodes
                                            if (eps.isEmpty()) {
                                                GlassToast.show("暂无可下载集数")
                                            } else {
                                                pickerDetail = detail
                                                pickerEps = eps
                                                pickerStartEp = focusEp
                                                    ?: ia.library.progress(group.sid)?.episodeNumber
                                                    ?: eps.first().ep
                                                pickerOpen = true
                                            }
                                        }
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (_: Exception) {
                                        GlassToast.show("加载集数失败，可稍后再试")
                                    } finally {
                                        pickerLoading = false
                                    }
                                }
                            }
                        }
                    }
                }
            }
            itemsIndexed(group.tasks, key = { _, t -> t.id }) { _, task ->
                DownloadTaskRow(
                    task = task,
                    focused = task.ep == focusEp,
                    watchedEpisode = isWatchedDownloadEpisode(task, watchedBySeries[group.key]),
                    onPause = { VideoDownloads.pause(task.id) },
                    onResume = { VideoDownloads.resume(ctx, task.id) },
                    onDelete = { VideoDownloads.delete(ctx, task.id) },
                    onPlay = {
                        val origin = task.homeFolderId.takeIf { it.isNotBlank() }
                            ?.let { HomeFolderPlaybackOrigin(it, task.homeFolderAdult) }
                        onOpenPlayer(task.sid, task.ep, origin)
                    },
                )
            }
        }
        item("downloads-note") {
            Text(
                "下载文件不占用播放缓存，清理播放缓存不会删除它们；删除单集或整部剧下载会同时删除文件，播放历史不会删除。多码率 HLS 与 DASH 双轨可以下载并离线播放；直播内容不支持下载。",
                color = c.secondary, fontSize = 12.sp, lineHeight = 17.sp,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }

    // Picker opened in place from this drama's inner page: confirm creates tasks
    // and stays here (counts update via the task store), cancel just closes the
    // sheet, and system back from the inner page still returns to the outer list.
    // A locked adult drama never reaches this branch (group stays null), so the
    // picker cannot bypass the lock.
    if (pickerOpen && group != null) {
        val detail = pickerDetail
        DownloadEpisodeSheet(
            sid = group.sid,
            eps = pickerEps,
            startEp = pickerStartEp,
            preferQuality = ia.library.preferredQuality(group.sid),
            onDismiss = { pickerOpen = false },
            onConfirm = { selected ->
                pickerOpen = false
                val originTask = group.tasks.firstOrNull { it.sid == group.sid && it.homeFolderId.isNotBlank() }
                    ?: group.tasks.firstOrNull { it.homeFolderId.isNotBlank() }
                val origin = originTask?.let { HomeFolderPlaybackOrigin(it.homeFolderId, it.homeFolderAdult) }
                val targetTitle = detail?.title?.takeIf { it.isNotBlank() } ?: group.title
                val targetCover = detail?.cover?.takeIf { it.isNotBlank() } ?: group.cover
                val prefer = ia.library.preferredQuality(group.sid)
                pickerScope.launch {
                    val msg = VideoDownloads.enqueueEpisodes(
                        ctx, group.sid, targetTitle, targetCover, selected, origin, false, prefer,
                    )
                    GlassToast.show(msg, long = true)
                }
            },
            existingCount = group.tasks.size,
            existingTasks = group.tasks,
            onViewDownloads = null,
        )
    }

    // Whole-series delete (next-version Telegram feedback): confirm first with
    // the drama name and per-state counts, then stop only this series' tasks
    // and remove its records+files. Playback history stays untouched.
    if (deleteSeriesOpen && group != null) {
        val target = group
        GlassDialog(onDismissRequest = { deleteSeriesOpen = false }, title = "删除本剧下载") {
            DownloadSeriesDeleteConfirmContent(
                group = target,
                onDismiss = { deleteSeriesOpen = false },
                onConfirm = {
                    deleteSeriesOpen = false
                    VideoDownloads.deleteSeries(ctx, target.tasks.map { it.id })
                    GlassToast.show("已删除本剧下载")
                },
            )
        }
    }
}

/**
 * Whole-series delete confirmation body (extracted so screenshot tests render
 * the production copy/buttons without the dialog popup host, same route as
 * the episode-sheet scenes).
 */
@Composable
internal fun DownloadSeriesDeleteConfirmContent(
    group: DownloadSeriesGroup,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val c = IdjThemeColors
    Column(Modifier.fillMaxWidth()) {
        Text("删除本剧下载", color = c.text, fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold)
        Text(
            deleteSeriesConfirmMessage(group),
            color = c.secondary, fontSize = 14.sp, lineHeight = 21.sp,
            modifier = Modifier.padding(top = 8.dp),
        )
        Spacer(Modifier.height(18.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            GlassTextButton("取消", color = c.text, onClick = onDismiss)
            Spacer(Modifier.size(10.dp))
            GlassButton(
                "删除本剧", tone = ButtonTone.Danger,
                shape = RoundedCornerShape(14.dp), onClick = onConfirm,
            )
        }
    }
}

/** One outer-list row per drama: cover + name + live counts; tap to open its page. */
@Composable
private fun DownloadSeriesRow(group: DownloadSeriesGroup, watched: DownloadWatchedInfo? = null, onClick: () -> Unit) {
    val c = IdjThemeColors
    Row(
        Modifier.fillMaxWidth().dsCard(18.dp).clickable(onClick = onClick).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (group.cover.isNotBlank()) {
            PosterArt(group.cover, Modifier.size(44.dp, 58.dp), corner = 8.dp)
        } else {
            Box(
                Modifier.size(44.dp, 58.dp).clip(RoundedCornerShape(8.dp)).background(c.glass),
                contentAlignment = Alignment.Center,
            ) {
                Text(kindLabel(group.tasks.firstOrNull()?.kind.orEmpty()), color = c.secondary, fontSize = 11.sp)
            }
        }
        Spacer(Modifier.size(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                group.title.ifBlank { "未命名" },
                color = c.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                groupCountsSummary(group),
                color = c.secondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (watched != null) {
                Spacer(Modifier.height(3.dp))
                Text(
                    watched.label,
                    color = c.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight, null,
            tint = c.secondary, modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun DownloadTaskRow(
    task: VideoDownloadTask,
    focused: Boolean = false,
    watchedEpisode: Boolean = false,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onDelete: () -> Unit,
    onPlay: () -> Unit,
) {
    val c = IdjThemeColors
    Column(
        Modifier.fillMaxWidth().dsCard(18.dp)
            .then(if (focused) Modifier.border(1.5.dp, c.accent, RoundedCornerShape(18.dp)) else Modifier)
            .padding(14.dp),
    ) {
        val epText = task.epTitle.ifBlank { "第 ${task.ep} 集" }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "$epText · ${task.quality?.takeIf { it.isNotBlank() } ?: "自动画质"} · ${kindLabel(task.kind)}",
                color = c.text, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (focused) {
                Text("本集", color = c.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
            if (watchedEpisode) {
                if (focused) Spacer(Modifier.size(8.dp))
                Text("看到这集", color = c.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Spacer(Modifier.height(3.dp))
        Text(
            statusText(task),
            color = if (task.state == VideoDownloadState.FAILED) c.favorite else c.secondary,
            fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        val showBar = task.state == VideoDownloadState.DOWNLOADING ||
            task.state == VideoDownloadState.QUEUED ||
            (task.state == VideoDownloadState.PAUSED && task.total > 0)
        if (showBar) {
            Spacer(Modifier.height(10.dp))
            val determinate = when {
                task.total > 0 -> task.progress
                task.kind == "hls" && task.segmentsTotal > 0 ->
                    task.segmentsDone.toFloat() / task.segmentsTotal
                task.state == VideoDownloadState.PAUSED -> 0f
                else -> null
            }
            if (determinate != null) {
                LinearProgressIndicator(progress = { determinate.coerceIn(0f, 1f) }, Modifier.fillMaxWidth())
            } else {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            when (task.state) {
                VideoDownloadState.DOWNLOADING, VideoDownloadState.QUEUED ->
                    GlassTextButton("暂停", onClick = onPause)
                VideoDownloadState.PAUSED -> GlassTextButton("继续", onClick = onResume)
                VideoDownloadState.FAILED -> GlassTextButton("重试", onClick = onResume)
                VideoDownloadState.COMPLETED -> GlassTextButton("播放", onClick = onPlay)
            }
            GlassTextButton("删除", color = c.favorite, onClick = onDelete)
        }
    }
}

/** Episode picker for creating download tasks from the detail page / inner download page. */
@Composable
fun DownloadEpisodeSheet(
    sid: String,
    eps: List<HGEpisode>,
    startEp: Int,
    preferQuality: String?,
    onDismiss: () -> Unit,
    onConfirm: (List<HGEpisode>) -> Unit,
    existingCount: Int = 0,
    existingTasks: List<VideoDownloadTask> = emptyList(),
    onViewDownloads: (() -> Unit)? = null,
) {
    GlassBottomSheet(onDismissRequest = onDismiss, title = "下载集数") {
        DownloadEpisodeSheetContent(
            sid = sid, eps = eps, startEp = startEp, preferQuality = preferQuality,
            onDismiss = onDismiss, onConfirm = onConfirm,
            existingCount = existingCount,
            existingStates = downloadPickerExistingStates(eps, existingTasks),
            onViewDownloads = onViewDownloads,
        )
    }
}

/**
 * Sheet body (extracted so screenshot tests can render the production list
 * without the popup host). Opens scrolled to [startEp] with that episode
 * already checked when it is not already downloading; only an unknown
 * episode starts at 1. Episodes with an existing non-FAILED task (1.1.7)
 * render checked and locked with their state label, so 1/2/3 already
 * downloading no longer look selectable; FAILED rows stay selectable.
 * 「全选」勾全部可选集（锁定集不计入），「全不选」只清手动勾选回 0 集，
 * 两者都不改变已有任务。「区间选」点起始、再点结束勾整个区间（可加到已有
 * 手动勾选上，锁定集只作锚点不计入）。「反选」只翻转可选集勾选，锁定集不
 * 动、不计数、不重复建任务，按下清区间锚点。顶部有播放选集同款区间页签行
 * （boss 10:12 追补）：打开停在当前集所在区间并滚到可见，点页签网格滚到
 * 该段起始，手动滚网格不改页签。列表自 1.1.10 起是播放选集同款多列
 * 网格（见 PlayerPanels 的 LazyVerticalGrid），锁定/失败/当前集角标区分状态。
 */
@Composable
internal fun DownloadEpisodeSheetContent(
    sid: String,
    eps: List<HGEpisode>,
    startEp: Int,
    preferQuality: String?,
    onDismiss: () -> Unit,
    onConfirm: (List<HGEpisode>) -> Unit,
    existingCount: Int = 0,
    existingStates: Map<Int, VideoDownloadState> = emptyMap(),
    onViewDownloads: (() -> Unit)? = null,
    // Screenshot-test seeding only (defaults to the production start-episode
    // rule below): lets renders show the after-「全选」/after-「全不选」states.
    initialSelectedIndices: Set<Int>? = null,
    // Screenshot-test seeding only: render 区间选 armed (with its anchor)
    // without driving taps in the rig.
    initialRangeMode: Boolean = false,
    initialRangeAnchor: Int? = null,
) {
    val c = IdjThemeColors
    val lockedIndices = remember(existingStates) {
        existingStates.filterValues { downloadPickerLocked(it) }.keys
    }
    val startIndex = remember(sid, eps, startEp) {
        eps.indexOfFirst { it.ep == startEp }.coerceAtLeast(0)
    }
    var selected by remember(sid, eps, startEp, existingStates, initialSelectedIndices) {
        mutableStateOf(
            when {
                initialSelectedIndices != null ->
                    initialSelectedIndices - lockedIndices
                eps.isEmpty() || startIndex in lockedIndices -> emptySet()
                else -> setOf(startIndex)
            }
        )
    }
    val selectableIndices = remember(eps.size, lockedIndices) {
        downloadPickerSelectableIndices(eps.size, lockedIndices)
    }
    val allSelectableSelected = selectableIndices.isNotEmpty() && selected.containsAll(selectableIndices)
    var rangeMode by remember(sid, eps, startEp, initialRangeMode) {
        mutableStateOf(initialRangeMode)
    }
    var rangeAnchor by remember(sid, eps, startEp, initialRangeAnchor) {
        mutableStateOf(initialRangeAnchor?.takeIf { it in eps.indices })
    }
    val textual = remember(eps) { EpisodeNames.textual(eps) }
    val gridState = rememberLazyGridState(initialFirstVisibleItemIndex = startIndex.coerceAtLeast(0))
    // Range tabs (boss 10:12 follow-up, same 30-episode segments as the playback
    // picker): opening lands on the current episode's segment and the tab row
    // scrolls it into view; tapping a tab scrolls the grid to that segment's
    // first episode. Manual grid scrolling keeps the existing locate semantics
    // (the tab does not chase the grid).
    val pickerRanges = remember(eps.size) { EpisodeGroups.ranges(eps.size) }
    var rangeTab by remember(sid, eps, startEp) {
        mutableIntStateOf(EpisodeGroups.indexOfEpisode(eps.size, startIndex))
    }
    val rangeTabState = rememberLazyListState()
    val pickerScope = rememberCoroutineScope()
    LaunchedEffect(rangeTab, pickerRanges.size) {
        if (pickerRanges.isNotEmpty()) {
            rangeTabState.animateScrollToItem(rangeTab.coerceIn(0, pickerRanges.lastIndex))
        }
    }
    Column(Modifier.fillMaxWidth().padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            "画质跟随播放器偏好：${preferQuality?.takeIf { it.isNotBlank() } ?: "自动"} · 保存到应用专属目录，完成后可离线播放。多码率 HLS 按偏好画质选变体下载，DASH 双轨可下载；直播不支持下载。",
            color = c.secondary, fontSize = 12.sp, lineHeight = 17.sp,
        )
        if (existingCount > 0 && onViewDownloads != null) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                GlassTextButton("查看本剧下载（$existingCount 集）", onClick = onViewDownloads)
            }
        }
        if (eps.isEmpty()) {
            Text("暂无可下载集数", color = c.secondary, fontSize = 14.sp)
        } else {
            // 「全选」only checks selectable episodes (undownloaded + FAILED
            // reselectable); locked rows keep their checked+greyed display and
            // are never added to the new-task count. 「全不选」only clears this
            // manual selection (including the pre-checked start episode); it
            // never cancels or alters existing download tasks.
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Start,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GlassTextButton(
                    "全选",
                    enabled = selectableIndices.isNotEmpty() && !allSelectableSelected,
                ) {
                    rangeMode = false
                    rangeAnchor = null
                    selected = selectableIndices
                }
                GlassTextButton(
                    "全不选",
                    color = c.secondary,
                    enabled = selected.isNotEmpty(),
                ) {
                    rangeMode = false
                    rangeAnchor = null
                    selected = emptySet()
                }
                GlassTextButton(
                    "反选",
                    color = c.secondary,
                    enabled = selectableIndices.isNotEmpty(),
                ) {
                    rangeMode = false
                    rangeAnchor = null
                    selected = downloadPickerInvertedSelection(selected, selectableIndices, lockedIndices)
                }
                GlassTextButton(
                    "区间选",
                    color = if (rangeMode) c.accent else c.secondary,
                    enabled = eps.isNotEmpty(),
                ) {
                    rangeMode = !rangeMode
                    rangeAnchor = null
                }
                if (rangeMode) {
                    Text(
                        rangeAnchor?.let { "起点第 ${eps[it.coerceIn(eps.indices)].ep} 集，再点结束" }
                            ?: "点起始的一集",
                        color = c.secondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        modifier = Modifier.padding(start = 4.dp).weight(1f),
                    )
                }
            }
            if (pickerRanges.size > 1) {
                LazyRow(
                    state = rangeTabState,
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(pickerRanges.size, key = { it }) { r ->
                        ToneChip(
                            EpisodeGroups.label(pickerRanges[r], eps),
                            r == rangeTab,
                            neutral = true,
                            small = true,
                        ) {
                            rangeTab = r
                            val target = pickerRanges.getOrNull(r)?.first ?: 0
                            pickerScope.launch { gridState.animateScrollToItem(target) }
                        }
                    }
                }
            }
            // 多列网格，复用播放选集规格（PlayerPanels：数字格 Adaptive 52dp、
            // 文本格 96dp、间距 8dp）；打开仍定位到当前集（startIndex）。
            LazyVerticalGrid(
                if (textual) GridCells.Adaptive(96.dp) else GridCells.Adaptive(52.dp),
                Modifier.fillMaxWidth().heightIn(max = 420.dp),
                state = gridState,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(eps, key = { _, e -> "${e.vid}#${e.ep}" }) { idx, ep ->
                    val epState = existingStates[idx]
                    val isLocked = idx in lockedIndices
                    val isChecked = isLocked || idx in selected
                    DownloadEpisodePickCell(
                        ep = ep,
                        textual = textual,
                        checked = isChecked,
                        locked = isLocked,
                        isAnchor = rangeMode && rangeAnchor == idx,
                        stateLabel = epState?.let { downloadPickerStateLabel(it).replace("失败 · 可重选", "失败·可重选") },
                        failed = epState == VideoDownloadState.FAILED,
                        clickableEnabled = rangeMode || !isLocked,
                        onClick = {
                            if (rangeMode) {
                                val tap = downloadPickerRangeTap(rangeAnchor, idx, eps.size, lockedIndices)
                                if (tap.rangeComplete) {
                                    // 加法叠加：区间外已手动勾的保留，锁定集不计入。
                                    selected = (selected + tap.addedIndices) - lockedIndices
                                    rangeMode = false
                                }
                                rangeAnchor = tap.nextAnchor
                            } else if (!isLocked) {
                                selected = if (idx in selected) selected - idx else selected + idx
                            }
                        },
                    )
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                GlassTextButton("取消", color = c.secondary, onClick = onDismiss)
                GlassTextButton(
                    "下载所选（${selected.size} 集）",
                    enabled = selected.isNotEmpty(),
                ) { onConfirm(eps.filterIndexed { i, _ -> i in downloadPickerNewSelection(selected, lockedIndices) }) }
            }
        }
    }
}

/**
 * One download-picker grid cell (1.1.10 boss 09:25: grid like the playback
 * picker instead of one episode per row). Number/title centred; checked
 * shows a corner badge, locked greys out with its state label underneath,
 * FAILED keeps the accent label so it reads as reselectable, and the
 * 区间选 anchor gets its own 「起」badge + accent ring.
 */
@Composable
private fun DownloadEpisodePickCell(
    ep: HGEpisode,
    textual: Boolean,
    checked: Boolean,
    locked: Boolean,
    isAnchor: Boolean,
    stateLabel: String?,
    failed: Boolean,
    clickableEnabled: Boolean,
    onClick: () -> Unit,
) {
    val c = IdjThemeColors
    val shape = RoundedCornerShape(12.dp)
    val label = EpisodeNames.full(ep)
    Box(
        Modifier.fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(shape)
            .background(if (checked && !locked || isAnchor) c.accentSoft else c.glass)
            .then(
                when {
                    isAnchor -> Modifier.border(2.dp, c.accent, shape)
                    checked && !locked -> Modifier.border(1.dp, c.accentLine, shape)
                    failed -> Modifier.border(1.dp, c.favorite, shape)
                    locked -> Modifier.border(1.dp, c.glassBorder, shape)
                    else -> Modifier
                }
            )
            .clickable(enabled = clickableEnabled, onClick = onClick)
            .semantics {
                selected = checked
                contentDescription = listOfNotNull(
                    label,
                    stateLabel,
                    if (isAnchor) "区间起点" else null,
                ).joinToString("，")
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                EpisodeNames.cell(ep, textual),
                color = when {
                    locked -> c.secondary
                    checked || isAnchor -> c.accent
                    failed -> c.favorite
                    else -> c.text
                },
                fontSize = if (textual) 13.sp else 15.sp,
                lineHeight = if (textual) 17.sp else 20.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = if (textual) 2 else 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = if (textual) 8.dp else 4.dp, vertical = if (stateLabel != null) 2.dp else 6.dp),
            )
            if (stateLabel != null) {
                Text(
                    stateLabel,
                    color = if (failed) c.favorite else c.secondary,
                    fontSize = 9.sp,
                    lineHeight = 11.sp,
                    maxLines = 1,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
            }
        }
        if (checked) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(4.dp).size(14.dp)
                    .clip(CircleShape)
                    .background(if (locked) c.secondary else c.accent),
                contentAlignment = Alignment.Center,
            ) {
                Text("✓", color = androidx.compose.ui.graphics.Color.White, fontSize = 9.sp, lineHeight = 11.sp)
            }
        }
        if (isAnchor) {
            Box(
                Modifier.align(Alignment.TopStart).padding(4.dp).size(14.dp)
                    .clip(CircleShape)
                    .background(c.accent),
                contentAlignment = Alignment.Center,
            ) {
                Text("起", color = androidx.compose.ui.graphics.Color.White, fontSize = 9.sp, lineHeight = 11.sp)
            }
        }
    }
}
