package app.iduanju.data

import android.content.Context
import android.util.Base64
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import app.iduanju.core.cms.MacCMS
import app.iduanju.core.plugin.PluginVideo
import app.iduanju.core.tg.TGVideo
import app.iduanju.core.tvbox.TVBoxId
import app.iduanju.core.hongguo.SeasonParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/** Watch progress (iOS WatchProgress) — local only, SharedPreferences JSON. */
data class WatchProgress(
    val seriesId: String, val title: String, val cover: String,
    val episodeIndex: Int, val episodeNumber: Int, val seconds: Double, val duration: Double, val updatedAt: Long,
    /** Channel name and group of a live list; empty for dramas. */
    val episodeTitle: String = "", val episodeGroup: String = "",
    /** Explicit home-folder origin; old history without these fields stays unassigned. */
    val homeGroupId: String = "", val homeGroupAdult: Boolean = false,
) {
    val fraction: Float get() = if (duration > 0) (seconds / duration).toFloat().coerceIn(0f, 1f) else 0f
    val isLive: Boolean get() = seriesId.startsWith("tvl:")
    val resumeLabel: String get() = when {
        isLive && episodeTitle.isNotEmpty() -> "直播 · $episodeTitle"
        isLive -> "直播"
        else -> "看到第${episodeNumber}集"
    }
}

/** Stable source-key projection shared by source switching and history visibility. */
internal fun sourceKeyOfSid(sid: String): String = when {
    sid.startsWith("plugin:") -> PluginVideo.pluginId(sid)?.let { "plugin:$it" } ?: sid
    sid.startsWith("cms:") -> "cms:" + sid.removePrefix("cms:").substringBefore(':')
    sid.startsWith("tvb:") -> "tvb:" + sid.removePrefix("tvb:").substringBefore(':')
    sid.startsWith("hg:") || sid.startsWith("huangguo:") -> "huangguo"
    sid.all { it.isDigit() } && sid.isNotEmpty() -> "hongguo"
    else -> sid
}

/** Display-only projection key: same source + same base title (season suffix removed, bare = season 1) collapses to one visible row. Spinoffs never merge; stored progress stays per-sid. */
internal fun seasonMergeBaseKey(title: String): String? {
    if (title.isBlank()) return null
    if (SeasonParser.spinoffTag(title) != null) return null
    val base = SeasonParser.parse(title).base.trim().trim('"', '\'', '\u201C', '\u201D', '\u300A', '\u300B').trim()
    if (base.length < 2) return null
    return base.replace(Regex("\\s+"), " ").lowercase()
}

/** Visible history collapses seasons of one series (same source, same base title) to the latest-watched row, sorted newest first. The mergeable key deliberately excludes homeGroupId (a series reached from a home folder and from search is one series); callers always filter adult folders before merging, so this cannot leak them. Non-mergeable rows keep their exact-sid identity. */
internal fun mergedSeasonHistory(rows: List<WatchProgress>): List<WatchProgress> {
    val best = LinkedHashMap<String, WatchProgress>()
    for (row in rows) {
        val base = seasonMergeBaseKey(row.title)
        val key = if (base == null) "single\u0000" + row.homeGroupId + "\u0000" + row.seriesId
                  else sourceKeyOfSid(row.seriesId) + "\u0000" + base
        val prev = best[key]
        if (prev == null || row.updatedAt > prev.updatedAt) best[key] = row
    }
    return best.values.sortedByDescending { it.updatedAt }
}

private fun hasConfirmedTelegramHistorySid(sid: String): Boolean {
    val prefix = when {
        sid.startsWith("tg:") -> "tg:"
        sid.startsWith("td:") -> "td:"
        else -> return false
    }
    val parts = sid.removePrefix(prefix).split(':')
    if (parts.size != 3) return false
    val channelOrChat = parts[0]
    if (channelOrChat.isBlank() || '/' in channelOrChat || channelOrChat.any { it.isWhitespace() }) return false
    val messageId = parts[1].toIntOrNull() ?: return false
    val mediaIndex = parts[2].toIntOrNull() ?: return false
    if (messageId < 0 || mediaIndex < 0) return false
    return prefix == "tg:" || channelOrChat.toLongOrNull() != null
}

private fun hasConfirmedHuangguoHistorySid(sid: String): Boolean {
    if (!sid.startsWith("huangguo:")) return false
    val parts = sid.removePrefix("huangguo:").split(':')
    if (parts.size !in 2..3 || parts.any(String::isBlank)) return false
    return app.iduanju.core.huangguo.HuangguoClient.split(sid)?.second?.isNotBlank() == true
}

/**
 * Returns a home source key only for SID formats that encode an unambiguous provider.
 * Bare numeric IDs, malformed IDs, legacy unknowns and direct URLs intentionally stay unmapped.
 */
internal fun confirmedHomeSourceKeyForHistorySid(sid: String): String? {
    val canonical = LibraryStore.normalizePortableSid(sid)
    val pluginSid = PluginVideo.parseSid(canonical)
    val cmsSid = MacCMS.parseSid(canonical)
    val tvBoxSid = TVBoxId.parseVod(canonical)
    return when {
        pluginSid?.let { it.first.isNotBlank() && it.second.isNotBlank() } == true -> sourceKeyOfSid(canonical)
        cmsSid?.let { it.first.isNotBlank() && it.second.isNotBlank() } == true -> sourceKeyOfSid(canonical)
        tvBoxSid?.let { it.uid.isNotBlank() && it.id.isNotBlank() } == true -> sourceKeyOfSid(canonical)
        hasConfirmedHuangguoHistorySid(canonical) -> "huangguo"
        hasConfirmedTelegramHistorySid(canonical) -> "channels"
        else -> null
    }
}

/**
 * The single folder that both confirmed and exclusively owns this sid's confirmed
 * source key. Shared, unconfirmed or missing ownership stays unresolved so stock
 * repair never guesses an owner.
 */
internal fun uniqueConfirmedHistoryOwner(
    folders: List<HomeFolder>,
    sid: String,
): HomeFolderPlaybackOrigin? {
    val key = confirmedHomeSourceKeyForHistorySid(LibraryStore.normalizePortableSid(sid)) ?: return null
    val owners = folders.filter { folder ->
        key in folder.confirmedSourceKeys &&
            key in folder.sourceKeys &&
            folders.count { key in it.sourceKeys } == 1
    }
    val owner = owners.singleOrNull() ?: return null
    return HomeFolderPlaybackOrigin(owner.id, owner.adult)
}

/** Build a switched-source row under the active detail origin; stored attribution is only a fallback. */
internal fun WatchProgress.forSwitchedSource(
    targetSeriesId: String,
    targetTitle: String,
    targetCover: String,
    updatedAt: Long,
    origin: HomeFolderPlaybackOrigin?,
): WatchProgress {
    val explicitOrigin = origin?.takeIf { it.folderId.isNotBlank() }
    val storedOrigin = homeGroupId.takeIf { it.isNotBlank() }?.let { HomeFolderPlaybackOrigin(it, homeGroupAdult) }
    val resolvedOrigin = explicitOrigin ?: storedOrigin
    return WatchProgress(
        seriesId = targetSeriesId,
        title = targetTitle,
        cover = targetCover,
        episodeIndex = (episodeNumber - 1).coerceAtLeast(0),
        episodeNumber = episodeNumber.coerceAtLeast(1),
        seconds = seconds,
        duration = duration,
        updatedAt = updatedAt,
        homeGroupId = resolvedOrigin?.folderId ?: homeGroupId,
        homeGroupAdult = resolvedOrigin?.adult ?: homeGroupAdult,
    )
}

/** Apply the active folder origin to a player's subsequent progress write. */
internal fun WatchProgress.withHomeFolderOrigin(origin: HomeFolderPlaybackOrigin?): WatchProgress {
    val explicitOrigin = origin?.takeIf { it.folderId.isNotBlank() } ?: return this
    if (homeGroupId.isNotBlank() && homeGroupId != explicitOrigin.folderId) return this
    return copy(homeGroupId = explicitOrigin.folderId, homeGroupAdult = explicitOrigin.adult)
}

/** Prefer an existing target's progress; otherwise copy the current row when switching sources. */
internal fun switchedSourceProgress(
    current: WatchProgress?,
    target: WatchProgress?,
    targetSeriesId: String,
    targetTitle: String,
    targetCover: String,
    updatedAt: Long,
    origin: HomeFolderPlaybackOrigin?,
): WatchProgress? {
    val explicitOrigin = origin?.takeIf { it.folderId.isNotBlank() }
    if (target != null) {
        val targetOrigin = target.homeGroupId.takeIf { it.isNotBlank() }
            ?.let { HomeFolderPlaybackOrigin(it, target.homeGroupAdult) } ?: explicitOrigin
        return target.copy(updatedAt = updatedAt).withHomeFolderOrigin(targetOrigin)
    }
    return current?.forSwitchedSource(
        targetSeriesId = targetSeriesId,
        targetTitle = targetTitle,
        targetCover = targetCover,
        updatedAt = updatedAt,
        origin = explicitOrigin,
    )
}

