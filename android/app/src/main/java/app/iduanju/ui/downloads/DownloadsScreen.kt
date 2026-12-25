package app.iduanju.ui.downloads

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.iduanju.IdjApp
import app.iduanju.core.hongguo.HGEpisode
import app.iduanju.data.HomeFolderPlaybackOrigin
import app.iduanju.data.VideoDownloadState
import app.iduanju.data.VideoDownloadStore
import app.iduanju.data.VideoDownloadTask
import app.iduanju.ui.components.GlassBottomSheet
import app.iduanju.ui.components.GlassTextButton
import app.iduanju.ui.components.PosterArt
import app.iduanju.ui.components.dsCard
import app.iduanju.ui.player.VideoDownloads
import app.iduanju.ui.profile.SettingsListPage
import app.iduanju.ui.theme.IdjThemeColors

/** One-shot handoff: the filtered Downloads view asks the detail page underneath
 *  to reopen its download sheet (used by the "下载更多集数" button). */
object DownloadSheetRequest {
    @Volatile var sid: String? = null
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

private fun groupSummary(group: DownloadSeriesGroup): String {
    val parts = ArrayList<String>()
    parts += "已完成 ${group.completedCount}/${group.totalCount} 集"
    if (group.downloadedBytes > 0) parts += formatBytes(group.downloadedBytes)
    if (group.active) {
        val p = group.activeProgress
        parts += if (p != null) "进行中 ${(p * 100).toInt()}%" else "下载中"
    }
    if (group.failedCount > 0) parts += "失败 ${group.failedCount} 集"
    return parts.joinToString(" · ")
}

/** Offline-download manager, grouped by series: unfinished groups first, then completed.
 *  [focusSid] (from a detail/player jump) opens filtered to that series only.
 *  Tasks from a locked adult folder stay completely out of the list (no title/cover leak). */
@Composable
fun DownloadsScreen(
    onBack: () -> Unit,
    onOpenPlayer: (String, Int, HomeFolderPlaybackOrigin?) -> Unit,
    focusSid: String? = null,
) {
    val c = IdjThemeColors
    val ia = IdjApp.instance
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { VideoDownloadStore.init(ctx) }
    val tasks by VideoDownloadStore.tasks.collectAsState()
    val adultUnlocked = ia.cms.adultUnlocked
    val adultFolderIds = remember(ia.settings.homeFolders) {
        ia.settings.homeFolders.filter { it.adult }.map { it.id }.toSet()
    }
    val visible = visibleDownloadTasks(tasks, adultUnlocked, adultFolderIds)
    var showAll by remember(focusSid) { mutableStateOf(focusSid.isNullOrBlank()) }
    val displayTasks = if (showAll || focusSid.isNullOrBlank()) visible else tasksForSeries(visible, focusSid)
    val groups = groupDownloadTasks(displayTasks)
    val activeGroups = groups.filter { it.active }
    val completedGroups = groups.filter { !it.active }

    SettingsListPage("下载管理", onBack, spacing = 12.dp) {
        if (!focusSid.isNullOrBlank()) {
            item("downloads-focus") {
                Column(Modifier.fillMaxWidth().dsCard(18.dp).padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (showAll) "全部下载" else "本剧下载 · ${displayTasks.size} 集",
                            color = c.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        if (!showAll) {
                            GlassTextButton("查看全部") { showAll = true }
                        } else {
                            GlassTextButton("只看本剧") { showAll = false }
                        }
                    }
                    if (!showAll) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            GlassTextButton("下载更多集数") {
                                DownloadSheetRequest.sid = focusSid
                                onBack()
                            }
                        }
                    }
                }
            }
        }
        if (visible.isEmpty()) {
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
        } else if (displayTasks.isEmpty()) {
            item("downloads-empty-filtered") {
                Column(Modifier.fillMaxWidth().dsCard(18.dp).padding(20.dp)) {
                    Text("本剧暂无可见下载任务", color = c.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "下载过的集数会显示在这里。如果本剧在锁定的成人文件夹里，解锁后即可见。",
                        color = c.secondary, fontSize = 13.sp, lineHeight = 19.sp,
                    )
                }
            }
        }
        if (activeGroups.isNotEmpty()) {
            item("downloads-section-active") {
                Text(
                    "下载中", color = c.secondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(start = 4.dp, top = 2.dp),
                )
            }
            items(activeGroups, key = { "group-" + it.key }) { group ->
                DownloadGroupSection(group, onOpenPlayer)
            }
        }
        if (completedGroups.isNotEmpty()) {
            item("downloads-section-completed") {
                Text(
                    "已完成", color = c.secondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(start = 4.dp, top = 2.dp),
                )
            }
            items(completedGroups, key = { "group-" + it.key }) { group ->
                DownloadGroupSection(group, onOpenPlayer)
            }
        }
        item("downloads-note") {
            Text(
                "下载文件不占用播放缓存，清理播放缓存不会删除它们；删除任务会同时删除文件。DASH 双轨与直播内容不支持下载。",
                color = c.secondary, fontSize = 12.sp, lineHeight = 17.sp,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }
}

