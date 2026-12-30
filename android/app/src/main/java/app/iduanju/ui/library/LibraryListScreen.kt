package app.iduanju.ui.library
import android.provider.Settings
import android.os.Build
import android.content.Intent

import android.Manifest

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.filled.PlaylistAddCheck
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.iduanju.IdjApp
import app.iduanju.data.Catalog
import app.iduanju.data.WatchProgress
import app.iduanju.ui.components.*
import app.iduanju.ui.home.clearVisibleHomeHistory
import app.iduanju.ui.home.visibleHomeHistory
import app.iduanju.ui.home.visibleHomeProgress
import app.iduanju.ui.player.VideoDownloads
import app.iduanju.ui.profile.SettingsListTokens
import app.iduanju.ui.profile.SubPage
import app.iduanju.ui.theme.IdjThemeColors
import androidx.compose.ui.platform.LocalContext
import coil.compose.AsyncImage
import kotlinx.coroutines.launch

/**
 * iOS LibraryListView parity:
 * - 我的收藏: long-press menu (立即播放 / 查看详情 / 移出收藏) + top-right 管理 mode with multi-select, corner ✕ delete,
 *   and floating glass batch action dock (全选 / 删除所选 / 清空).
 * - 观看历史: rows with progress; ✕ or long press removes a record.
 */
