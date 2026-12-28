package app.iduanju.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

/** 一部正在追的剧：以启用追剧那一季的 sid 为主条目，同源各季 sid 与跨源确认绑定的 sid 都挂在同一条目下。 */
data class ChaseEntry(
    val sid: String,
    val title: String,
    val cover: String,
    /** 开启追剧时详情的来源名（如 wabi红果）；旧条目为空，子行来源回退插件名或只显示候选源。 */
    val sourceLabel: String = "",
    /** 归一化剧名基名（去季后缀、去书名号、空白折叠、小写），跨源同剧匹配用。 */
    val baseKey: String,
    val seasonNumber: Int,
    /** 每个已知 sid 上次成功检测到的集数基线；新检出且大于基线才算更新。 */
    val episodesBySid: Map<String, Int> = emptyMap(),
    /** 同源已确认的各季 sid（含主 sid），新季靠 relatedSeries 冒出未见过的更高季号才算事实。 */
    val knownSeasonSids: Set<String> = emptySet(),
    val knownMaxSeason: Int = 1,
    /** 跨源经用户确认绑定的 sid，之后按同源待遇检测新集。 */
    val boundSids: List<String> = emptyList(),
    /** 用户明确「不是这部」过的跨源候选，不再重复推荐。 */
    val dismissedSids: Set<String> = emptySet(),
    val createdAt: Long = 0L,
    val homeGroupId: String = "",
    val homeGroupAdult: Boolean = false,
    val lastCheckedAt: Long = 0L,
    val lastCrossSearchAt: Long = 0L,
    val lastError: String = "",
    val lastErrorAt: Long = 0L,
    val consecutiveFailures: Int = 0,
) {
    fun episodesOf(sid: String): Int? = episodesBySid[sid]
    val knownEpisodes: Int get() = episodesBySid[sid] ?: 0
}

/** 一次确认过的更新（同源新集 / 新季，或绑定后跨源新季）。疑似候选不算更新，只进 [ChaseSuggestion]。 */
data class ChaseUpdate(
    val id: String,
    val entrySid: String,
    val targetSid: String,
    val title: String,
    val cover: String,
    /** "episode" | "season" */
    val kind: String,
    val fromEp: Int = 0,
    val toEp: Int = 0,
    val seasonNumber: Int = 0,
    val message: String = "",
    val detectedAt: Long = 0L,
    val read: Boolean = false,
)

/** 跨源（或同源搜索）找到的疑似同剧 / 新季候选，必须用户点「绑定追剧」后才生效，绝不自动合并。 */
data class ChaseSuggestion(
    val id: String,
    val entrySid: String,
    val candidateSid: String,
    val candidateTitle: String,
    val candidateCover: String,
    val candidateSeason: Int,
    val candidateEpisodes: Int,
    val sourceLabel: String,
    /** "season"（疑似新季）| "same"（疑似同剧） */
    val kind: String,
    val detectedAt: Long = 0L,
)

/** 纯函数判定：集数增长、新季事实、候选分类。无 Android 依赖，单元测试直接覆盖。 */
object ChaseLogic {
    /** 集数严格增长才有更新区间；缩水 / 重排不回滚基线、不误报。 */
    fun episodeRange(baseline: Int, current: Int): IntRange? =
        if (current > baseline && baseline >= 0) (baseline + 1)..current else null

    /** 同源新季事实：季号超过已知最大季号，且该 sid 从没在已知季集合里出现过。 */
    fun isNewSeason(candidateSeason: Int, knownMaxSeason: Int, candidateSid: String, knownSeasonSids: Set<String>): Boolean =
        candidateSeason > knownMaxSeason && candidateSid !in knownSeasonSids

    /** 搜索候选分类：基名必须一致；季号更高是疑似新季，同季是疑似同剧，低季不推荐。 */
    fun suggestionKind(candidateBaseKey: String?, entryBaseKey: String, candidateSeason: Int, knownMaxSeason: Int): String? {
        if (candidateBaseKey.isNullOrBlank() || candidateBaseKey != entryBaseKey) return null
        return when {
            candidateSeason > knownMaxSeason -> "season"
            candidateSeason >= 1 -> "same"
            else -> null
        }
    }

