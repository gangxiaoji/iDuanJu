package app.iduanju.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.iduanju.IdjApp
import app.iduanju.MainActivity
import app.iduanju.core.cms.MacCMS
import app.iduanju.core.hongguo.HGSeries
import app.iduanju.core.hongguo.SeasonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit

data class ChaseCheckSummary(
    val entriesChecked: Int = 0,
    val failures: Int = 0,
    val newUpdates: Int = 0,
    val suggestionsAdded: Int = 0,
)

/**
 * 追剧检测引擎：串行逐部拉详情比基线。单部失败只记失败不误报；详情拿不到集数按失败处理。
 * 同源新季靠 relatedSeries 的更高季号；跨源只产出疑似候选，等用户确认绑定。
 */
object ChaseChecker {
    private const val DETAIL_TIMEOUT_MS = 30_000L
    private const val SEARCH_TIMEOUT_MS = 12_000L

    /** 启动时检测：距上次检测满 6 小时才跑（与更新检查同节流口径），没追剧直接跳过。 */
    suspend fun checkIfDue(context: Context, intervalMs: Long = ChaseStore.CHECK_INTERVAL_MS): ChaseCheckSummary {
        val store = IdjApp.instance.chase
        if (store.entries.isEmpty()) return ChaseCheckSummary()
        val now = System.currentTimeMillis()
        if (store.lastCheckAt > 0 && now - store.lastCheckAt < intervalMs) return ChaseCheckSummary()
        return checkNow(context, manual = false, forceCross = false)
    }

    suspend fun checkNow(context: Context, manual: Boolean, forceCross: Boolean = false): ChaseCheckSummary =
        withContext(Dispatchers.IO) {
            val ia = IdjApp.instance
            val store = ia.chase
            val adultUnlocked = ia.cms.adultUnlocked
            val adultFolderIds = ia.settings.homeFolders.filter { it.adult }.map { it.id }.toSet()
            val adultSourceKeys = ia.settings.homeFolders.filter { it.adult }.flatMap { it.confirmedSourceKeys }.toSet()
            val now = System.currentTimeMillis()
            var checked = 0
            var failures = 0
            var suggestionsAdded = 0
            val newUpdates = mutableListOf<ChaseUpdate>()

            for (entry0 in store.entries.toList()) {
                if (store.isAdultLocked(entry0, adultFolderIds, adultSourceKeys, adultUnlocked)) continue
                val entrySid = entry0.sid
                try {
                    val detail = withTimeoutOrNull(DETAIL_TIMEOUT_MS) { Catalog.load(entrySid) }
                        ?: throw IllegalStateException("详情加载超时")
                    if (detail.isLive) throw IllegalStateException("直播不支持追剧检测")
                    if (detail.episodes.isEmpty()) throw IllegalStateException("暂时拿不到集数")
                    store.recordSuccess(entrySid, now)
                    store.refreshMeta(entrySid, detail.title, detail.cover, detail.source)
                    val currentEps = if (detail.lines.size > 1) detail.episodes.size else maxOf(detail.totalEps, detail.episodes.size)
                    store.applyEpisodeCheck(entrySid, entrySid, currentEps, now)?.let { newUpdates += it }
                    // 同源新季：relatedSeries 里冒出更高季号就是事实。
                    val related = detail.relatedSeries
                    for (rel in related) {
                        if (rel.seriesId.isBlank()) continue
                        val season = SeasonParser.seasonNo(rel.title)
                        val fresh = store.entryForSid(entrySid) ?: continue
                        if (ChaseLogic.isNewSeason(season, fresh.knownMaxSeason, rel.seriesId, fresh.knownSeasonSids)) {
                            store.applySeasonCheck(entrySid, rel.seriesId, season, rel.title, rel.cover, now)?.let { newUpdates += it }
                        }
                    }
                    store.addKnownSeasonSids(entrySid, related.map { it.seriesId }.filter { it.isNotBlank() })
                    // 已绑定跨源：按同源待遇逐个查（基线按 sid 各自记，首见只建基线不误报）。
                    val bound = store.entryForSid(entrySid)?.boundSids.orEmpty()
                    for (boundSid in bound) {
                        if (boundSid == entrySid) continue
                        runCatching {
                            val bd = withTimeoutOrNull(DETAIL_TIMEOUT_MS) { Catalog.load(boundSid) } ?: return@runCatching
                            if (bd.isLive || bd.episodes.isEmpty()) return@runCatching
                            val beps = if (bd.lines.size > 1) bd.episodes.size else maxOf(bd.totalEps, bd.episodes.size)
                            store.applyEpisodeCheck(entrySid, boundSid, beps, now)?.let { newUpdates += it }
                        }
                    }
                    checked++
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failures++
                    store.recordFailure(entrySid, e.message ?: "检测失败", now)
                }
                // 跨源疑似搜索：手动刷新强制，平时距上次跨源搜索满 24 小时才查。
                val freshEntry = store.entryForSid(entrySid)
                if (freshEntry != null && (forceCross || now - freshEntry.lastCrossSearchAt >= ChaseStore.CROSS_SEARCH_INTERVAL_MS)) {
                    suggestionsAdded += crossSearch(freshEntry, adultUnlocked, now)
                    store.recordCrossSearch(entrySid, System.currentTimeMillis())
                }
            }
            if (checked > 0 || manual) store.touchLastCheck(System.currentTimeMillis())
            if (newUpdates.isNotEmpty()) ChaseNotifier.notifyUpdates(context, newUpdates)
            ChaseCheckSummary(entriesChecked = checked, failures = failures, newUpdates = newUpdates.size, suggestionsAdded = suggestionsAdded)
        }