/** Exact folder IDs take precedence; only blank-ID legacy rows use a confirmed SID/source-key match. */
internal fun visibleHistoryForAdultFolderIds(
    history: List<WatchProgress>,
    adultFolderIds: Set<String>,
    adultUnlocked: Boolean,
    adultFolderSourceKeys: Set<String> = emptySet(),
): List<WatchProgress> = if (adultUnlocked || (adultFolderIds.isEmpty() && adultFolderSourceKeys.isEmpty())) history
else history.filterNot { row ->
    if (row.homeGroupId.isNotBlank()) row.homeGroupId in adultFolderIds
    else confirmedHomeSourceKeyForHistorySid(row.seriesId)?.let(adultFolderSourceKeys::contains) == true
}

/** LWW tombstone metadata so deleted or cleared search history is never resurrected by backup / WebDAV merge. */
data class SearchHistoryMeta(
    val added: Map<String, Long> = emptyMap(),
    val deleted: Map<String, Long> = emptyMap(),
    val clearedAt: Long = 0L,
) {
    fun toJSON(): JSONObject = JSONObject().apply {
        put("added", JSONObject().apply { added.forEach { (k, v) -> put(k, v) } })
        put("deleted", JSONObject().apply { deleted.forEach { (k, v) -> put(k, v) } })
        put("clearedAt", clearedAt)
    }

    companion object {
        fun fromJSON(raw: String?): SearchHistoryMeta {
            if (raw.isNullOrBlank()) return SearchHistoryMeta()
            return runCatching { fromJSON(JSONObject(raw)) }.getOrDefault(SearchHistoryMeta())
        }

        fun fromJSON(o: JSONObject?): SearchHistoryMeta {
            if (o == null) return SearchHistoryMeta()
            val added = LinkedHashMap<String, Long>()
            o.optJSONObject("added")?.let { a -> a.keys().forEach { k -> added[k] = a.optLong(k, 0L) } }
            val deleted = LinkedHashMap<String, Long>()
            o.optJSONObject("deleted")?.let { d -> d.keys().forEach { k -> deleted[k] = d.optLong(k, 0L) } }
            return SearchHistoryMeta(added = added, deleted = deleted, clearedAt = o.optLong("clearedAt", 0L))
        }
    }
}

/** LWW tombstone metadata so deleted or cleared watch/playback history is never resurrected by sync. */
data class WatchHistoryMeta(
    val deleted: Map<String, Long> = emptyMap(),
    val clearedAt: Long = 0L,
    val adultDeleted: Map<String, Map<String, Long>> = emptyMap(),
    val adultClearedAt: Map<String, Long> = emptyMap(),
) {
    fun toJSON(): JSONObject = JSONObject().apply {
        put("deleted", JSONObject().apply { deleted.forEach { (k, v) -> put(k, v) } })
        put("clearedAt", clearedAt)
        put("adultDeleted", JSONObject().apply {
            adultDeleted.forEach { (folderId, items) -> put(folderId, JSONObject().apply { items.forEach { (sid, at) -> put(sid, at) } }) }
        })
        put("adultClearedAt", JSONObject().apply { adultClearedAt.forEach { (folderId, at) -> put(folderId, at) } })
    }

    companion object {
        fun fromJSON(raw: String?): WatchHistoryMeta {
            if (raw.isNullOrBlank()) return WatchHistoryMeta()
            return runCatching { fromJSON(JSONObject(raw)) }.getOrDefault(WatchHistoryMeta())
        }

        fun fromJSON(o: JSONObject?): WatchHistoryMeta {
            if (o == null) return WatchHistoryMeta()
            val deleted = LinkedHashMap<String, Long>()
            o.optJSONObject("deleted")?.let { d -> d.keys().forEach { k -> deleted[k] = d.optLong(k, 0L) } }
            val adultDeleted = LinkedHashMap<String, Map<String, Long>>()
            o.optJSONObject("adultDeleted")?.let { folders ->
                folders.keys().forEach { folderId ->
                    val records = folders.optJSONObject(folderId) ?: return@forEach
                    val bySid = LinkedHashMap<String, Long>()
                    records.keys().forEach { sid -> bySid[sid] = records.optLong(sid, 0L) }
                    adultDeleted[folderId] = bySid
                }
            }
            val adultClearedAt = LinkedHashMap<String, Long>()
            o.optJSONObject("adultClearedAt")?.let { folders -> folders.keys().forEach { folderId -> adultClearedAt[folderId] = folders.optLong(folderId, 0L) } }
            return WatchHistoryMeta(deleted = deleted, clearedAt = o.optLong("clearedAt", 0L), adultDeleted = adultDeleted, adultClearedAt = adultClearedAt)
        }
    }
}

/** LWW tombstone metadata so removed or cleared favorites are never resurrected by sync. */
data class FavoritesMeta(
    val added: Map<String, Long> = emptyMap(),
    val deleted: Map<String, Long> = emptyMap(),
    val clearedAt: Long = 0L,
) {
    fun toJSON(): JSONObject = JSONObject().apply {
        put("added", JSONObject().apply { added.forEach { (k, v) -> put(k, v) } })
        put("deleted", JSONObject().apply { deleted.forEach { (k, v) -> put(k, v) } })
        put("clearedAt", clearedAt)
    }

    companion object {
        fun fromJSON(raw: String?): FavoritesMeta {
            if (raw.isNullOrBlank()) return FavoritesMeta()
            return runCatching { fromJSON(JSONObject(raw)) }.getOrDefault(FavoritesMeta())
        }

        fun fromJSON(o: JSONObject?): FavoritesMeta {
            if (o == null) return FavoritesMeta()
            val added = LinkedHashMap<String, Long>()
            o.optJSONObject("added")?.let { a -> a.keys().forEach { k -> added[k] = a.optLong(k, 0L) } }
            val deleted = LinkedHashMap<String, Long>()
            o.optJSONObject("deleted")?.let { d -> d.keys().forEach { k -> deleted[k] = d.optLong(k, 0L) } }
            return FavoritesMeta(added = added, deleted = deleted, clearedAt = o.optLong("clearedAt", 0L))
        }
    }
}

/** iOS LibraryStore: history (continue watching) + favourites + per-series playback choices. Main thread only. */
class LibraryStore(ctx: Context) {
    private val sp = ctx.getSharedPreferences("library", Context.MODE_PRIVATE)
    // Progress is recorded every few seconds while playing: serialising up to 200 entries must not cost a frame.
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private var pendingSave: Job? = null

    val history = mutableStateListOf<WatchProgress>()
    /** Adult-folder entries live in per-folder preference partitions and are loaded only after access is granted. */
    private val adultHistoryCache = mutableStateMapOf<String, List<WatchProgress>>()
    private val historyDeleted = LinkedHashMap<String, Long>()
    private var historyClearedAt: Long = 0L
    val favorites = mutableStateMapOf<String, Triple<String, String, Long>>()
    private val favAdded = LinkedHashMap<String, Long>()
    private val favDeleted = LinkedHashMap<String, Long>()
    private var favClearedAt: Long = 0L
    val searchHistory = mutableStateListOf<String>()
    private val searchAdded = LinkedHashMap<String, Long>()
    private val searchDeleted = LinkedHashMap<String, Long>()
    private var searchClearedAt: Long = 0L
    private val lineChoice = LinkedHashMap<String, String>()
    private val qualityChoice = LinkedHashMap<String, String>()

    private val peekCache = java.util.concurrent.ConcurrentHashMap<String, Pair<String, String>>()

    init {
        loadFromPrefsLocked()
    }

    private fun loadFromPrefsLocked() {
        history.clear()
        adultHistoryCache.clear()
        historyDeleted.clear()
        historyClearedAt = 0L
        favorites.clear()
        favAdded.clear()
        favDeleted.clear()
        favClearedAt = 0L
        lineChoice.clear()
        qualityChoice.clear()
        searchHistory.clear()
        searchAdded.clear()
        searchDeleted.clear()
        searchClearedAt = 0L
        peekCache.clear()
        runCatching {
            val a = JSONArray(sp.getString("history", "[]"))
            val adultMigrations = LinkedHashMap<String, JSONArray>()
            for (i in 0 until a.length()) a.getJSONObject(i).let {
                val sid = normalizePortableSid(it.getString("sid"))
                val wp = watchProgressFromJson(it, sid)
                if (wp.homeGroupAdult && wp.homeGroupId.isNotBlank()) {
                    adultMigrations.getOrPut(wp.homeGroupId) { JSONArray() }.put(it)
                } else {
                    history.add(wp)
                    updatePeek(wp.seriesId, wp.title, wp.cover)
                }
            }
            adultMigrations.forEach { (folderId, items) ->
                val key = adultHistoryKey(folderId)
                if (sp.getString(key, null).isNullOrBlank()) sp.edit().putString(key, items.toString()).apply()
                addAdultFolderIndex(folderId)
            }
            val f = JSONObject(sp.getString("fav", "{}"))
            f.keys().forEach { rawK ->
                val k = normalizePortableSid(rawK)
                f.getJSONObject(rawK).let {
                    val t = it.optString("title"); val c = it.optString("cover"); val at = it.optLong("at")
                    favorites[k] = Triple(t, c, at)
                    if (at > 0L) favAdded[k] = at
                    updatePeek(k, t, c)
                }
            }
        }
        val hMeta = WatchHistoryMeta.fromJSON(sp.getString("historyMeta", null))
        hMeta.deleted.forEach { (k, v) -> historyDeleted[normalizePortableSid(k)] = v }
        historyClearedAt = hMeta.clearedAt
        val fMeta = FavoritesMeta.fromJSON(sp.getString("favMeta", null))
        fMeta.added.forEach { (k, v) ->
            val nk = normalizePortableSid(k)
            if (v > (favAdded[nk] ?: 0L)) favAdded[nk] = v
        }
        fMeta.deleted.forEach { (k, v) -> favDeleted[normalizePortableSid(k)] = v }
        favClearedAt = fMeta.clearedAt
        runCatching {
            readMap("lineChoice", lineChoice)
            val normalizedLines = LinkedHashMap<String, String>()
            lineChoice.forEach { (k, v) -> normalizedLines[normalizePortableSid(k)] = v }
            lineChoice.clear(); lineChoice.putAll(normalizedLines)
        }
        runCatching { readMap("qualityChoice", qualityChoice) }
        val meta = SearchHistoryMeta.fromJSON(sp.getString("searchMeta", null))
        searchAdded.putAll(meta.added)
        searchDeleted.putAll(meta.deleted)
        searchClearedAt = meta.clearedAt
        runCatching {
            val a = JSONArray(sp.getString("search", "[]"))
            val seen = LinkedHashSet<String>()
            for (i in 0 until a.length()) {
                val term = a.optString(i).trim()
                if (term.isNotEmpty() && seen.add(term)) searchHistory.add(term)
            }
        }
    }