@Composable
private fun DownloadGroupSection(
    group: DownloadSeriesGroup,
    onOpenPlayer: (String, Int, HomeFolderPlaybackOrigin?) -> Unit,
) {
    val c = IdjThemeColors
    val ctx = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            Modifier.fillMaxWidth().dsCard(18.dp).padding(14.dp),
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
                    groupSummary(group),
                    color = c.secondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        group.tasks.forEach { task ->
            DownloadTaskRow(
                task = task,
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
}

@Composable
private fun DownloadTaskRow(
    task: VideoDownloadTask,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onDelete: () -> Unit,
    onPlay: () -> Unit,
) {
    val c = IdjThemeColors
    Column(Modifier.fillMaxWidth().dsCard(18.dp).padding(14.dp)) {
        val epText = task.epTitle.ifBlank { "第 ${task.ep} 集" }
        Text(
            "$epText · ${task.quality?.takeIf { it.isNotBlank() } ?: "自动画质"} · ${kindLabel(task.kind)}",
            color = c.text, fontSize = 14.sp, fontWeight = FontWeight.Medium,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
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

/** Episode picker for creating download tasks from the detail page. */
@Composable
fun DownloadEpisodeSheet(
    sid: String,
    eps: List<HGEpisode>,
    startEp: Int,
    preferQuality: String?,
    onDismiss: () -> Unit,
    onConfirm: (List<HGEpisode>) -> Unit,
    existingCount: Int = 0,
    onViewDownloads: (() -> Unit)? = null,
) {
    val c = IdjThemeColors
    var selected by remember(sid, eps) {
        mutableStateOf(setOf(eps.indexOfFirst { it.ep == startEp }.coerceAtLeast(0)))
    }
    GlassBottomSheet(onDismissRequest = onDismiss, title = "下载集数") {
        Column(Modifier.fillMaxWidth().padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                "画质跟随播放器偏好：${preferQuality?.takeIf { it.isNotBlank() } ?: "自动"} · 保存到应用专属目录，完成后可离线播放。DASH 双轨与直播不支持下载。",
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
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                    itemsIndexed(eps, key = { _, e -> "${e.vid}#${e.ep}" }) { idx, ep ->
                        Row(
                            Modifier.fillMaxWidth()
                                .clickable {
                                    selected = if (idx in selected) selected - idx else selected + idx
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = idx in selected,
                                onCheckedChange = { on ->
                                    selected = if (on) selected + idx else selected - idx
                                },
                            )
                            Text(
                                ep.title.ifBlank { "第 ${ep.ep} 集" },
                                color = c.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    GlassTextButton("取消", color = c.secondary, onClick = onDismiss)
                    GlassTextButton(
                        "下载所选（${selected.size} 集）",
                        enabled = selected.isNotEmpty(),
                    ) { onConfirm(eps.filterIndexed { i, _ -> i in selected }) }
                }
            }
        }
    }
}