    /** 更新去重键：同一条目同一目标同一区间/季号只报一次。 */
    fun updateId(entrySid: String, targetSid: String, kind: String, fromEp: Int, toEp: Int, seasonNumber: Int): String =
        listOf(entrySid, targetSid, kind, fromEp, toEp, seasonNumber).joinToString("\u0000")

    fun suggestionId(entrySid: String, candidateSid: String): String = entrySid + "\u0000" + candidateSid

    /**
     * 正在追列表展示分组（仅展示层，老板 2026-12-28）：同源（来源名相同且非空）+ 同基名多季合并为一行；
     * 无来源名绝不合并，避免把不同源误并。分组只影响显示，每季条目与基线数据不变，成人可见性在分组前已过滤。
     */
    fun displayGroups(entries: List<ChaseEntry>, sourceLabelOf: (ChaseEntry) -> String): List<List<ChaseEntry>> {
        val groups = LinkedHashMap<String, MutableList<ChaseEntry>>()
        entries.forEach { e ->
            val src = sourceLabelOf(e).trim()
            val key = if (src.isNotBlank() && e.baseKey.isNotBlank()) "src\u0000${src.lowercase()}\u0000${e.baseKey}" else "sid\u0000${e.sid}"
            groups.getOrPut(key) { mutableListOf() }.add(e)
        }
        return groups.values.toList()
    }

    /** 合并行代表条目：最新已知季优先，其次当前季号与已知集数。 */
    fun representativeEntry(group: List<ChaseEntry>): ChaseEntry =
        group.maxWithOrNull(compareBy({ it.knownMaxSeason }, { it.seasonNumber }, { it.knownEpisodes })) ?: group.first()

    /** 合并行紧凑统计：最新已知季 + 各 sid 基线去重求和（同一 sid 多条目取最大值，不重复计数）。 */
    fun mergedEntryMeta(group: List<ChaseEntry>): String {
        val latestSeason = group.maxOf { maxOf(it.knownMaxSeason, it.seasonNumber) }
        val bySid = mutableMapOf<String, Int>()
        group.forEach { e -> e.episodesBySid.forEach { (sid, eps) -> bySid[sid] = maxOf(bySid[sid] ?: 0, eps) } }
        val total = bySid.values.sum()
        val distinctSeasons = group.map { it.seasonNumber }.distinct()
        val seasonCountPart = if (distinctSeasons.size == group.size && group.size > 1) " · 共${group.size}季" else ""
        return "最新第${latestSeason}季 · 已知 $total 集$seasonCountPart"
    }

    /**
     * 疑似候选展示合并（仅展示层）：同一候选来源 + 同基名多季只显示一条子行，不同来源仍各一条。
     * 候选数据逐条保留，绑定/忽略仍按代表条逐条生效（绑定最新季那条，其余候选绑定后自然重算）。
     */
    fun mergeSuggestionsForDisplay(suggestions: List<ChaseSuggestion>): List<List<ChaseSuggestion>> {
        val groups = LinkedHashMap<String, MutableList<ChaseSuggestion>>()
        suggestions.forEach { s ->
            val base = seasonMergeBaseKey(s.candidateTitle)
                ?: s.candidateTitle.trim().trim('"', '\'', '《', '》').replace(Regex("\\s+"), " ").lowercase()
            val key = "${s.sourceLabel.trim().lowercase()}\u0000$base"
            groups.getOrPut(key) { mutableListOf() }.add(s)
        }
        return groups.values.toList()
    }

    /** 合并子行代表候选：最高季优先，其次集数与发现时间；绑定按钮只绑这一条。 */
    fun representativeSuggestion(group: List<ChaseSuggestion>): ChaseSuggestion =
        group.maxWithOrNull(compareBy({ it.candidateSeason }, { it.candidateEpisodes }, { it.detectedAt })) ?: group.first()