@Composable
fun LibraryListScreen(
    kind: String,
    onBack: () -> Unit,
    onOpenDetail: (String) -> Unit,
    onPlay: (String, Int) -> Unit = { sid, _ -> onOpenDetail(sid) },
) {
    val c = IdjThemeColors
    val lib = IdjApp.instance.library
    val fav = kind == "favorites"
    val chase = kind == "chase"
    val chaseStore = IdjApp.instance.chase
    val chaseScope = rememberCoroutineScope()
    val chaseCtx = LocalContext.current
    var chaseChecking by remember { mutableStateOf(false) }
    val runChaseCheck: () -> Unit = {
        if (!chaseChecking) {
            chaseChecking = true
            chaseScope.launch {
                runCatching { app.iduanju.data.ChaseChecker.checkNow(chaseCtx, manual = true, forceCross = true) }
                    .onSuccess { r ->
                        GlassToast.show(
                            when {
                                r.newUpdates > 0 -> "检测完成：${r.newUpdates} 条新更新"
                                r.suggestionsAdded > 0 -> "检测完成：多了 ${r.suggestionsAdded} 个疑似候选"
                                r.failures > 0 && r.entriesChecked == 0 -> "这次没查成功，详情见列表里的失败标记"
                                else -> "检测完成，暂无新更新"
                            }
                        )
                    }
                    .onFailure { GlassToast.show("检测失败：${it.message ?: "未知错误"}") }
                chaseChecking = false
            }
        }
    }
    val haptics = rememberHaptics()
    val reduceMotion = LocalReduceMotion.current
    var confirmClear by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    val selected = remember { mutableStateListOf<String>() }
    val grid = rememberLazyGridState()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val bottom = navBottom + if (fav && editing) 92.dp else 24.dp

    val favItems by remember {
        derivedStateOf { lib.favorites.entries.sortedByDescending { it.value.third }.map { Triple(it.key, it.value.first, it.value.second) } }
    }
    val historyItems by remember { derivedStateOf { lib.visibleHomeHistory() } }
    LaunchedEffect(favItems.size) {
        if (favItems.isEmpty() && editing) {
            editing = false
            selected.clear()
        } else {
            val valid = favItems.map { it.first }.toHashSet()
            selected.removeAll { it !in valid }
        }
    }

    if (confirmClear) GlassConfirm(
        onDismissRequest = { confirmClear = false },
        title = if (fav) "清空全部收藏？" else "清空全部观看记录？",
        message = if (fav) "将移出全部 ${lib.favorites.size} 部已收藏作品，观看历史不受影响。" else "只删除本机的观看进度，收藏不受影响。",
        confirmText = if (fav) "清空 ${lib.favorites.size} 部收藏" else "清空 ${historyItems.size} 条记录",
        destructive = true,
        onConfirm = {
            if (fav) {
                lib.clearFavorites()
                editing = false
                selected.clear()
                GlassToast.show("已清空我的收藏")
            } else {
                lib.clearVisibleHomeHistory()
            }
            confirmClear = false
        },
    )

    SubPage(
        title = if (fav) "我的收藏" else if (chase) "追剧" else "观看历史",
        onBack = onBack,
        pinned = { grid.firstVisibleItemIndex > 0 || grid.firstVisibleItemScrollOffset > 4 },
        trailing = {
            if (chase) {
                GlassTextButton(if (chaseChecking) "检测中…" else "立即检测", color = c.accent, enabled = !chaseChecking) { runChaseCheck() }
            } else if (fav && favItems.isNotEmpty()) {
                GlassTextButton(if (editing) "完成" else "管理", color = if (editing) c.accent else c.text) {
                    editing = !editing
                    if (!editing) selected.clear()
                }
            } else if (!fav && historyItems.isNotEmpty()) {
                GlassTextButton("清空") { confirmClear = true }
            }
        },
    ) { top ->
        if (fav) {
            if (favItems.isEmpty()) {
                EmptyState("还没有收藏", Modifier.padding(top = top + 80.dp), icon = Icons.Outlined.FavoriteBorder)
            } else {
                Box(Modifier.fillMaxSize()) {
                    LazyVerticalGrid(
                        GridCells.Fixed(LocalLayoutMetrics.current.posterCols),
                        Modifier.fillMaxSize(),
                        grid,
                        PaddingValues(start = SettingsListTokens.pageHorizontalPadding, end = SettingsListTokens.pageHorizontalPadding, top = top + 8.dp, bottom = bottom),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        items(favItems, key = { it.first }, contentType = { "poster" }) { (sid, title, cover) ->
                            val isSel = sid in selected
                            FavoriteManageCell(
                                title = title,
                                cover = cover,
                                seriesId = sid,
                                editing = editing,
                                selected = isSel,
                                modifier = Modifier.animateItem(
                                    fadeInSpec = tween(if (reduceMotion) Motion.REDUCED_FADE else Motion.MEDIUM, easing = Motion.ContinuityEase),
                                    fadeOutSpec = tween(if (reduceMotion) Motion.REDUCED_FADE else Motion.SHORT, easing = Motion.ContinuityEase),
                                    placementSpec = if (reduceMotion) null else tween<IntOffset>(Motion.MENU_DRAWER, easing = Motion.ContinuityEase),
                                ),
                                onOpenDetail = {
                                    if (editing) {
                                        haptics.tick()
                                        if (isSel) selected.remove(sid) else selected.add(sid)
                                    } else onOpenDetail(sid)
                                },
                                onPlay = {
                                    val ep = lib.visibleHomeProgress(sid)?.episodeNumber ?: 1
                                    onPlay(sid, ep)
                                },
                                onRemove = {
                                    haptics.tick()
                                    selected.remove(sid)
                                    lib.removeFavorite(sid)
                                    GlassToast.show("已移出收藏")
                                },
                            )
                        }
                    }

                    // Floating glass management dock
                    AnimatedVisibility(
                        visible = editing && favItems.isNotEmpty(),
                        modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp),
                        enter = Motion.riseEnter(reduceMotion),
                        exit = Motion.riseExit(reduceMotion),
                    ) {
                        val allSelected = selected.size == favItems.size && favItems.isNotEmpty()
                        Row(
                            Modifier.fillMaxWidth()
                                .glassSurface(RoundedCornerShape(28.dp), shadowRadius = 18.dp, fallbackAlpha = if (c.dark) 0.90f else 0.94f)
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            GlassTextButton(if (allSelected) "取消全选" else "全选", color = c.text) {
                                haptics.tick()
                                if (allSelected) selected.clear()
                                else {
                                    selected.clear()
                                    selected.addAll(favItems.map { it.first })
                                }
                            }
                            Spacer(Modifier.weight(1f))
                            GlassTextButton("清空", color = c.secondary) { confirmClear = true }
                            GlassButton(
                                text = if (selected.isEmpty()) "删除所选" else "删除 (${selected.size})",
                                tone = ButtonTone.Danger,
                                size = ButtonSize.Small,
                                enabled = selected.isNotEmpty(),
                            ) {
                                val count = selected.size
                                lib.removeFavorites(selected.toList())
                                selected.clear()
                                haptics.confirm()
                                GlassToast.show("已移出 $count 部收藏")
                            }
                        }
                    }
                }
            }
        } else if (chase) {
            ChaseListContent(top = top, checking = chaseChecking, onRefresh = runChaseCheck, onOpenDetail = onOpenDetail)
        } else {
            if (historyItems.isEmpty()) EmptyState("还没有观看记录", Modifier.padding(top = top + 80.dp), icon = Icons.Outlined.Schedule)
            else LazyVerticalGrid(
                GridCells.Fixed(LocalLayoutMetrics.current.listCols),
                Modifier.fillMaxSize(),
                grid,
                PaddingValues(start = SettingsListTokens.pageHorizontalPadding, end = SettingsListTokens.pageHorizontalPadding, top = top + 8.dp, bottom = bottom),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(historyItems, key = { "${it.homeGroupId}:${it.seriesId}" }, contentType = { "history" }) { p ->
                    HistoryRow(
                        p,
                        onOpenDetail,
                        { lib.removeProgress(p) },
                        Modifier.animateItem(
                            fadeInSpec = tween(if (reduceMotion) Motion.REDUCED_FADE else Motion.MEDIUM, easing = Motion.ContinuityEase),
                            fadeOutSpec = tween(if (reduceMotion) Motion.REDUCED_FADE else Motion.SHORT, easing = Motion.ContinuityEase),
                            placementSpec = if (reduceMotion) null else tween<IntOffset>(Motion.MENU_DRAWER, easing = Motion.ContinuityEase),
                        ),
                    )
                }
            }
        }
    }
}