    private fun watchProgressFromJson(o: JSONObject, sid: String): WatchProgress = WatchProgress(
        seriesId = sid,
        title = o.optString("title"),
        cover = o.optString("cover"),
        episodeIndex = o.optInt("idx"),
        episodeNumber = o.optInt("ep", 1),
        seconds = o.optDouble("sec", 0.0),
        duration = o.optDouble("dur", 0.0),
        updatedAt = o.optLong("at"),
        episodeTitle = o.optString("epTitle"),
        episodeGroup = o.optString("epGroup"),
        homeGroupId = o.optString("homeGroupId"),
        homeGroupAdult = o.optBoolean("homeGroupAdult", false),
    )

    private fun adultHistoryKey(folderId: String): String = ADULT_HISTORY_PREFIX +
        Base64.encodeToString(folderId.toByteArray(Charsets.UTF_8), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

    private fun adultHistoryMetaKey(folderId: String): String = ADULT_HISTORY_META_PREFIX +
        Base64.encodeToString(folderId.toByteArray(Charsets.UTF_8), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

    private fun readAdultHistoryMeta(folderId: String): WatchHistoryMeta =
        WatchHistoryMeta.fromJSON(sp.getString(adultHistoryMetaKey(folderId), null))

    private fun writeAdultHistoryMeta(folderId: String, meta: WatchHistoryMeta) {
        sp.edit().putString(adultHistoryMetaKey(folderId), meta.toJSON().toString()).apply()
    }

    private fun storedAdultFolderIds(): Set<String> = runCatching {
        val a = JSONArray(sp.getString(ADULT_HISTORY_INDEX, "[]") ?: "[]")
        buildSet { for (i in 0 until a.length()) a.optString(i).takeIf(String::isNotBlank)?.let(::add) }
    }.getOrDefault(emptySet())

    private fun addAdultFolderIndex(folderId: String) {
        sp.edit().putString(ADULT_HISTORY_INDEX, JSONArray((storedAdultFolderIds() + folderId).sorted()).toString()).apply()
    }

    private fun writeAdultFolderHistory(folderId: String, items: List<WatchProgress>) {
        val arr = JSONArray()
        items.forEach { p ->
            arr.put(JSONObject().put("sid", p.seriesId).put("title", p.title).put("cover", p.cover).put("idx", p.episodeIndex)
                .put("ep", p.episodeNumber).put("sec", p.seconds).put("dur", p.duration).put("at", p.updatedAt)
                .put("epTitle", p.episodeTitle).put("epGroup", p.episodeGroup).put("homeGroupId", p.homeGroupId).put("homeGroupAdult", true))
        }
        sp.edit().putString(adultHistoryKey(folderId), arr.toString()).apply()
    }

    private fun readAdultFolderHistory(folderId: String): List<WatchProgress> {
        adultHistoryCache[folderId]?.let { return it }
        val parsed = runCatching {
            val a = JSONArray(sp.getString(adultHistoryKey(folderId), "[]") ?: "[]")
            buildList {
                for (i in 0 until a.length()) {
                    val o = a.optJSONObject(i) ?: continue
                    val sid = normalizePortableSid(o.optString("sid"))
                    if (sid.isNotBlank()) add(watchProgressFromJson(o, sid))
                }
            }
        }.getOrDefault(emptyList())
        adultHistoryCache[folderId] = parsed
        return parsed
    }

    private fun updatePeek(sid: String, title: String, cover: String) {
        if (sid.isEmpty()) return
        val prev = peekCache[sid]
        val t = title.ifEmpty { prev?.first.orEmpty() }
        val c = cover.ifEmpty { prev?.second.orEmpty() }
        if (t.isNotEmpty() || c.isNotEmpty()) peekCache[sid] = t to c
    }

    /** Thread-safe cover/title peek (safe to call from Dispatchers.IO without touching Compose snapshot state). */
    fun peekTitleSafe(sid: String): String = peekCache[sid]?.first.orEmpty()
    fun peekCoverSafe(sid: String): String = peekCache[sid]?.second.orEmpty()

    /** Warm peek (title/cover) from rows already cleared for display. Only call on unlocked paths for adult partitions. */
    private fun warmPeekCache(rows: List<WatchProgress>) {
        for (p in rows) updatePeek(normalizePortableSid(p.seriesId), p.title, p.cover)
    }

    fun watchHistoryMeta(): WatchHistoryMeta {
        val adultMeta = storedAdultFolderIds().associateWith(::readAdultHistoryMeta)
        return WatchHistoryMeta(
            deleted = historyDeleted.toMap(),
            clearedAt = historyClearedAt,
            adultDeleted = adultMeta.mapNotNull { (folderId, meta) -> meta.deleted.takeIf { it.isNotEmpty() }?.let { folderId to it } }.toMap(),
            adultClearedAt = adultMeta.mapNotNull { (folderId, meta) -> meta.clearedAt.takeIf { it > 0L }?.let { folderId to it } }.toMap(),
        )
    }

    fun favoritesMeta(): FavoritesMeta = FavoritesMeta(
        added = favAdded.toMap(),
        deleted = favDeleted.toMap(),
        clearedAt = favClearedAt,
    )

    fun searchHistoryMeta(): SearchHistoryMeta = SearchHistoryMeta(
        added = searchAdded.toMap(),
        deleted = searchDeleted.toMap(),
        clearedAt = searchClearedAt,
    )

    fun addSearch(q: String) {
        val term = q.trim()
        if (term.isEmpty()) return
        val now = System.currentTimeMillis()
        searchHistory.remove(term)
        searchHistory.add(0, term)
        while (searchHistory.size > SEARCH_HISTORY_LIMIT) searchHistory.removeAt(SEARCH_HISTORY_LIMIT)
        searchAdded[term] = now
        searchDeleted.remove(term)
        trimSearchMeta()
        saveSearch()
    }

    fun removeSearch(q: String) {
        val term = q.trim()
        if (term.isEmpty()) return
        val now = System.currentTimeMillis()
        searchHistory.removeAll { it == q || it.trim() == term }
        searchAdded.remove(q)
        searchAdded.remove(term)
        searchDeleted[term] = now
        trimSearchMeta()
        saveSearch()
    }

    fun clearSearch() {
        val now = System.currentTimeMillis()
        for (term in searchHistory) {
            val t = term.trim()
            if (t.isNotEmpty()) searchDeleted[t] = now
        }
        searchHistory.clear()
        searchAdded.clear()
        searchClearedAt = now
        trimSearchMeta()
        saveSearch()
    }

    private fun trimSearchMeta() {
        val active = searchHistory.toHashSet()
        searchAdded.keys.retainAll(active)
        if (searchDeleted.size > MAX_SEARCH_TOMBSTONES) {
            val keep = searchDeleted.entries.sortedByDescending { it.value }.take(MAX_SEARCH_TOMBSTONES)
            searchDeleted.clear()
            keep.forEach { (k, v) -> searchDeleted[k] = v }
        }
    }

    private fun saveSearch() {
        sp.edit()
            .putString("search", JSONArray(searchHistory.toList()).toString())
            .putString("searchMeta", searchHistoryMeta().toJSON().toString())
            .apply()
    }

    /** Raw history projection for internal compatibility only; UI must use [visibleContinueWatching]. */
    @Deprecated("Use visibleContinueWatching(adultFolderIds, adultUnlocked) for displayed rows.")
    val continueWatching: List<WatchProgress> get() = history.sortedByDescending { it.updatedAt }
    fun progress(sid: String): WatchProgress? = history.firstOrNull { it.seriesId == sid }

    fun visibleProgress(
        adultFolderIds: Set<String>,
        adultUnlocked: Boolean,
        sid: String,
        adultFolderSourceKeys: Set<String> = emptySet(),
    ): WatchProgress? = visibleHistoryUnmerged(adultFolderIds, adultUnlocked, adultFolderSourceKeys).firstOrNull { it.seriesId == sid }

    /** Ordinary history stays resident; adult partitions are read only after the process gate opens. */
    fun visibleHistoryUnmerged(
        adultFolderIds: Set<String>,
        adultUnlocked: Boolean,
        adultFolderSourceKeys: Set<String> = emptySet(),
    ): List<WatchProgress> {
        val ordinary = visibleHistoryForAdultFolderIds(history.toList(), adultFolderIds, adultUnlocked, adultFolderSourceKeys)
        val adult = if (adultUnlocked) storedAdultFolderIds().flatMap(::readAdultFolderHistory).also(::warmPeekCache) else emptyList()
        return (ordinary + adult).sortedByDescending { it.updatedAt }.distinctBy { it.homeGroupId to it.seriesId }
    }

    /** Displayed history: seasons of one series (same source, same base title) show only the latest-watched season. Internal progress stays per-sid. */
    fun visibleHistory(
        adultFolderIds: Set<String>,
        adultUnlocked: Boolean,
        adultFolderSourceKeys: Set<String> = emptySet(),
    ): List<WatchProgress> = mergedSeasonHistory(visibleHistoryUnmerged(adultFolderIds, adultUnlocked, adultFolderSourceKeys))

    /** Continue-watching rows use the same exact-ID / confirmed-source gate as history. */
    fun visibleContinueWatching(
        adultFolderIds: Set<String>,
        adultUnlocked: Boolean,
        folderId: String? = null,
        folderAdult: Boolean = false,
        adultFolderSourceKeys: Set<String> = emptySet(),
        folderSourceKeys: Set<String> = emptySet(),
    ): List<WatchProgress> {
        val candidates = when {
            // Display shelf only: once the process gate is open, an adult folder's
            // Continue Watching shows the same global visible history as every
            // ordinary shelf (boss 1.0.101 report: hidden-folder history showed
            // only hidden rows). Locked stays empty, so nothing leaks. Exact
            // per-folder reads (historyForFolder / progressForFolder) keep the
            // partition isolation used for attribution and source switching.
            folderAdult -> if (adultUnlocked) {
                visibleHistory(adultFolderIds, adultUnlocked = true, adultFolderSourceKeys)
            } else emptyList()
            !folderId.isNullOrBlank() -> historyForFolder(
                folderId,
                folderAdult = false,
                adultUnlocked = adultUnlocked,
                adultFolderIds = adultFolderIds,
                adultFolderSourceKeys = adultFolderSourceKeys,
                folderSourceKeys = folderSourceKeys,
            )
            else -> visibleHistory(adultFolderIds, adultUnlocked, adultFolderSourceKeys)
        }
        return mergedSeasonHistory(
            visibleHistoryForAdultFolderIds(candidates, adultFolderIds, adultUnlocked, adultFolderSourceKeys)
                .sortedByDescending { it.updatedAt },
        )
    }

    fun historyForFolder(
        folderId: String,
        folderAdult: Boolean,
        adultUnlocked: Boolean,
        adultFolderIds: Set<String>,
        adultFolderSourceKeys: Set<String> = emptySet(),
        folderSourceKeys: Set<String> = emptySet(),
    ): List<WatchProgress> {
        if (folderAdult && !adultUnlocked) return emptyList()
        return if (folderAdult) {
            val belongsToFolder: (WatchProgress) -> Boolean = { row ->
                row.homeGroupId == folderId || (row.homeGroupId.isBlank() &&
                    confirmedHomeSourceKeyForHistorySid(row.seriesId)?.let(folderSourceKeys::contains) == true)
            }
            (history.filter(belongsToFolder) + readAdultFolderHistory(folderId).filter(belongsToFolder))
                .sortedByDescending { it.updatedAt }
                .distinctBy { it.seriesId }
                .also(::warmPeekCache)
        } else {
            val ordinary = visibleHistoryForAdultFolderIds(history.toList(), adultFolderIds, adultUnlocked, adultFolderSourceKeys)
            // Gate explicitly open: every adult partition joins ordinary shelves, exactly as
            // global history does. Gate locked: no adult rows at all.
            val adult = if (adultUnlocked) storedAdultFolderIds().flatMap(::readAdultFolderHistory).also(::warmPeekCache) else emptyList()
            (ordinary + adult).sortedByDescending { it.updatedAt }.distinctBy { it.homeGroupId to it.seriesId }
        }
    }

    fun progressForFolder(
        sid: String,
        origin: HomeFolderPlaybackOrigin?,
        adultUnlocked: Boolean,
        adultFolderIds: Set<String>,
        adultFolderSourceKeys: Set<String> = emptySet(),
        folderSourceKeys: Set<String> = emptySet(),
    ): WatchProgress? {
        if (origin == null || origin.folderId.isBlank()) return visibleProgress(adultFolderIds, adultUnlocked, sid, adultFolderSourceKeys)
        if (origin.adult) {
            if (!adultUnlocked) return null
            return historyForFolder(
                origin.folderId,
                folderAdult = true,
                adultUnlocked = true,
                adultFolderIds = adultFolderIds,
                adultFolderSourceKeys = adultFolderSourceKeys,
                folderSourceKeys = folderSourceKeys,
            )
                .firstOrNull { it.seriesId == sid }
        }
        val scoped = historyForFolder(
            origin.folderId,
            folderAdult = false,
            adultUnlocked = adultUnlocked,
            adultFolderIds = adultFolderIds,
            adultFolderSourceKeys = adultFolderSourceKeys,
            folderSourceKeys = folderSourceKeys,
        )
        return scoped.firstOrNull { it.seriesId == sid } ?: visibleProgress(adultFolderIds, adultUnlocked, sid, adultFolderSourceKeys)
    }

    /** Backup/sync call this explicitly to preserve every stored partition. */
    fun exportHistoryWithAdults(): List<WatchProgress> =
        (history.toList() + storedAdultFolderIds().flatMap(::readAdultFolderHistory))
            .sortedByDescending { it.updatedAt }
            .distinctBy { it.homeGroupId to it.seriesId }

    fun record(p: WatchProgress) {
        val sid = normalizePortableSid(p.seriesId)
        // A progress rewrite without an origin (e.g. rewatching by tapping a history
        // row, whose detail/player route carries no home origin, and whose sid cannot
        // be re-resolved to a folder) must not erase the stored row's folder
        // attribution. Keep the existing homeGroupId/homeGroupAdult for the same sid,
        // otherwise the row becomes unassigned and stops being filtered out when its
        // folder/source is hidden again.
        val effective = if (p.homeGroupId.isBlank()) {
            history.firstOrNull { normalizePortableSid(it.seriesId) == sid && it.homeGroupId.isNotBlank() }
                ?.let { p.copy(homeGroupId = it.homeGroupId, homeGroupAdult = it.homeGroupAdult) } ?: p
        } else p
        // A rewrite whose detail carried no cover (plugin detail JSON often omits
        // it) must not erase the stored cover/title: fall back to the existing row
        // for this sid, then to the peek cache warmed from visible rows.
        val existingForCover = if (effective.homeGroupAdult && effective.homeGroupId.isNotBlank()) {
            readAdultFolderHistory(effective.homeGroupId).firstOrNull { normalizePortableSid(it.seriesId) == sid }
                ?: history.firstOrNull { normalizePortableSid(it.seriesId) == sid }
        } else {
            history.firstOrNull { normalizePortableSid(it.seriesId) == sid }
        }
        val preserved = effective.copy(
            title = effective.title.ifBlank { existingForCover?.title.orEmpty().ifBlank { peekCache[sid]?.first.orEmpty() } },
            cover = effective.cover.ifBlank { existingForCover?.cover.orEmpty().ifBlank { peekCache[sid]?.second.orEmpty() } },
        )
        if (preserved.homeGroupAdult && preserved.homeGroupId.isNotBlank()) {
            val meta = readAdultHistoryMeta(effective.homeGroupId)
            val floor = maxOf(meta.deleted[sid] ?: 0L, meta.clearedAt)
            val timestamp = maxOf(effective.updatedAt, floor + 1L)
            val folderItems = readAdultFolderHistory(effective.homeGroupId).toMutableList()
            val normalizedAdult = preserved.copy(seriesId = sid, updatedAt = timestamp, homeGroupAdult = true)
            folderItems.removeAll { it.seriesId == sid }
            folderItems.add(0, normalizedAdult)
            while (folderItems.size > 200) folderItems.removeAt(folderItems.lastIndex)
            adultHistoryCache[effective.homeGroupId] = folderItems
            addAdultFolderIndex(effective.homeGroupId)
            writeAdultFolderHistory(effective.homeGroupId, folderItems)
            writeAdultHistoryMeta(effective.homeGroupId, meta.copy(deleted = meta.deleted - sid))
            updatePeek(normalizedAdult.seriesId, normalizedAdult.title, normalizedAdult.cover)
            return
        }
        val floor = maxOf(historyDeleted[sid] ?: 0L, historyClearedAt)
        val ts = maxOf(preserved.updatedAt, floor + 1L)
        historyDeleted.remove(sid)
        val normalized = preserved.copy(seriesId = sid, updatedAt = ts)
        history.removeAll { it.seriesId == sid }
        history.add(0, normalized)
        while (history.size > 200) history.removeAt(history.size - 1)
        updatePeek(normalized.seriesId, normalized.title, normalized.cover)
        save()
    }

    /**
     * Automatically repair stock history rows whose folder attribution an older build
     * rewrote (or never wrote) by resolving each sid to its unique confirmed owning
     * folder. Only uniquely confirmed ownership is touched: shared, unconfirmed and
     * missing-source rows are left exactly as stored. Ordinary rows owned by an adult
     * folder are sealed into that adult partition even while locked (internal storage
     * only; locked shelves still never show it), so they stop leaking into ordinary
     * Continue Watching. Adult-partition rows are only touched when [adultUnlocked]
     * is true; while locked they are not loaded at all.
     *
     * Returns the number of rows repaired. Progress, timestamps and list order of
     * in-place repairs are preserved, and the pass is idempotent.
     */
    fun repairMisattributedHistoryRows(folders: List<HomeFolder>, adultUnlocked: Boolean): Int {
        if (folders.isEmpty()) return 0
        var repaired = 0
        var ordinaryChanged = false

        for (row in history.toList()) {
            val owner = uniqueConfirmedHistoryOwner(folders, row.seriesId) ?: continue
            if (row.homeGroupId == owner.folderId && row.homeGroupAdult == owner.adult) continue
            val sid = normalizePortableSid(row.seriesId)
            if (!owner.adult) {
                val index = history.indexOfFirst {
                    normalizePortableSid(it.seriesId) == sid && it.homeGroupId == row.homeGroupId && it.updatedAt == row.updatedAt
                }
                if (index < 0) continue
                history[index] = row.copy(homeGroupId = owner.folderId, homeGroupAdult = false)
                ordinaryChanged = true
                repaired++
            } else {
                val existingAdult = readAdultFolderHistory(owner.folderId)
                    .firstOrNull { normalizePortableSid(it.seriesId) == sid }
                val removed = history.removeAll {
                    normalizePortableSid(it.seriesId) == sid && it.homeGroupId == row.homeGroupId && it.updatedAt == row.updatedAt
                }
                if (!removed) continue
                ordinaryChanged = true
                repaired++
                if (existingAdult == null || row.updatedAt > existingAdult.updatedAt) {
                    record(row.copy(seriesId = sid, homeGroupId = owner.folderId, homeGroupAdult = true))
                }
            }
        }

        if (adultUnlocked) {
            val adultRows = storedAdultFolderIds().flatMap { folderId ->
                readAdultFolderHistory(folderId).map { folderId to it }
            }
            for ((sourceFolderId, row) in adultRows) {
                val owner = uniqueConfirmedHistoryOwner(folders, row.seriesId) ?: continue
                if (owner.adult && owner.folderId == sourceFolderId && row.homeGroupId == owner.folderId) continue
                val sid = normalizePortableSid(row.seriesId)
                if (owner.adult && owner.folderId == sourceFolderId) {
                    val items = readAdultFolderHistory(sourceFolderId).map {
                        if (normalizePortableSid(it.seriesId) == sid && it.homeGroupId == row.homeGroupId && it.updatedAt == row.updatedAt) {
                            it.copy(homeGroupId = owner.folderId, homeGroupAdult = true)
                        } else it
                    }
                    adultHistoryCache[sourceFolderId] = items
                    writeAdultFolderHistory(sourceFolderId, items)
                    repaired++
                } else if (owner.adult) {
                    val existingDest = readAdultFolderHistory(owner.folderId)
                        .firstOrNull { normalizePortableSid(it.seriesId) == sid }
                    val sourceItems = readAdultFolderHistory(sourceFolderId).filterNot {
                        normalizePortableSid(it.seriesId) == sid && it.homeGroupId == row.homeGroupId && it.updatedAt == row.updatedAt
                    }
                    adultHistoryCache[sourceFolderId] = sourceItems
                    writeAdultFolderHistory(sourceFolderId, sourceItems)
                    repaired++
                    if (existingDest == null || row.updatedAt > existingDest.updatedAt) {
                        record(row.copy(seriesId = sid, homeGroupId = owner.folderId, homeGroupAdult = true))
                    }
                } else {
                    val existingOrdinary = history.firstOrNull {
                        normalizePortableSid(it.seriesId) == sid && it.homeGroupId == owner.folderId
                    }
                    val sourceItems = readAdultFolderHistory(sourceFolderId).filterNot {
                        normalizePortableSid(it.seriesId) == sid && it.homeGroupId == row.homeGroupId && it.updatedAt == row.updatedAt
                    }
                    adultHistoryCache[sourceFolderId] = sourceItems
                    writeAdultFolderHistory(sourceFolderId, sourceItems)
                    repaired++
                    if (existingOrdinary == null || row.updatedAt > existingOrdinary.updatedAt) {
                        record(row.copy(seriesId = sid, homeGroupId = owner.folderId, homeGroupAdult = false))
                    }
                }
            }
        }

        if (ordinaryChanged) save()
        return repaired
    }

    /**
     * Drop ordinary-history rows for [sid] attributed to one of [folderIds]. Used by the
     * playback writer to clear an earlier misattributed duplicate (written under a page
     * folder that does not own this sid's source) once the real owner row is saved, so the
     * duplicate cannot resurface when its real (adult) folder locks again. Ordinary rows
     * attributed to other folders stay untouched: partitions remain isolated.
     */
    fun removeOrdinaryHistoryRowsForFolders(sid: String, folderIds: Set<String>) {
        if (folderIds.isEmpty()) return
        val normalizedSid = normalizePortableSid(sid)
        if (history.removeAll {
                normalizePortableSid(it.seriesId) == normalizedSid && it.homeGroupId in folderIds
            }
        ) save()
    }

    fun clearHistory(
        keepAdultPartitions: Boolean = false,
        preserveOrdinaryHistoryFolderIds: Set<String> = emptySet(),
        preserveOrdinaryHistorySourceKeys: Set<String> = emptySet(),
    ) {
        val allAdultIds = storedAdultFolderIds()
        val adultIds = if (keepAdultPartitions) emptyList() else allAdultIds
        val now = System.currentTimeMillis()
        adultIds.forEach { folderId ->
            val items = readAdultFolderHistory(folderId)
            val meta = readAdultHistoryMeta(folderId)
            val clearAt = maxOf(now, (items.maxOfOrNull { it.updatedAt } ?: 0L) + 1L, meta.clearedAt + 1L)
            adultHistoryCache[folderId] = emptyList()
            writeAdultFolderHistory(folderId, emptyList())
            writeAdultHistoryMeta(folderId, meta.copy(clearedAt = clearAt))
        }
        if (preserveOrdinaryHistoryFolderIds.isEmpty() && preserveOrdinaryHistorySourceKeys.isEmpty()) {
            val maxExisting = history.maxOfOrNull { it.updatedAt } ?: 0L
            val clearTs = maxOf(now, maxExisting + 1L, historyClearedAt + 1L)
            for (p in history) {
                val sid = normalizePortableSid(p.seriesId)
                historyDeleted[sid] = maxOf(clearTs, (historyDeleted[sid] ?: 0L) + 1L)
            }
            historyClearedAt = clearTs
            history.clear()
        } else {
            val isHiddenFolderRow = { p: WatchProgress ->
                if (p.homeGroupId.isNotBlank()) p.homeGroupId in preserveOrdinaryHistoryFolderIds
                else confirmedHomeSourceKeyForHistorySid(p.seriesId)?.let(preserveOrdinaryHistorySourceKeys::contains) == true
            }
            val retained = history.filter(isHiddenFolderRow)
            val visible = history.filterNot(isHiddenFolderRow)
            for (p in visible) {
                val sid = normalizePortableSid(p.seriesId)
                historyDeleted[sid] = maxOf(now, p.updatedAt + 1L, (historyDeleted[sid] ?: 0L) + 1L)
            }
            history.clear()
            history.addAll(retained)
        }
        trimHistoryMeta()
        save()
    }

    fun removeProgress(sid: String) {
        val nsid = normalizePortableSid(sid)
        val existingAt = history.firstOrNull { it.seriesId == nsid || it.seriesId == sid }?.updatedAt ?: 0L
        val now = System.currentTimeMillis()
        historyDeleted[nsid] = maxOf(now, existingAt + 1L, (historyDeleted[nsid] ?: 0L) + 1L)
        history.removeAll { it.seriesId == sid || it.seriesId == nsid }
        trimHistoryMeta()
        save()
    }

    fun removeProgress(progress: WatchProgress) {
        if (progress.homeGroupAdult && progress.homeGroupId.isNotBlank()) {
            val folderId = progress.homeGroupId
            val current = readAdultFolderHistory(folderId)
            val existingAt = current.firstOrNull { it.seriesId == progress.seriesId }?.updatedAt ?: 0L
            val meta = readAdultHistoryMeta(folderId)
            val deleted = LinkedHashMap(meta.deleted)
            deleted[progress.seriesId] = maxOf(System.currentTimeMillis(), existingAt + 1L, (deleted[progress.seriesId] ?: 0L) + 1L)
            val items = current.filterNot { it.seriesId == progress.seriesId }
            adultHistoryCache[folderId] = items
            writeAdultFolderHistory(folderId, items)
            writeAdultHistoryMeta(folderId, meta.copy(deleted = deleted))
        } else removeProgress(progress.seriesId)
    }

    /** Merges cloud watch history (e.g. from Hongguo account); manual sync (`restoreCleared = true`) restores cleared/deleted cloud entries. */
    fun mergeCloudWatchHistory(incoming: List<WatchProgress>, restoreCleared: Boolean = false): Int {
        if (incoming.isEmpty()) return 0
        val incomingSids = incoming.map { normalizePortableSid(it.seriesId) }.toHashSet()
        val (merged, mergedMeta) = mergeWatchHistoryState(
            localItems = history.toList(),
            localMeta = watchHistoryMeta(),
            incomingItems = incoming,
            incomingMeta = WatchHistoryMeta(),
            preferIncomingSyntheticOrder = true,
            restoreCleared = restoreCleared,
        )
        history.clear()
        history.addAll(merged)
        historyDeleted.clear(); historyDeleted.putAll(mergedMeta.deleted)
        historyClearedAt = mergedMeta.clearedAt
        for (p in merged) updatePeek(p.seriesId, p.title, p.cover)
        save()
        return merged.count { it.seriesId in incomingSids }
    }

    fun isFavorite(sid: String) = favorites.containsKey(normalizePortableSid(sid)) || favorites.containsKey(sid)

    fun toggleFavorite(sid: String, title: String, cover: String) {
        val nsid = normalizePortableSid(sid)
        val now = System.currentTimeMillis()
        val removed = favorites.remove(nsid) ?: favorites.remove(sid)
        val nowFavorite: Boolean
        if (removed == null) {
            val floor = maxOf(favDeleted[nsid] ?: 0L, favClearedAt)
            val ts = maxOf(now, floor + 1L)
            favorites[nsid] = Triple(title, cover, ts)
            favAdded[nsid] = ts
            favDeleted.remove(nsid)
            updatePeek(nsid, title, cover)
            nowFavorite = true
        } else {
            val prevAdd = maxOf(removed.third, favAdded[nsid] ?: 0L)
            favAdded.remove(nsid)
            favDeleted[nsid] = maxOf(now, prevAdd + 1L, (favDeleted[nsid] ?: 0L) + 1L)
            nowFavorite = false
        }
        trimFavMeta()
        save()
        app.iduanju.core.plugin.PluginVideo.parseSid(nsid)?.let { (pid, rawSid) ->
            runCatching { app.iduanju.IdjApp.instance.pluginAccounts.syncFavoriteAsync(pid, rawSid, nowFavorite) }
        }
    }

    fun removeFavorite(sid: String) {
        val nsid = normalizePortableSid(sid)
        val removed = favorites.remove(nsid) ?: favorites.remove(sid)
        val now = System.currentTimeMillis()
        val prevAdd = maxOf(removed?.third ?: 0L, favAdded[nsid] ?: 0L)
        favAdded.remove(nsid)
        favDeleted[nsid] = maxOf(now, prevAdd + 1L, (favDeleted[nsid] ?: 0L) + 1L)
        trimFavMeta()
        save()
        app.iduanju.core.plugin.PluginVideo.parseSid(nsid)?.let { (pid, rawSid) ->
            runCatching { app.iduanju.IdjApp.instance.pluginAccounts.syncFavoriteAsync(pid, rawSid, false) }
        }
    }

    /** Merges cloud favorites (e.g. from a logged-in plugin account) while respecting local LWW deletion tombstones. */
    fun mergeCloudFavorites(incoming: List<Triple<String, Pair<String, String>, Long>>) {
        if (incoming.isEmpty()) return
        val incFavMap = LinkedHashMap<String, Triple<String, String, Long>>()
        val incAdded = LinkedHashMap<String, Long>()
        for ((rawSid, pair, at) in incoming) {
            val nsid = normalizePortableSid(rawSid)
            incFavMap[nsid] = Triple(pair.first, pair.second, at)
            if (at > (incAdded[nsid] ?: 0L)) incAdded[nsid] = at
        }
        val (mergedFavs, mergedFMeta) = mergeFavoritesState(
            localItems = favorites.toMap(),
            localMeta = favoritesMeta(),
            incomingItems = incFavMap,
            incomingMeta = FavoritesMeta(added = incAdded),
        )
        favorites.clear()
        favorites.putAll(mergedFavs)
        favAdded.clear(); favAdded.putAll(mergedFMeta.added)
        favDeleted.clear(); favDeleted.putAll(mergedFMeta.deleted)
        favClearedAt = mergedFMeta.clearedAt
        for ((sid, v) in mergedFavs) updatePeek(sid, v.first, v.second)
        save()
    }

    fun removeFavorites(sids: Collection<String>) {
        if (sids.isEmpty()) return
        val now = System.currentTimeMillis()
        for (raw in sids) {
            val nsid = normalizePortableSid(raw)
            val removed = favorites.remove(nsid) ?: favorites.remove(raw)
            val prevAdd = maxOf(removed?.third ?: 0L, favAdded[nsid] ?: 0L)
            favAdded.remove(nsid)
            favDeleted[nsid] = maxOf(now, prevAdd + 1L, (favDeleted[nsid] ?: 0L) + 1L)
        }
        trimFavMeta()
        save()
    }

    fun clearFavorites() {
        val now = System.currentTimeMillis()
        val maxAdd = maxOf(favorites.values.maxOfOrNull { it.third } ?: 0L, favAdded.values.maxOrNull() ?: 0L)
        val clearTs = maxOf(now, maxAdd + 1L, favClearedAt + 1L)
        for (k in favorites.keys.toList()) {
            val nsid = normalizePortableSid(k)
            favAdded.remove(nsid)
            favDeleted[nsid] = maxOf(clearTs, (favDeleted[nsid] ?: 0L) + 1L)
        }
        favorites.clear()
        favAdded.clear()
        favClearedAt = clearTs
        trimFavMeta()
        save()
    }

    private fun trimHistoryMeta() {
        if (historyDeleted.size > MAX_HISTORY_TOMBSTONES) {
            val keep = historyDeleted.entries.sortedByDescending { it.value }.take(MAX_HISTORY_TOMBSTONES)
            historyDeleted.clear()
            keep.forEach { (k, v) -> historyDeleted[k] = v }
        }
    }

    private fun trimFavMeta() {
        val active = favorites.keys.toHashSet()
        favAdded.keys.retainAll(active)
        if (favDeleted.size > MAX_HISTORY_TOMBSTONES) {
            val keep = favDeleted.entries.sortedByDescending { it.value }.take(MAX_HISTORY_TOMBSTONES)
            favDeleted.clear()
            keep.forEach { (k, v) -> favDeleted[k] = v }
        }
    }

    /** Flush pending debounced writes synchronously before creating a backup or WebDAV sync. */
    fun flush() {
        pendingSave?.cancel()
        writeSnapshotSync(history.toList(), favorites.toMap(), watchHistoryMeta(), favoritesMeta())
        sp.edit()
            .putString("search", JSONArray(searchHistory.toList()).toString())
            .putString("searchMeta", searchHistoryMeta().toJSON().toString())
            .commit()
    }

    /** Reload all library state from SharedPreferences on Main thread after backup restore. */
    fun reloadFromPrefs() {
        pendingSave?.cancel()
        loadFromPrefsLocked()
    }

    /** Smart-merge incoming progress, favorites, and search history (all tombstone-aware) on Main thread. */
    fun mergePortable(
        incomingProgress: List<WatchProgress>,
        incomingFavorites: List<Triple<String, Pair<String, String>, Long>>,
        incomingSearch: List<String>,
        incomingSearchMeta: SearchHistoryMeta = SearchHistoryMeta(),
        incomingProgressMeta: WatchHistoryMeta = WatchHistoryMeta(),
        incomingFavoritesMeta: FavoritesMeta = FavoritesMeta(),
    ) {
        val incomingAdult = incomingProgress.filter { it.homeGroupAdult && it.homeGroupId.isNotBlank() }.groupBy { it.homeGroupId }
        val incomingOrdinary = incomingProgress.filterNot { it.homeGroupAdult && it.homeGroupId.isNotBlank() }
        if (incomingOrdinary.isNotEmpty() || incomingProgressMeta.clearedAt > 0L || incomingProgressMeta.deleted.isNotEmpty()) {
            val (mergedHistory, mergedHMeta) = mergeWatchHistoryState(
                localItems = history.toList(),
                localMeta = watchHistoryMeta(),
                incomingItems = incomingOrdinary,
                incomingMeta = incomingProgressMeta,
            )
            history.clear()
            history.addAll(mergedHistory)
            historyDeleted.clear(); historyDeleted.putAll(mergedHMeta.deleted)
            historyClearedAt = mergedHMeta.clearedAt
            for (p in mergedHistory) updatePeek(p.seriesId, p.title, p.cover)
        }
        val adultFolderIds = incomingAdult.keys + incomingProgressMeta.adultDeleted.keys + incomingProgressMeta.adultClearedAt.keys
        adultFolderIds.forEach { folderId ->
            val (merged, mergedMeta) = mergeWatchHistoryState(
                localItems = readAdultFolderHistory(folderId),
                localMeta = readAdultHistoryMeta(folderId),
                incomingItems = incomingAdult[folderId].orEmpty(),
                incomingMeta = WatchHistoryMeta(
                    deleted = incomingProgressMeta.adultDeleted[folderId].orEmpty(),
                    clearedAt = incomingProgressMeta.adultClearedAt[folderId] ?: 0L,
                ),
            )
            adultHistoryCache[folderId] = merged
            addAdultFolderIndex(folderId)
            writeAdultFolderHistory(folderId, merged)
            writeAdultHistoryMeta(folderId, mergedMeta.copy(adultDeleted = emptyMap(), adultClearedAt = emptyMap()))
        }

        if (incomingFavorites.isNotEmpty() || incomingFavoritesMeta.clearedAt > 0L || incomingFavoritesMeta.deleted.isNotEmpty()) {
            val incFavMap = LinkedHashMap<String, Triple<String, String, Long>>()
            val incAdded = LinkedHashMap(incomingFavoritesMeta.added)
            for ((rawSid, pair, at) in incomingFavorites) {
                val nsid = normalizePortableSid(rawSid)
                incFavMap[nsid] = Triple(pair.first, pair.second, at)
                if (at > (incAdded[nsid] ?: 0L)) incAdded[nsid] = at
            }
            val (mergedFavs, mergedFMeta) = mergeFavoritesState(
                localItems = favorites.toMap(),
                localMeta = favoritesMeta(),
                incomingItems = incFavMap,
                incomingMeta = incomingFavoritesMeta.copy(added = incAdded),
            )
            favorites.clear()
            favorites.putAll(mergedFavs)
            favAdded.clear(); favAdded.putAll(mergedFMeta.added)
            favDeleted.clear(); favDeleted.putAll(mergedFMeta.deleted)
            favClearedAt = mergedFMeta.clearedAt
            for ((sid, v) in mergedFavs) updatePeek(sid, v.first, v.second)
        }

        if (incomingSearch.isNotEmpty() || incomingSearchMeta.clearedAt > 0L || incomingSearchMeta.deleted.isNotEmpty()) {
            val (mergedItems, mergedMeta) = mergeSearchHistoryState(
                localItems = searchHistory.toList(),
                localMeta = searchHistoryMeta(),
                incomingItems = incomingSearch,
                incomingMeta = incomingSearchMeta,
                limit = SEARCH_HISTORY_LIMIT,
            )
            searchHistory.clear()
            searchHistory.addAll(mergedItems)
            searchAdded.clear(); searchAdded.putAll(mergedMeta.added)
            searchDeleted.clear(); searchDeleted.putAll(mergedMeta.deleted)
            searchClearedAt = mergedMeta.clearedAt
            saveSearch()
        }
        flush()
    }

    // ── per-series playback choices ─────────────────────────────────────────────────────────────────────

    /** 线路 chosen by hand for this title (`HGPlayLine.id`). 键统一走 normalizePortableSid：
     *  历史记录里的 sid 是归一化后的（如 hg:/tg: 老格式转 huangguo:/冒号式），从历史重进时
     *  用归一化键才能读到当初按原始 sid 记住的线路。 */
    fun preferredLine(sid: String): String? = lineChoice[normalizePortableSid(sid)]
    fun setPreferredLine(sid: String, lineId: String?) = choose("lineChoice", lineChoice, normalizePortableSid(sid), lineId)
    /** 画质 label chosen by hand for this title. */
    fun preferredQuality(sid: String): String? = qualityChoice[sid]
    fun setPreferredQuality(sid: String, quality: String?) = choose("qualityChoice", qualityChoice, sid, quality)

    private fun choose(key: String, map: LinkedHashMap<String, String>, sid: String, value: String?) {
        map.remove(sid)
        if (!value.isNullOrEmpty()) map[sid] = value
        while (map.size > 300) map.remove(map.keys.first())
        sp.edit().putString(key, JSONObject(map as Map<*, *>).toString()).apply()
    }
    private fun readMap(key: String, into: MutableMap<String, String>) {
        val o = JSONObject(sp.getString(key, "{}") ?: "{}")
        o.keys().forEach { into[it] = o.optString(it) }
    }

    private fun writeSnapshotSync(
        h: List<WatchProgress>,
        fav: Map<String, Triple<String, String, Long>>,
        hMeta: WatchHistoryMeta,
        fMeta: FavoritesMeta,
    ) {
        val a = JSONArray()
        h.forEach { a.put(JSONObject().put("sid", it.seriesId).put("title", it.title).put("cover", it.cover).put("idx", it.episodeIndex)
            .put("ep", it.episodeNumber).put("sec", it.seconds).put("dur", it.duration).put("at", it.updatedAt).put("epTitle", it.episodeTitle).put("epGroup", it.episodeGroup)
            .put("homeGroupId", it.homeGroupId).put("homeGroupAdult", it.homeGroupAdult)) }
        val f = JSONObject()
        fav.forEach { (k, v) -> f.put(k, JSONObject().put("title", v.first).put("cover", v.second).put("at", v.third)) }
        sp.edit()
            .putString("history", a.toString())
            .putString("historyMeta", hMeta.toJSON().toString())
            .putString("fav", f.toString())
            .putString("favMeta", fMeta.toJSON().toString())
            .commit()
    }

    private fun save() {
        val h = history.toList()
        val fav = favorites.toMap()
        val hMeta = watchHistoryMeta()
        val fMeta = favoritesMeta()
        pendingSave?.cancel()
        pendingSave = io.launch {
            delay(120)
            writeSnapshotSync(h, fav, hMeta, fMeta)
        }
    }

    companion object {
        const val SEARCH_HISTORY_LIMIT = 20
        const val SYNTHETIC_CLOUD_TS_MAX = 999L
        private const val MAX_SEARCH_TOMBSTONES = 100
        private const val MAX_HISTORY_TOMBSTONES = 500
        private const val ADULT_HISTORY_PREFIX = "adultHistory."
        private const val ADULT_HISTORY_META_PREFIX = "adultHistoryMeta."
        private const val ADULT_HISTORY_INDEX = "adultHistoryFolders"

        /**
         * Normalizes cloud history/favorite timestamps while preserving cloud newest-first order when
         * the upstream endpoint omits timestamps (`<= 0`), without overriding real local watch timestamps
         * or resurrecting local deletion tombstones.
         */
        fun cloudHistoryTimestampMs(rawUpdatedAt: Long, index: Int, total: Int): Long = when {
            rawUpdatedAt > 1_000_000_000_000L -> rawUpdatedAt
            rawUpdatedAt > 1_000_000_000L -> rawUpdatedAt * 1000L
            rawUpdatedAt > 0L -> rawUpdatedAt
            else -> maxOf(1L, (minOf(maxOf(total, 1), SYNTHETIC_CLOUD_TS_MAX.toInt()) - index).toLong())
        }

        /** Normalizes legacy iOS `hg:` and slash-separated `tg:` SIDs into canonical Android/cross-platform form. */
        fun normalizePortableSid(sid: String): String {
            if (sid.startsWith("hg:")) {
                return "huangguo:" + sid.removePrefix("hg:").replace('/', '~')
            }
            if (sid.startsWith("tg:")) {
                val rest = sid.removePrefix("tg:")
                val parts = rest.split('/')
                if (parts.size == 3 && parts[1].toIntOrNull() != null && parts[2].toIntOrNull() != null) {
                    return "tg:${parts[0]}:${parts[1]}:${parts[2]}"
                }
            }
            return sid
        }

        /** Tombstone-aware LWW merge for watch/playback history. */
        fun mergeWatchHistoryState(
            localItems: List<WatchProgress>,
            localMeta: WatchHistoryMeta,
            incomingItems: List<WatchProgress>,
            incomingMeta: WatchHistoryMeta,
            preferIncomingSyntheticOrder: Boolean = false,
            restoreCleared: Boolean = false,
        ): Pair<List<WatchProgress>, WatchHistoryMeta> {
            val clearedAt = maxOf(localMeta.clearedAt, incomingMeta.clearedAt)
            val deleted = LinkedHashMap<String, Long>()
            val adultDeleted = LinkedHashMap<String, MutableMap<String, Long>>()
            for (meta in listOf(localMeta, incomingMeta)) {
                meta.adultDeleted.forEach { (folderId, records) ->
                    val merged = adultDeleted.getOrPut(folderId) { LinkedHashMap() }
                    records.forEach { (sid, at) -> if (at > (merged[sid] ?: 0L)) merged[sid] = at }
                }
            }
            val adultClearedAt = LinkedHashMap<String, Long>()
            for (meta in listOf(localMeta, incomingMeta)) {
                meta.adultClearedAt.forEach { (folderId, at) -> if (at > (adultClearedAt[folderId] ?: 0L)) adultClearedAt[folderId] = at }
            }
            for ((k, v) in localMeta.deleted) {
                val nk = normalizePortableSid(k)
                if (v > (deleted[nk] ?: 0L)) deleted[nk] = v
            }
            for ((k, v) in incomingMeta.deleted) {
                val nk = normalizePortableSid(k)
                if (v > (deleted[nk] ?: 0L)) deleted[nk] = v
            }

            fun isPlaceholderTitle(title: String, sid: String): Boolean {
                val t = title.trim()
                if (t.isEmpty()) return true
                if (t == sid) return true
                val rawId = app.iduanju.core.plugin.PluginVideo.parseSid(sid)?.second
                return rawId != null && t == rawId
            }

            fun mergeMetadata(winner: WatchProgress, fallback: WatchProgress): WatchProgress {
                val keepTitle = if (isPlaceholderTitle(winner.title, winner.seriesId) && !isPlaceholderTitle(fallback.title, fallback.seriesId)) fallback.title else winner.title
                val keepCover = if (winner.cover.isBlank() && fallback.cover.isNotBlank()) fallback.cover else winner.cover
                return if (keepTitle == winner.title && keepCover == winner.cover) winner else winner.copy(title = keepTitle, cover = keepCover)
            }

            val bySid = LinkedHashMap<String, WatchProgress>()
            val aliveLocalSids = HashSet<String>()
            for (p in localItems) {
                val nk = normalizePortableSid(p.seriesId)
                aliveLocalSids += nk
                val norm = if (nk == p.seriesId) p else p.copy(seriesId = nk)
                val prev = bySid[nk]
                bySid[nk] = when {
                    prev == null -> norm
                    norm.updatedAt > prev.updatedAt -> mergeMetadata(norm, prev)
                    else -> mergeMetadata(prev, norm)
                }
            }

            val suppressedRestores = ArrayList<Pair<Int, WatchProgress>>()
            var restoreFloor = clearedAt
            for ((idx, p) in incomingItems.withIndex()) {
                val nk = normalizePortableSid(p.seriesId)
                val norm = if (nk == p.seriesId) p else p.copy(seriesId = nk)
                val prev = bySid[nk]
                val delTs = maxOf(deleted[nk] ?: 0L, clearedAt)
                if (restoreCleared && prev == null && delTs > 0L && norm.updatedAt <= delTs) {
                    suppressedRestores += idx to norm
                    if (delTs > restoreFloor) restoreFloor = delTs
                    continue
                }
                val incomingWins = when {
                    prev == null -> true
                    preferIncomingSyntheticOrder &&
                        prev.updatedAt in 1L..SYNTHETIC_CLOUD_TS_MAX &&
                        norm.updatedAt in 1L..SYNTHETIC_CLOUD_TS_MAX -> true
                    else -> norm.updatedAt >= prev.updatedAt
                }
                bySid[nk] = when {
                    prev == null -> norm
                    incomingWins -> mergeMetadata(norm, prev)
                    else -> mergeMetadata(prev, norm)
                }
            }

            if (suppressedRestores.isNotEmpty()) {
                val ordered = suppressedRestores.sortedWith(
                    compareByDescending<Pair<Int, WatchProgress>> { it.second.updatedAt }.thenBy { it.first },
                )
                val count = ordered.size.toLong()
                val maxLifted = restoreFloor + count
                for (sid in aliveLocalSids) {
                    val cur = bySid[sid] ?: continue
                    if (cur.updatedAt > clearedAt && cur.updatedAt <= maxLifted) {
                        bySid[sid] = cur.copy(updatedAt = cur.updatedAt + count)
                    }
                }
                ordered.forEachIndexed { orderIdx, (_, item) ->
                    val liftedTs = restoreFloor + (count - orderIdx)
                    val prev = bySid[item.seriesId]
                    val lifted = item.copy(updatedAt = liftedTs)
                    bySid[item.seriesId] = if (prev == null) lifted else mergeMetadata(lifted, prev)
                    deleted.remove(item.seriesId)
                }
            }

            val alive = ArrayList<WatchProgress>()
            for ((sid, item) in bySid) {
                val delTs = maxOf(deleted[sid] ?: 0L, clearedAt)
                if (delTs > 0L) {
                    if (item.updatedAt > delTs) {
                        alive += item
                        if ((deleted[sid] ?: 0L) < item.updatedAt) deleted.remove(sid)
                    }
                } else {
                    alive += item
                }
            }
            val sorted = alive.sortedByDescending { it.updatedAt }.take(200)
            val trimmedDeleted = if (deleted.size > MAX_HISTORY_TOMBSTONES) {
                deleted.entries.sortedByDescending { it.value }.take(MAX_HISTORY_TOMBSTONES).associate { it.key to it.value }
            } else deleted
            return sorted to WatchHistoryMeta(
                deleted = trimmedDeleted,
                clearedAt = clearedAt,
                adultDeleted = adultDeleted.mapValues { (_, records) -> records.toMap() },
                adultClearedAt = adultClearedAt,
            )
        }

        /** Tombstone-aware LWW merge for favorites. */
        fun mergeFavoritesState(
            localItems: Map<String, Triple<String, String, Long>>,
            localMeta: FavoritesMeta,
            incomingItems: Map<String, Triple<String, String, Long>>,
            incomingMeta: FavoritesMeta,
        ): Pair<Map<String, Triple<String, String, Long>>, FavoritesMeta> {
            val clearedAt = maxOf(localMeta.clearedAt, incomingMeta.clearedAt)
            val added = LinkedHashMap<String, Long>()
            for ((k, v) in localMeta.added) {
                val nk = normalizePortableSid(k)
                if (v > (added[nk] ?: 0L)) added[nk] = v
            }
            for ((k, v) in incomingMeta.added) {
                val nk = normalizePortableSid(k)
                if (v > (added[nk] ?: 0L)) added[nk] = v
            }
            val deleted = LinkedHashMap<String, Long>()
            for ((k, v) in localMeta.deleted) {
                val nk = normalizePortableSid(k)
                if (v > (deleted[nk] ?: 0L)) deleted[nk] = v
            }
            for ((k, v) in incomingMeta.deleted) {
                val nk = normalizePortableSid(k)
                if (v > (deleted[nk] ?: 0L)) deleted[nk] = v
            }

            val combined = LinkedHashMap<String, Triple<String, String, Long>>()
            for ((rawK, v) in localItems) {
                val nk = normalizePortableSid(rawK)
                combined[nk] = v
                if (v.third > (added[nk] ?: 0L)) added[nk] = v.third
            }
            for ((rawK, v) in incomingItems) {
                val nk = normalizePortableSid(rawK)
                val prev = combined[nk]
                if (prev == null || v.third >= prev.third) combined[nk] = v
                if (v.third > (added[nk] ?: 0L)) added[nk] = v.third
            }

            val out = LinkedHashMap<String, Triple<String, String, Long>>()
            for ((sid, item) in combined) {
                val addTs = maxOf(added[sid] ?: 0L, item.third)
                val delTs = deleted[sid] ?: 0L
                val isAlive = if (delTs > 0L) addTs > delTs && addTs > clearedAt
                else if (clearedAt > 0L) addTs > clearedAt
                else true
                if (isAlive) {
                    out[sid] = item.copy(third = addTs)
                    if (delTs > 0L && addTs > delTs) deleted.remove(sid)
                }
            }
            val aliveKeys = out.keys
            val trimmedAdded = added.filterKeys { it in aliveKeys }
            val trimmedDeleted = if (deleted.size > MAX_HISTORY_TOMBSTONES) {
                deleted.entries.sortedByDescending { it.value }.take(MAX_HISTORY_TOMBSTONES).associate { it.key to it.value }
            } else deleted
            return out to FavoritesMeta(added = trimmedAdded, deleted = trimmedDeleted, clearedAt = clearedAt)
        }

        /**
         * Tombstone-aware LWW merge for search history:
         * - Deleting or clearing locally suppresses older remote items on WebDAV sync.
         * - Re-searching a term later (higher added timestamp) restores it cleanly.
         * - Restoring a legacy backup (no metadata) into a fresh install works seamlessly.
         */
        fun mergeSearchHistoryState(
            localItems: List<String>,
            localMeta: SearchHistoryMeta,
            incomingItems: List<String>,
            incomingMeta: SearchHistoryMeta,
            limit: Int = SEARCH_HISTORY_LIMIT,
        ): Pair<List<String>, SearchHistoryMeta> {
            val clearedAt = maxOf(localMeta.clearedAt, incomingMeta.clearedAt)
            val deleted = LinkedHashMap<String, Long>()
            for ((k, v) in localMeta.deleted) deleted[k] = v
            for ((k, v) in incomingMeta.deleted) {
                val prev = deleted[k] ?: 0L
                if (v > prev) deleted[k] = v
            }
            val added = LinkedHashMap<String, Long>()
            for ((k, v) in localMeta.added) added[k] = v
            for ((k, v) in incomingMeta.added) {
                val prev = added[k] ?: 0L
                if (v > prev) added[k] = v
            }

            val candidates = LinkedHashSet<String>()
            for (raw in localItems) raw.trim().takeIf { it.isNotEmpty() }?.let { candidates += it }
            for (raw in incomingItems) raw.trim().takeIf { it.isNotEmpty() }?.let { candidates += it }

            val alive = candidates.filter { term ->
                val addedTs = added[term] ?: 0L
                val deletedTs = deleted[term] ?: 0L
                if (deletedTs > 0L) {
                    addedTs > deletedTs && addedTs > clearedAt
                } else if (clearedAt > 0L) {
                    addedTs > clearedAt
                } else {
                    true
                }
            }.sortedByDescending { added[it] ?: 0L }.take(limit)

            val aliveSet = alive.toHashSet()
            val trimmedAdded = added.filterKeys { it in aliveSet }
            val trimmedDeleted = if (deleted.size > MAX_SEARCH_TOMBSTONES) {
                deleted.entries.sortedByDescending { it.value }.take(MAX_SEARCH_TOMBSTONES).associate { it.key to it.value }
            } else deleted

            return alive to SearchHistoryMeta(added = trimmedAdded, deleted = trimmedDeleted, clearedAt = clearedAt)
        }
    }
}