    /** 疑似子行季集统计写全：按季号升序、同季取最大集数，如「第4季32集 · 第6季3集」。 */
    fun suggestionStatsText(group: List<ChaseSuggestion>): String {
        val bySeason = mutableMapOf<Int, Int>()
        group.forEach { s ->
            if (s.candidateSeason > 0) bySeason[s.candidateSeason] = maxOf(bySeason[s.candidateSeason] ?: 0, s.candidateEpisodes)
        }
        return bySeason.toSortedMap().entries.joinToString(" · ") { (season, eps) ->
            if (eps > 0) "第${season}季${eps}集" else "第${season}季"
        }
    }
}

/**
 * 追剧存储：独立 SharedPreferences JSON（与收藏/历史同一风格），不进备份同步（档2口径）。
 * 所有写入走 synchronized；Compose 快照列表允许后台线程（WorkManager）写入。
 */
class ChaseStore(ctx: Context) {
    private val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    val entries = mutableStateListOf<ChaseEntry>()
    val updates = mutableStateListOf<ChaseUpdate>()
    val suggestions = mutableStateListOf<ChaseSuggestion>()

    var lastCheckAt by mutableStateOf(sp.getLong(KEY_LAST_CHECK, 0L))
        private set
    var notificationAsked by mutableStateOf(sp.getBoolean(KEY_NOTIF_ASKED, false))
        private set

    init { load() }

    private fun load() {
        entries.clear(); updates.clear(); suggestions.clear()
        runCatching {
            val root = JSONObject(sp.getString(KEY_STATE, "{}") ?: "{}")
            val es = root.optJSONArray("entries") ?: JSONArray()
            for (i in 0 until es.length()) {
                val o = es.getJSONObject(i)
                val eps = LinkedHashMap<String, Int>()
                o.optJSONObject("episodesBySid")?.let { m -> m.keys().forEach { k -> eps[k] = m.optInt(k, 0) } }
                entries += ChaseEntry(
                    sid = o.optString("sid"),
                    title = o.optString("title"),
                    cover = o.optString("cover"),
                    sourceLabel = o.optString("sourceLabel"),
                    baseKey = o.optString("baseKey"),
                    seasonNumber = o.optInt("seasonNumber", 1),
                    episodesBySid = eps,
                    knownSeasonSids = o.optJSONArray("knownSeasonSids").toStringSet(),
                    knownMaxSeason = o.optInt("knownMaxSeason", 1),
                    boundSids = o.optJSONArray("boundSids").toStringList(),
                    dismissedSids = o.optJSONArray("dismissedSids").toStringSet(),
                    createdAt = o.optLong("createdAt"),
                    homeGroupId = o.optString("homeGroupId"),
                    homeGroupAdult = o.optBoolean("homeGroupAdult", false),
                    lastCheckedAt = o.optLong("lastCheckedAt"),
                    lastCrossSearchAt = o.optLong("lastCrossSearchAt"),
                    lastError = o.optString("lastError"),
                    lastErrorAt = o.optLong("lastErrorAt"),
                    consecutiveFailures = o.optInt("consecutiveFailures", 0),
                )
            }
            val us = root.optJSONArray("updates") ?: JSONArray()
            for (i in 0 until us.length()) {
                val o = us.getJSONObject(i)
                updates += ChaseUpdate(
                    id = o.optString("id"), entrySid = o.optString("entrySid"), targetSid = o.optString("targetSid"),
                    title = o.optString("title"), cover = o.optString("cover"), kind = o.optString("kind"),
                    fromEp = o.optInt("fromEp"), toEp = o.optInt("toEp"), seasonNumber = o.optInt("seasonNumber"),
                    message = o.optString("message"), detectedAt = o.optLong("detectedAt"), read = o.optBoolean("read", false),
                )
            }
            val ss = root.optJSONArray("suggestions") ?: JSONArray()
            for (i in 0 until ss.length()) {
                val o = ss.getJSONObject(i)
                suggestions += ChaseSuggestion(
                    id = o.optString("id"), entrySid = o.optString("entrySid"), candidateSid = o.optString("candidateSid"),
                    candidateTitle = o.optString("candidateTitle"), candidateCover = o.optString("candidateCover"),
                    candidateSeason = o.optInt("candidateSeason", 1), candidateEpisodes = o.optInt("candidateEpisodes", 0),
                    sourceLabel = o.optString("sourceLabel"), kind = o.optString("kind"), detectedAt = o.optLong("detectedAt"),
                )
            }
        }
    }