/** Shared favorite poster cell with long-press context menu (立即播放 / 查看详情 / 移出收藏) + optional batch management chrome. */
@Composable
internal fun FavoriteManageCell(
    title: String,
    cover: String,
    seriesId: String = "",
    editing: Boolean = false,
    selected: Boolean = false,
    modifier: Modifier = Modifier,
    onOpenDetail: () -> Unit,
    onPlay: () -> Unit,
    onRemove: () -> Unit,
) {
    val c = IdjThemeColors
    var menu by remember { mutableStateOf(false) }
    Box(modifier) {
        Column(
            Modifier.pressLongClick(
                scale = 0.97f,
                label = title,
                longLabel = "收藏操作",
                onLongClick = { if (!editing) menu = true },
                onClick = onOpenDetail,
            ),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                Modifier.fillMaxWidth().aspectRatio(0.75f)
                    .then(if (seriesId.isNotEmpty()) Modifier.continuitySharedElement("poster-$seriesId") else Modifier)
                    .clip(PosterShape).background(c.glass)
                    .then(if (editing && selected) Modifier.border(2.dp, c.accent, PosterShape) else Modifier),
            ) {
                AsyncImage(cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                if (editing) {
                    // Selection indicator (top-left)
                    Box(
                        Modifier.align(Alignment.TopStart).padding(6.dp).size(22.dp)
                            .clip(CircleShape)
                            .background(if (selected) c.accent else Color.Black.copy(0.45f))
                            .border(1.2.dp, if (selected) c.accent else Color.White.copy(0.78f), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (selected) Icon(Icons.Filled.Check, null, tint = c.onAccent, modifier = Modifier.size(14.dp))
                    }
                    // Quick one-tap remove button (top-right)
                    Box(
                        Modifier.align(Alignment.TopEnd).padding(6.dp).size(22.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(0.62f))
                            .pressClick(0.90f, label = "移出收藏", onClick = onRemove),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Close, null, tint = Color.White, modifier = Modifier.size(13.dp))
                    }
                }
            }
            Text(title, color = c.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        GlassMenu(menu, { menu = false }) {
            GlassMenuItem("立即播放", icon = Icons.Outlined.PlayArrow, staggerIndex = 0) { menu = false; onPlay() }
            GlassMenuItem("查看详情", icon = Icons.Outlined.Info, staggerIndex = 1) { menu = false; onOpenDetail() }
            GlassMenuItem("移出收藏", icon = Icons.Outlined.Delete, destructive = true, staggerIndex = 2) { menu = false; onRemove() }
        }
    }
}

@Composable
private fun HistoryRow(p: WatchProgress, onOpen: (String) -> Unit, onRemove: (WatchProgress) -> Unit, modifier: Modifier) {
    val c = IdjThemeColors
    var menu by remember { mutableStateOf(false) }
    val coverTick by VideoDownloads.localCoverVersion.collectAsState()
    val coverContext = LocalContext.current
    val localCover = remember(p.seriesId, coverTick) {
        VideoDownloads.localCoverForSeries(coverContext, p.seriesId)
    }
    val cover = localCover
        ?: p.cover.ifBlank { Catalog.peekCover(p.seriesId) }
    LaunchedEffect(p.seriesId, cover, localCover) {
        if (localCover == null) VideoDownloads.scheduleSeriesCoverPersist(p.seriesId, cover)
    }
    Box(modifier) {
        Row(
            Modifier.fillMaxWidth().dsCard(SettingsListTokens.cardCorner)
                .pressLongClick(0.98f, longLabel = "删除观看记录", onLongClick = { menu = true }) {
                    Catalog.rememberPreview(p.seriesId, p.title, cover)
                    onOpen(p.seriesId)
                }
                .padding(horizontal = SettingsListTokens.rowHorizontalPadding, vertical = SettingsListTokens.rowVerticalPadding),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.size(64.dp, 86.dp).continuitySharedElement("poster-${p.seriesId}").clip(RoundedCornerShape(8.dp)).background(c.glass)) {
                Icon(Icons.Outlined.Movie, null, tint = c.secondary.copy(alpha = 0.45f), modifier = Modifier.align(Alignment.Center).size(22.dp))
                AsyncImage(posterImageModel(cover), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(p.title, color = c.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val s = p.seconds.toInt()
                Text("${p.resumeLabel} · ${s / 60}:${"%02d".format(s % 60)}", color = c.secondary, fontSize = 12.sp)
                GlassProgressBar({ p.fraction }, height = 4.dp)
            }
            PlainIconButton(Icons.Rounded.Close, "删除观看记录", tint = c.secondary, iconSize = 18.dp) { onRemove(p) }
        }
        GlassMenu(menu, { menu = false }) {
            GlassMenuItem("删除观看记录", icon = Icons.Outlined.Delete, destructive = true, staggerIndex = 0) { menu = false; onRemove(p) }
        }
    }
}

/** 追剧列表：上次检测与降级说明、未读更新、正在追的条目；疑似候选不再置顶成整块，改为挂在它对应的正在追条目正下方的缩进子行，点绑定才生效。成人文件夹锁定时其条目与子行整行不显示。 */
@Composable
private fun ChaseListContent(top: androidx.compose.ui.unit.Dp, checking: Boolean, onRefresh: () -> Unit, onOpenDetail: (String) -> Unit) {
    val c = IdjThemeColors
    val ia = IdjApp.instance
    val store = ia.chase
    val ctx = LocalContext.current
    val adultFolderIds = ia.settings.homeFolders.filter { it.adult }.map { it.id }.toSet()
    val adultSourceKeys = ia.settings.homeFolders.filter { it.adult }.flatMap { it.confirmedSourceKeys }.toSet()
    val adultUnlocked = ia.cms.adultUnlocked
    val visibleEntries = store.visibleEntries(adultFolderIds, adultSourceKeys, adultUnlocked)
    val visibleUpdates = store.visibleUpdates(adultFolderIds, adultSourceKeys, adultUnlocked).filter { !it.read }
    val visibleSuggestions = store.visibleSuggestions(adultFolderIds, adultSourceKeys, adultUnlocked)
    val failures = visibleEntries.count { it.consecutiveFailures > 0 }
    val notifGranted = app.iduanju.data.ChaseNotifier.permissionGranted(ctx)
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        store.setNotificationAsked()
        if (granted) GlassToast.show("系统通知已开启") else GlassToast.show("通知未开启，追剧更新只在App内提醒")
    }
    val openNotifSettings: () -> Unit = {
        if (!store.notificationAsked && Build.VERSION.SDK_INT >= 33) {
            permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            runCatching {
                ctx.startActivity(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }
    }
    val hPad = SettingsListTokens.pageHorizontalPadding

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = hPad, end = hPad, top = top + 4.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (visibleEntries.isEmpty() && visibleSuggestions.isEmpty()) {
            item(key = "chase-empty") {
                Column(Modifier.fillMaxWidth()) {
                    EmptyState("还没有开启追剧", Modifier.padding(top = 64.dp), icon = Icons.Filled.PlaylistAddCheck)
                    Text(
                        "打开任意剧的详情页，点收藏旁的按钮即可开启追剧；有新集或新季时会提醒你。",
                        color = c.secondary, fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                    )
                }
            }
        }
        if (visibleEntries.isNotEmpty()) {
            item(key = "chase-info") {
                Column(Modifier.fillMaxWidth().dsCard(SettingsListTokens.cardCorner).padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        if (store.lastCheckAt > 0) "上次检测：${chaseTimeLabel(store.lastCheckAt)}" else "尚未检测，点右上角「立即检测」",
                        color = c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    )
                    if (failures > 0) {
                        Text("$failures 部剧上次检测失败，已在列表里标记，不会误报更新。", color = c.secondary, fontSize = 12.sp)
                    }
                    if (Build.VERSION.SDK_INT >= 33 && !notifGranted) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("系统通知未开启：新集只会在App内提醒", color = c.secondary, fontSize = 12.sp, modifier = Modifier.weight(1f))
                            GlassTextButton("去开启", color = c.accent) { openNotifSettings() }
                        }
                    }
                    Text(
                        "后台约每6小时自动检测一次，也可能被系统省电延迟；如果通知经常迟到，可在系统设置里允许本应用后台运行。",
                        color = c.secondary, fontSize = 12.sp,
                    )
                }
            }
        }
        // 疑似候选已并入下方对应条目（见正在追条目后的缩进子行），不再置顶占位顶走正在追列表。
        if (visibleUpdates.isNotEmpty()) {
            item(key = "chase-upd-head") {
                Text("有更新", color = c.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
            items(visibleUpdates, key = { "upd-" + it.id }) { u ->
                ChaseUpdateRow(u) { onOpenDetail(u.targetSid) }
            }
        }
        if (visibleEntries.isNotEmpty()) {
            item(key = "chase-list-head") {
                Text("正在追（${visibleEntries.size}）", color = c.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
            // 展示合并（仅显示层）：同源同基名多季只显示一行合并项，紧凑显示最新已知季与集数统计；
            // 组内每季条目/基线不变，点行进代表（最新季）条目详情。成人条目已在 visibleEntries 过滤掉。
            items(app.iduanju.data.ChaseLogic.displayGroups(visibleEntries) { chaseEntrySourceLabel(it) },
                key = { "entry-group-" + app.iduanju.data.ChaseLogic.representativeEntry(it).sid }) { group ->
                val rep = app.iduanju.data.ChaseLogic.representativeEntry(group)
                val groupSids = group.map { it.sid }.toSet()
                val latest = visibleUpdates.firstOrNull { it.entrySid in groupSids }
                val subs = visibleSuggestions.filter { it.entrySid in groupSids }
                val failed = group.firstOrNull { it.consecutiveFailures > 0 }
                val failureText = failed?.let {
                    if (it.sid == rep.sid) "上次检测失败：${it.lastError}" else "有条目上次检测失败：${it.lastError}"
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ChaseEntryRow(
                        rep, latest?.message,
                        metaText = if (group.size > 1) app.iduanju.data.ChaseLogic.mergedEntryMeta(group) else null,
                        failureText = failureText,
                    ) { onOpenDetail(rep.sid) }
                    app.iduanju.data.ChaseLogic.mergeSuggestionsForDisplay(subs).forEach { subGroup ->
                        ChaseSuggestionSubRow(subGroup, chaseEntrySourceLabel(rep))
                    }
                }
            }
        }
    }
}

private fun chaseTimeLabel(at: Long): String =
    java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.CHINA).format(java.util.Date(at))

@Composable
private fun ChaseCover(cover: String, sid: String) {
    val c = IdjThemeColors
    Box(Modifier.size(56.dp, 74.dp).clip(RoundedCornerShape(8.dp)).background(c.glass)) {
        Icon(Icons.Outlined.Movie, null, tint = c.secondary.copy(alpha = 0.45f), modifier = Modifier.align(Alignment.Center).size(20.dp))
        AsyncImage(cover.ifBlank { Catalog.peekCover(sid) }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

/** 正在追条目的来源名：优先开启/检测时记下的 sourceLabel，旧条目为空时回退到插件名（仅 plugin sid）。 */
private fun chaseEntrySourceLabel(e: app.iduanju.data.ChaseEntry): String =
    e.sourceLabel.ifBlank {
        runCatching {
            val pid = app.iduanju.core.plugin.PluginVideo.pluginId(e.sid)
            if (pid == null) "" else IdjApp.instance.plugins.plugins.firstOrNull { it.id == pid }?.name.orEmpty()
        }.getOrDefault("")
    }

/**
 * 疑似候选紧凑子行：挂在对应正在追条目正下方、右缩进像子菜单，只给正在追源 → 候选源、疑似季数与集数，
 * 以及绑定追剧 / 不是这部两个小按钮。点绑定才绑定（沿用 bindSuggestion 语义并顺带新季更新），点不是这部即忽略消失。
 */
@Composable
private fun ChaseSuggestionSubRow(group: List<app.iduanju.data.ChaseSuggestion>, entrySource: String) {
    val c = IdjThemeColors
    val store = IdjApp.instance.chase
    // 同一候选来源同基名多季已合并为一条子行：代表取最高季，季集统计写全；绑定/忽略只作用代表候选这一条。
    val s = app.iduanju.data.ChaseLogic.representativeSuggestion(group)
    val kindLabel = if (s.kind == "season") "疑似新季" else "疑似同剧"
    val stats = app.iduanju.data.ChaseLogic.suggestionStatsText(group)
    // 来源与季集统计分两行：合并子行一次写全多季集数时不能被右侧按钮挤成省略号。
    val sourceMeta = when {
        entrySource.isNotBlank() && s.sourceLabel.isNotBlank() -> "$entrySource → ${s.sourceLabel}"
        s.sourceLabel.isNotBlank() -> s.sourceLabel
        else -> entrySource
    }
    val statsMeta = if (stats.isNotBlank()) "$kindLabel · $stats" else kindLabel
    Row(
        Modifier.fillMaxWidth().padding(start = 26.dp).dsCard(SettingsListTokens.cardCorner)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.size(30.dp, 40.dp).clip(RoundedCornerShape(6.dp)).background(c.glass)) {
            Icon(Icons.Outlined.Movie, null, tint = c.secondary.copy(alpha = 0.45f), modifier = Modifier.align(Alignment.Center).size(14.dp))
            AsyncImage(s.candidateCover.ifBlank { Catalog.peekCover(s.candidateSid) }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(s.candidateTitle, color = c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sourceMeta.isNotBlank()) {
                Text(sourceMeta, color = c.secondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(statsMeta, color = c.secondary, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Column(horizontalAlignment = Alignment.End) {
            GlassTextButton("绑定追剧", color = c.accent) {
                val u = store.bindSuggestion(s.id)
                if (u != null) GlassToast.show("已绑定，并记下第${s.candidateSeason}季已上线") else GlassToast.show("已绑定《${s.candidateTitle}》")
            }
            GlassTextButton("不是这部", color = c.secondary) { store.dismissSuggestion(s.id) }
        }
    }
}

@Composable
private fun ChaseUpdateRow(u: app.iduanju.data.ChaseUpdate, onOpen: () -> Unit) {
    val c = IdjThemeColors
    Row(
        Modifier.fillMaxWidth().dsCard(SettingsListTokens.cardCorner)
            .clickable(onClick = onOpen)
            .padding(horizontal = SettingsListTokens.rowHorizontalPadding, vertical = SettingsListTokens.rowVerticalPadding),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ChaseCover(u.cover, u.targetSid)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(u.title, color = c.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(u.message, color = c.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text("发现于 ${chaseTimeLabel(u.detectedAt)}", color = c.secondary, fontSize = 12.sp)
        }
        Icon(Icons.Outlined.PlayArrow, null, tint = c.secondary, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun ChaseEntryRow(
    e: app.iduanju.data.ChaseEntry, latestUpdate: String?, metaText: String? = null, failureText: String? = null,
    onOpen: () -> Unit,
) {
    val c = IdjThemeColors
    val store = IdjApp.instance.chase
    Row(
        Modifier.fillMaxWidth().dsCard(SettingsListTokens.cardCorner)
            .clickable(onClick = onOpen)
            .padding(horizontal = SettingsListTokens.rowHorizontalPadding, vertical = SettingsListTokens.rowVerticalPadding),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ChaseCover(e.cover, e.sid)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(e.title, color = c.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(metaText ?: "第${e.seasonNumber}季 · 已知 ${e.knownEpisodes} 集", color = c.secondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            when {
                latestUpdate != null -> Text(latestUpdate, color = c.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                failureText != null -> Text(failureText, color = c.secondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                e.consecutiveFailures > 0 -> Text("上次检测失败：${e.lastError}", color = c.secondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                e.lastCheckedAt > 0 -> Text("上次检测 ${chaseTimeLabel(e.lastCheckedAt)}", color = c.secondary, fontSize = 12.sp)
            }
        }
        GlassTextButton("取消追剧", color = c.secondary) {
            store.disable(e.sid)
            GlassToast.show("已取消追剧")
        }
    }
}