    /** 在其他启用源里按归一化基名搜索，只产出疑似候选（新季优先、同剧其次），绝不自动绑定。 */
    private suspend fun crossSearch(entry: ChaseEntry, adultUnlocked: Boolean, now: Long): Int {
        val ia = IdjApp.instance
        val store = ia.chase
        val query = SeasonParser.parse(entry.title).base.ifBlank { entry.title }
        if (query.isBlank()) return 0
        val targets = mutableListOf<Pair<String, suspend () -> List<HGSeries>>>()
        targets += "红果" to { withContext(Dispatchers.IO) { ia.hongguo.search(query).items } }
        targets += "黄果" to { withContext(Dispatchers.IO) { ia.huangguo.search(query) } }
        if (ia.settings.enableCMS) {
            for (site in ia.cms.visibleSites.take(3)) {
                targets += site.name to { withContext(Dispatchers.IO) { MacCMS.search(site, query, 1).items } }
            }
        }
        val plugins = ia.plugins.visible(adultUnlocked)
            .filter { (it.type == "video" || it.type == "shortdrama") && ia.plugins.hasCapability(it.id, "search") }
            .take(4)
        for (p in plugins) {
            targets += p.name to {
                withContext(Dispatchers.IO) { ia.plugins.video(p.id).search(query, 1, null).items }
            }
        }
        var added = 0
        var sameAdded = 0
        for ((label, fetch) in targets) {
            if (added >= 5) break
            val items = withTimeoutOrNull(SEARCH_TIMEOUT_MS) { runCatching { fetch() }.getOrNull() } ?: continue
            for (cand in items) {
                if (added >= 5) break
                if (cand.seriesId.isBlank() || cand.isLive) continue
                val candBase = seasonMergeBaseKey(cand.title) ?: continue
                val season = SeasonParser.seasonNo(cand.title)
                val kind = ChaseLogic.suggestionKind(candBase, entry.baseKey, season, entry.knownMaxSeason) ?: continue
                if (kind == "same" && sameAdded >= 2) continue
                val s = ChaseSuggestion(
                    id = ChaseLogic.suggestionId(entry.sid, cand.seriesId),
                    entrySid = entry.sid,
                    candidateSid = cand.seriesId,
                    candidateTitle = cand.title,
                    candidateCover = cand.cover,
                    candidateSeason = season,
                    candidateEpisodes = cand.episodeCount,
                    sourceLabel = label,
                    kind = kind,
                    detectedAt = now,
                )
                if (store.addSuggestion(s)) {
                    added++
                    if (kind == "same") sameAdded++
                }
            }
        }
        return added
    }
}

/** 系统通知：合并一条摘要，点开直达第一条更新的目标季详情；无权限时静默降级为页内提醒。 */
object ChaseNotifier {
    const val CHANNEL = "chase_updates"
    private const val NOTIF_ID = 7101

    fun permissionGranted(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun notifyUpdates(context: Context, updates: List<ChaseUpdate>) {
        if (updates.isEmpty() || !permissionGranted(context)) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "追剧更新", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "追剧的新集与新季提醒"
            }
        )
        val first = updates.first()
        val entry = IdjApp.instance.chase.entryForSid(first.entrySid)
        val origin = entry?.takeIf { it.homeGroupId.isNotBlank() }
            ?.let { app.iduanju.data.HomeFolderPlaybackOrigin(it.homeGroupId, it.homeGroupAdult) }
        val route = app.iduanju.ui.Routes.detail(first.targetSid, origin)
        val open = PendingIntent.getActivity(
            context, NOTIF_ID,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra("route", route)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val text = buildString {
            val shown = updates.take(3)
            shown.forEachIndexed { idx, u ->
                if (idx > 0) append("\n")
                append(u.title.ifBlank { "追剧更新" }); append("："); append(u.message)
            }
            if (updates.size > 3) append("\n等 ${updates.size} 部剧有更新")
        }
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(app.iduanju.R.mipmap.ic_launcher)
            .setContentTitle("追剧有更新")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { nm.notify(NOTIF_ID, notification) }
    }
}

/** WorkManager 调度：约 6 小时周期检测（2 小时弹性窗口）+ 开启追剧时立即查一次。 */
object ChaseScheduler {
    private const val PERIODIC_WORK = "chase_periodic_6h"
    private const val IMMEDIATE_WORK = "chase_immediate"

    fun ensureScheduled(context: Context) {
        val request = PeriodicWorkRequestBuilder<ChaseCheckWorker>(6, TimeUnit.HOURS, 2, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
            .addTag("chase")
            .build()
        runCatching {
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork(PERIODIC_WORK, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }

    fun enqueueImmediate(context: Context) {
        ensureScheduled(context)
        val request = OneTimeWorkRequestBuilder<ChaseCheckWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .addTag("chase")
            .build()
        runCatching {
            WorkManager.getInstance(context)
                .enqueueUniqueWork(IMMEDIATE_WORK, ExistingWorkPolicy.REPLACE, request)
        }
    }
}

class ChaseCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        ChaseChecker.checkNow(applicationContext, manual = false, forceCross = false)
        Result.success()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        Result.retry()
    }
}