    private fun persistLocked() {
        val root = JSONObject()
        val es = JSONArray()
        entries.forEach { e ->
            es.put(JSONObject().apply {
                put("sid", e.sid); put("title", e.title); put("cover", e.cover); put("sourceLabel", e.sourceLabel); put("baseKey", e.baseKey)
                put("seasonNumber", e.seasonNumber)
                put("episodesBySid", JSONObject().apply { e.episodesBySid.forEach { (k, v) -> put(k, v) } })
                put("knownSeasonSids", JSONArray(e.knownSeasonSids.toList()))
                put("knownMaxSeason", e.knownMaxSeason)
                put("boundSids", JSONArray(e.boundSids))
                put("dismissedSids", JSONArray(e.dismissedSids.toList()))
                put("createdAt", e.createdAt); put("homeGroupId", e.homeGroupId); put("homeGroupAdult", e.homeGroupAdult)
                put("lastCheckedAt", e.lastCheckedAt); put("lastCrossSearchAt", e.lastCrossSearchAt)
                put("lastError", e.lastError); put("lastErrorAt", e.lastErrorAt); put("consecutiveFailures", e.consecutiveFailures)
            })
        }
        val us = JSONArray()
        updates.forEach { u ->
            us.put(JSONObject().apply {
                put("id", u.id); put("entrySid", u.entrySid); put("targetSid", u.targetSid); put("title", u.title)
                put("cover", u.cover); put("kind", u.kind); put("fromEp", u.fromEp); put("toEp", u.toEp)
                put("seasonNumber", u.seasonNumber); put("message", u.message); put("detectedAt", u.detectedAt); put("read", u.read)
            })
        }
        val ss = JSONArray()
        suggestions.forEach { s ->
            ss.put(JSONObject().apply {
                put("id", s.id); put("entrySid", s.entrySid); put("candidateSid", s.candidateSid)
                put("candidateTitle", s.candidateTitle); put("candidateCover", s.candidateCover)
                put("candidateSeason", s.candidateSeason); put("candidateEpisodes", s.candidateEpisodes)
                put("sourceLabel", s.sourceLabel); put("kind", s.kind); put("detectedAt", s.detectedAt)
            })
        }
        root.put("entries", es); root.put("updates", us); root.put("suggestions", ss)
        sp.edit().putString(KEY_STATE, root.toString()).apply()
    }

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        return (0 until length()).map { optString(it) }.filter { it.isNotEmpty() }
    }
    private fun JSONArray?.toStringSet(): Set<String> = toStringList().toSet()

    private fun entryIndex(entrySid: String): Int = entries.indexOfFirst { it.sid == entrySid }

    fun entryForSid(sid: String): ChaseEntry? {
        val nsid = LibraryStore.normalizePortableSid(sid)
        return entries.firstOrNull { it.sid == nsid || it.sid == sid || nsid in it.boundSids || sid in it.boundSids }
    }

    fun isChasing(sid: String): Boolean = entryForSid(sid) != null

    @Synchronized
    fun enable(
        sid: String, title: String, cover: String, seasonNumber: Int, knownEpisodes: Int,
        knownSeasonSids: Set<String>, homeGroupId: String = "", homeGroupAdult: Boolean = false,
        sourceLabel: String = "",
        now: Long = System.currentTimeMillis(),
    ): ChaseEntry {
        val nsid = LibraryStore.normalizePortableSid(sid)
        entryForSid(nsid)?.let { existing ->
            // 旧条目（无来源名）再次开启时顺带补记，不动基线。
            if (existing.sourceLabel.isBlank() && sourceLabel.isNotBlank()) {
                val idx = entryIndex(existing.sid)
                if (idx >= 0) {
                    entries[idx] = existing.copy(sourceLabel = sourceLabel)
                    persistLocked()
                    return entries[idx]
                }
            }
            return existing
        }

        val base = seasonMergeBaseKey(title) ?: title.trim().trim('"', '\'', '《', '》').replace(Regex("\\s+"), " ").lowercase()
        val entry = ChaseEntry(
            sid = nsid, title = title, cover = cover, sourceLabel = sourceLabel, baseKey = base,
            seasonNumber = seasonNumber.coerceAtLeast(1),
            episodesBySid = mapOf(nsid to knownEpisodes.coerceAtLeast(0)),
            knownSeasonSids = knownSeasonSids + nsid,
            knownMaxSeason = maxOf(seasonNumber.coerceAtLeast(1), 1),
            createdAt = now, homeGroupId = homeGroupId, homeGroupAdult = homeGroupAdult,
            lastCheckedAt = now,
        )
        entries.add(0, entry)
        persistLocked()
        return entry
    }

    @Synchronized
    fun disable(sid: String) {
        val entry = entryForSid(sid) ?: return
        entries.removeAll { it.sid == entry.sid }
        updates.removeAll { it.entrySid == entry.sid }
        suggestions.removeAll { it.entrySid == entry.sid }
        persistLocked()
    }

    /** 刷新条目展示信息（检测成功时顺带更新片名/封面，不动基线）。 */
    @Synchronized
    fun refreshMeta(entrySid: String, title: String, cover: String, sourceLabel: String = "") {
        val i = entryIndex(entrySid); if (i < 0) return
        val e = entries[i]
        val nt = title.ifBlank { e.title }; val nc = cover.ifBlank { e.cover }
        val ns = sourceLabel.ifBlank { e.sourceLabel }
        if (nt != e.title || nc != e.cover || ns != e.sourceLabel) {
            entries[i] = e.copy(title = nt, cover = nc, sourceLabel = ns)
            persistLocked()
        }
    }

    /**
     * 记录一次成功检测到的集数：基线不存在时只建基线不误报；严格增长才产生新集更新并抬基线；
     * 集数缩水不回滚基线。返回本次新产生的更新（无则 null）。
     */
    @Synchronized
    fun applyEpisodeCheck(entrySid: String, targetSid: String, currentEpisodes: Int, now: Long): ChaseUpdate? {
        val i = entryIndex(entrySid); if (i < 0) return null
        val e = entries[i]
        val baseline = e.episodesBySid[targetSid]
        if (baseline == null) {
            entries[i] = e.copy(episodesBySid = e.episodesBySid + (targetSid to currentEpisodes))
            persistLocked()
            return null
        }
        val range = ChaseLogic.episodeRange(baseline, currentEpisodes) ?: run {
            if (currentEpisodes < baseline) return null // 缩水：不回滚、不误报
            return null
        }
        entries[i] = e.copy(episodesBySid = e.episodesBySid + (targetSid to currentEpisodes))
        val id = ChaseLogic.updateId(entrySid, targetSid, "episode", range.first, range.last, 0)
        if (updates.any { it.id == id }) { persistLocked(); return null }
        val update = ChaseUpdate(
            id = id, entrySid = entrySid, targetSid = targetSid, title = e.title, cover = e.cover,
            kind = "episode", fromEp = range.first, toEp = range.last,
            message = if (range.first == range.last) "新增第${range.first}集" else "新增第${range.first}-${range.last}集",
            detectedAt = now,
        )
        updates.add(0, update)
        persistLocked()
        return update
    }

    /** 记录同源（或已绑定跨源）新季事实；去重后返回本次新更新。 */
    @Synchronized
    fun applySeasonCheck(entrySid: String, targetSid: String, seasonNumber: Int, title: String, cover: String, now: Long): ChaseUpdate? {
        val i = entryIndex(entrySid); if (i < 0) return null
        val e = entries[i]
        val known = e.knownSeasonSids + targetSid
        val newMax = maxOf(e.knownMaxSeason, seasonNumber)
        entries[i] = e.copy(knownSeasonSids = known, knownMaxSeason = newMax)
        val id = ChaseLogic.updateId(entrySid, targetSid, "season", 0, 0, seasonNumber)
        if (updates.any { it.id == id }) { persistLocked(); return null }
        val update = ChaseUpdate(
            id = id, entrySid = entrySid, targetSid = targetSid,
            title = title.ifBlank { e.title }, cover = cover.ifBlank { e.cover },
            kind = "season", seasonNumber = seasonNumber,
            message = "第${seasonNumber}季已上线", detectedAt = now,
        )
        updates.add(0, update)
        persistLocked()
        return update
    }

    @Synchronized
    fun addKnownSeasonSids(entrySid: String, sids: Collection<String>) {
        val i = entryIndex(entrySid); if (i < 0 || sids.isEmpty()) return
        val e = entries[i]
        val merged = e.knownSeasonSids + sids
        if (merged != e.knownSeasonSids) {
            entries[i] = e.copy(knownSeasonSids = merged)
            persistLocked()
        }
    }

    @Synchronized
    fun recordSuccess(entrySid: String, now: Long) {
        val i = entryIndex(entrySid); if (i < 0) return
        val e = entries[i]
        entries[i] = e.copy(lastCheckedAt = now, lastError = "", lastErrorAt = 0L, consecutiveFailures = 0)
        persistLocked()
    }

    @Synchronized
    fun recordFailure(entrySid: String, message: String, now: Long) {
        val i = entryIndex(entrySid); if (i < 0) return
        val e = entries[i]
        entries[i] = e.copy(
            lastCheckedAt = now, lastError = message.take(80), lastErrorAt = now,
            consecutiveFailures = e.consecutiveFailures + 1,
        )
        persistLocked()
    }

    @Synchronized
    fun recordCrossSearch(entrySid: String, now: Long) {
        val i = entryIndex(entrySid); if (i < 0) return
        entries[i] = entries[i].copy(lastCrossSearchAt = now)
        persistLocked()
    }

    @Synchronized
    fun touchLastCheck(now: Long) {
        lastCheckAt = now
        sp.edit().putLong(KEY_LAST_CHECK, now).apply()
    }

    fun setNotificationAsked() {
        notificationAsked = true
        sp.edit().putBoolean(KEY_NOTIF_ASKED, true).apply()
    }

    /** 加入一条疑似候选；已绑定/已知/被否/重复的不再推荐。 */
    @Synchronized
    fun addSuggestion(s: ChaseSuggestion): Boolean {
        val i = entryIndex(s.entrySid); if (i < 0) return false
        val e = entries[i]
        if (s.candidateSid == e.sid || s.candidateSid in e.boundSids || s.candidateSid in e.knownSeasonSids || s.candidateSid in e.dismissedSids) return false
        if (suggestions.any { it.entrySid == s.entrySid && it.candidateSid == s.candidateSid }) return false
        suggestions.add(0, s)
        persistLocked()
        return true
    }

    /** 用户确认绑定：挂到条目下；若是更高季，顺带记为新季更新（用户已亲自确认同剧）。 */
    @Synchronized
    fun bindSuggestion(suggestionId: String, now: Long = System.currentTimeMillis()): ChaseUpdate? {
        val s = suggestions.firstOrNull { it.id == suggestionId } ?: return null
        val i = entryIndex(s.entrySid); if (i < 0) return null
        val e = entries[i]
        suggestions.removeAll { it.id == suggestionId }
        var updated = e.copy(
            boundSids = (e.boundSids + s.candidateSid).distinct(),
            knownSeasonSids = e.knownSeasonSids + s.candidateSid,
            knownMaxSeason = maxOf(e.knownMaxSeason, s.candidateSeason),
            episodesBySid = if (s.candidateEpisodes > 0 && e.episodesBySid[s.candidateSid] == null) {
                e.episodesBySid + (s.candidateSid to s.candidateEpisodes)
            } else e.episodesBySid,
        )
        entries[i] = updated
        var created: ChaseUpdate? = null
        if (s.kind == "season") {
            val id = ChaseLogic.updateId(e.sid, s.candidateSid, "season", 0, 0, s.candidateSeason)
            if (updates.none { it.id == id }) {
                created = ChaseUpdate(
                    id = id, entrySid = e.sid, targetSid = s.candidateSid,
                    title = s.candidateTitle, cover = s.candidateCover,
                    kind = "season", seasonNumber = s.candidateSeason,
                    message = "第${s.candidateSeason}季已上线", detectedAt = now,
                )
                updates.add(0, created)
            }
        }
        persistLocked()
        return created
    }

    @Synchronized
    fun dismissSuggestion(suggestionId: String) {
        val s = suggestions.firstOrNull { it.id == suggestionId } ?: return
        suggestions.removeAll { it.id == suggestionId }
        val i = entryIndex(s.entrySid)
        if (i >= 0) entries[i] = entries[i].copy(dismissedSids = entries[i].dismissedSids + s.candidateSid)
        persistLocked()
    }

    /**
     * 看完新集自动消角标：打开某季详情且进度已追平该更新的末集时标已读；
     * 新季更新打开其详情即已读。
     */
    @Synchronized
    fun clearWatched(sid: String, watchedEpisode: Int) {
        val nsid = LibraryStore.normalizePortableSid(sid)
        var changed = false
        for (idx in updates.indices) {
            val u = updates[idx]
            if (u.read) continue
            val hit = when (u.kind) {
                "season" -> u.targetSid == nsid || u.targetSid == sid
                "episode" -> (u.targetSid == nsid || u.targetSid == sid) && watchedEpisode >= u.toEp && watchedEpisode > 0
                else -> false
            }
            if (hit) { updates[idx] = u.copy(read = true); changed = true }
        }
        if (changed) persistLocked()
    }

    fun isAdultLocked(entry: ChaseEntry, adultFolderIds: Set<String>, adultSourceKeys: Set<String>, adultUnlocked: Boolean): Boolean {
        if (adultUnlocked) return false
        if (entry.homeGroupAdult) return true
        if (entry.homeGroupId.isNotBlank()) return entry.homeGroupId in adultFolderIds
        val key = confirmedHomeSourceKeyForHistorySid(entry.sid) ?: return false
        return key in adultSourceKeys
    }

    fun visibleEntries(adultFolderIds: Set<String>, adultSourceKeys: Set<String>, adultUnlocked: Boolean): List<ChaseEntry> =
        entries.filterNot { isAdultLocked(it, adultFolderIds, adultSourceKeys, adultUnlocked) }

    fun visibleUpdates(adultFolderIds: Set<String>, adultSourceKeys: Set<String>, adultUnlocked: Boolean): List<ChaseUpdate> {
        val visibleSids = visibleEntries(adultFolderIds, adultSourceKeys, adultUnlocked).map { it.sid }.toSet()
        return updates.filter { it.entrySid in visibleSids }
    }

    fun visibleSuggestions(adultFolderIds: Set<String>, adultSourceKeys: Set<String>, adultUnlocked: Boolean): List<ChaseSuggestion> {
        val visibleSids = visibleEntries(adultFolderIds, adultSourceKeys, adultUnlocked).map { it.sid }.toSet()
        return suggestions.filter { it.entrySid in visibleSids }
    }

    fun unreadCount(adultFolderIds: Set<String>, adultSourceKeys: Set<String>, adultUnlocked: Boolean): Int =
        visibleUpdates(adultFolderIds, adultSourceKeys, adultUnlocked).count { !it.read }

    companion object {
        const val PREFS = "chase_drama"
        private const val KEY_STATE = "state_v1"
        private const val KEY_LAST_CHECK = "lastCheckAt"
        private const val KEY_NOTIF_ASKED = "notificationAsked"
        const val CHECK_INTERVAL_MS = 6L * 60L * 60L * 1000L
        const val CROSS_SEARCH_INTERVAL_MS = 24L * 60L * 60L * 1000L
    }
}
