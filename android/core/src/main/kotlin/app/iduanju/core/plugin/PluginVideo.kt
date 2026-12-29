package app.iduanju.core.plugin

import app.iduanju.core.cms.CMSCategory
import app.iduanju.core.hongguo.*
import app.iduanju.core.util.Base64Codec
import app.iduanju.core.util.ContentFilter
import app.iduanju.core.util.ProviderException
import java.util.concurrent.atomic.AtomicLong
import org.json.JSONArray
import org.json.JSONObject

internal data class DashParseDiagnostic(
    val info: HGDashInfo? = null,
    val stage: String? = null,
    val reason: String? = null,
)

private data class DashTrackParseDiagnostic(
    val track: HGDashTrack? = null,
    val stage: String? = null,
    val reason: String? = null,
)

private data class DashUrlValidation(val accepted: Boolean, val reason: String)

private val dashResolveSequence = AtomicLong()

private fun diagnosticPositiveInt(value: Any?, max: Int = Int.MAX_VALUE): Int? {
    val number = (value as? Number)?.toDouble() ?: return null
    if (!number.isFinite() || number < 1.0 || number > max.toDouble() || number % 1.0 != 0.0) return null
    return number.toInt()
}

private fun diagnosticDimensions(track: JSONObject?): String {
    val width = diagnosticPositiveInt(track?.opt("width"), HGDashLimits.MAX_DIMENSION) ?: return "unknown"
    val height = diagnosticPositiveInt(track?.opt("height"), HGDashLimits.MAX_DIMENSION) ?: return "unknown"
    return "${width}x$height"
}

private fun diagnosticProbeQns(values: JSONArray?): String {
    val qns = values?.let { array -> (0 until minOf(array.length(), 8)).mapNotNull { diagnosticPositiveInt(array.opt(it), 127) } }
        ?.distinct().orEmpty()
    return qns.joinToString(",").ifEmpty { "unknown" }
}

/** iOS PluginOut — sanitising readers for plugin output. */
object PluginOut {
    val allowedHeaders = setOf("referer", "user-agent", "origin", "accept", "accept-language")
    fun s(v: Any?, max: Int = 300): String = when (v) { is String -> v; is Number -> v.toString(); else -> "" }.trim().take(max)
    fun url(v: Any?): String {
        val u = s(v, 2000)
        if (u.startsWith("https://") || u.startsWith("http://")) return u
        // Protocol-relative plugin covers (//pic..../upload_01/...) are absolute once https is supplied;
        // dropping them left otherwise valid posters blank.
        if (u.startsWith("//") && u.length > 2) return "https:$u"
        return ""
    }
    /** Series cover: contract field is "cover"; accept common aliases when a plugin leaves it empty. */
    fun coverUrl(o: JSONObject): String =
        listOf("cover", "coverUrl", "poster", "image", "thumbnail").firstNotNullOfOrNull { url(o.opt(it)).ifEmpty { null } } ?: ""
    fun strings(v: Any?, max: Int = 30): List<String> { val a = v as? JSONArray ?: return emptyList(); return (0 until minOf(a.length(), max)).map { s(a.opt(it), 60) }.filter { it.isNotEmpty() } }
    fun headers(v: Any?): Map<String, String> { val o = v as? JSONObject ?: return emptyMap(); return o.keys().asSequence().filter { it.lowercase() in allowedHeaders }.associateWith { s(o.opt(it), 500) }.filterValues { value -> value.none { it.code<32 || it.code==127 } } }
    fun categories(v: Any?): List<CMSCategory> {
        val a = v as? JSONArray ?: return emptyList()
        return (0 until minOf(a.length(), 60)).mapNotNull { i -> val c = a.optJSONObject(i) ?: return@mapNotNull null
            val id = s(c.opt("id")); val name = s(c.opt("name"), 40)
            val group = s(c.opt("group"), 30).ifEmpty { null }
            if (id.isEmpty() || name.isEmpty() || ContentFilter.isBlocked(listOf(name, id))) null
            else CMSCategory(id, name, isRank = c.optBoolean("isRank", false), group = group, isHome = c.optBoolean("isHome", false)) }
    }
    fun objs(v: Any?, max: Int): List<JSONObject> { val a = v as? JSONArray ?: return emptyList(); return (0 until minOf(a.length(), max)).mapNotNull { a.optJSONObject(it) } }
}

/** iOS JSVideoProvider — maps idj1 video/shortdrama plugin output onto the app's series/episode/stream models. */
class PluginVideo(val inst: PluginInstance, private val extraDomains: List<String> = emptyList()) {
    val m get() = inst.bundle.manifest
    val pid get() = m.id
    private val media get() = DomainPolicy(m.mediaDomains + m.httpDomains + extraDomains + inst.host.currentExtraDomains())
    var categories: List<CMSCategory> = emptyList(); private set
    private val seriesCache = java.util.Collections.synchronizedMap(
        object : LinkedHashMap<String, HGSeries>(128, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, HGSeries>?): Boolean = size > 1000
        }
    )

    private fun transformOf(v: Any?): JSONObject? {
        val o = v as? JSONObject ?: return null
        return if (o.optString("type") in setOf("stripes", "aes", "xor")) o else null
    }

    private fun allowsMediaHost(h: String): Boolean {
        return h.isNotBlank()
    }

    private fun cover(u: String, headers: Map<String, String> = emptyMap(), transform: JSONObject? = null): String {
        val h = runCatching { java.net.URI(u).host }.getOrNull() ?: return ""
        if (!allowsMediaHost(h)) return ""
        // Ciphertext CDNs (黄果 pic.gwvoos.com 等) must go through PluginMedia so the fetcher can decrypt even
        // when an older plugin omits coverTransform; handing the raw URL to Coil renders a broken poster.
        val encrypted = transform != null ||
            app.iduanju.core.huangguo.CoverCrypto.kind(u) != app.iduanju.core.huangguo.CoverCrypto.Kind.plain
        return if (headers.isNotEmpty() || encrypted) PluginMedia.ref(pid, u, headers, transform) else u
    }

    private fun series(o: JSONObject): HGSeries? {
        val id = PluginOut.s(o.opt("id")); val title = PluginOut.s(o.opt("title"), 200)
        if (id.isEmpty() || title.isEmpty()) return null
        val tags = PluginOut.strings(o.opt("tags")) + PluginOut.strings(o.opt("badges"))
        if (ContentFilter.isBlocked(listOf(title) + tags)) return null
        val orient = o.optString("orientation")
        return HGSeries(
            seriesId = sid(pid, id),
            title = title,
            cover = cover(PluginOut.coverUrl(o), PluginOut.headers(o.opt("coverHeaders")), transformOf(o.opt("coverTransform"))),
            subtitle = PluginOut.s(o.opt("remarks"), 40).ifEmpty { null },
            author = PluginOut.strings(o.opt("actors")).joinToString(" ").ifEmpty { PluginOut.s(o.opt("author"), 80).ifEmpty { null } },
            episodeCount = o.optInt("episodeCount", 0),
            playCount = o.optLong("playCount", 0L),
            followCount = o.optLong("followCount", 0L),
            orientation = if (orient == "portrait" || orient == "landscape") orient else null,
            isNew = o.optBoolean("isNew", false),
            tags = tags,
            rank = o.optInt("rank", 0),
            isLive = m.type == PluginType.live || o.optBoolean("isLive", false),
        ).also { seriesCache[it.seriesId] = it }
    }

    private fun page(v: Any?, p: Int): HGPage {
        val o = v as? JSONObject ?: JSONObject()
        val items = PluginOut.objs(o.opt("items"), 500).mapNotNull(::series)
        val nextOff = if (o.has("nextOffset") && !o.isNull("nextOffset")) o.optInt("nextOffset", p + 1) else p + 1
        val nextCur = PluginOut.s(o.opt("nextCursor"), 500).ifEmpty { null }
        val sess = PluginOut.s(o.opt("sessionId"), 500).ifEmpty { null }
        return HGPage(items, o.optBoolean("hasMore") && items.isNotEmpty(), nextOff, nextCur, sess)
    }

    /** categoryId "" = 推荐 (home). */
    fun list(categoryId: String, p: Int): HGPage {
        if (categoryId.isEmpty()) {
            if (p > 1) return HGPage(emptyList(), false)
            val r = inst.call("home", JSONObject()) as? JSONObject ?: JSONObject()
            categories = PluginOut.categories(r.opt("categories"))
            if ((r.optJSONArray("items")?.length() ?: 0) > 0) return page(r, 1)
            val first = categories.firstOrNull() ?: return HGPage(emptyList(), false)
            return page(inst.call("category", JSONObject().put("id", first.id).put("page", 1).put("filters", JSONObject())), 1)
        }
        return page(inst.call("category", JSONObject().put("id", categoryId).put("page", p).put("filters", JSONObject())), p)
    }

    /** Board paging supporting both page-number plugins and offset/sessionId rank plugins. */
    fun listBoard(categoryId: String, page: Int = 1, offset: Int? = null, sessionId: String? = null, seenIds: List<String> = emptyList()): HGPage {
        if (categoryId.isEmpty()) return list("", page)
        val arg = JSONObject().put("id", categoryId).put("page", page).put("filters", JSONObject())
        if (offset != null && seenIds.isNotEmpty()) arg.put("offset", offset)
        if (!sessionId.isNullOrEmpty()) arg.put("sessionId", sessionId)
        if (seenIds.isNotEmpty()) arg.put("seenIds", JSONArray(seenIds.take(200)))
        return page(inst.call("category", arg), page)
    }

    /** Optional multi-dimensional filter panel (`filterPanel({ genre })`). */
    fun filterPanel(genre: String = ""): HGPanel {
        val o = inst.call("filterPanel", JSONObject().put("genre", genre)) as? JSONObject ?: JSONObject()
        val rows = PluginOut.objs(o.opt("rows"), 20).mapNotNull { r ->
            val type = PluginOut.s(r.opt("type"), 60)
            val name = PluginOut.s(r.opt("name"), 40).ifEmpty { type }
            val items = PluginOut.objs(r.opt("items"), 100).mapNotNull { it ->
                val id = PluginOut.s(it.opt("id"), 80)
                val label = PluginOut.s(it.opt("name"), 40)
                if (id.isEmpty() || label.isEmpty() || ContentFilter.isBlocked(listOf(label))) null else HGFilterOption(id, label)
            }
            if (type.isEmpty() || items.isEmpty()) return@mapNotNull null
            val st = when (val raw = r.opt("selectType")) {
                is Number -> raw.toInt()
                is String -> if (raw == "single") 2 else 1
                else -> 2
            }
            HGFilterRow(type, name, st, items)
        }
        return HGPanel(rows)
    }

    /** Optional multi-dimensional filtered query (`category({ id: "__filter", filters, offset, sessionId, seenIds })`). */
    fun filteredList(filterIds: List<String>, offset: Int = 0, sessionId: String? = null, seenIds: List<String> = emptyList()): HGPage {
        val p = maxOf(1, offset / 12 + 1)
        val arg = JSONObject()
            .put("id", "__filter")
            .put("page", p)
            .put("filters", JSONArray(filterIds))
            .put("offset", offset)
            .put("seenIds", JSONArray(seenIds.take(200)))
        if (!sessionId.isNullOrEmpty()) arg.put("sessionId", sessionId)
        return page(inst.call("category", arg), p)
    }

    /** Optional search suggestions (`suggestions({ keyword, limit })`). */
    fun suggestions(keyword: String, limit: Int = 10): List<HGSeries> {
        val raw = inst.call("suggestions", JSONObject().put("keyword", keyword).put("limit", limit), 10.0)
        val arr = when (raw) {
            is JSONObject -> raw.optJSONArray("items")
            is JSONArray -> raw
            else -> null
        } ?: return emptyList()
        return PluginOut.objs(arr, limit).mapNotNull(::series).distinctBy { it.seriesId }
    }

    /** Optional people / actor ranking (`peopleRank({ offset, sessionId, limit, startRank })`). */
    fun peopleRank(offset: Int = 0, sessionId: String = "", limit: Int = 20, startRank: Int = 0): HGActorRankPage {
        val o = inst.call(
            "peopleRank",
            JSONObject().put("offset", offset).put("sessionId", sessionId).put("limit", limit).put("startRank", startRank),
            20.0
        ) as? JSONObject ?: JSONObject()
        val actors = PluginOut.objs(o.opt("items"), 100).mapIndexedNotNull { idx, raw ->
            val id = PluginOut.s(raw.opt("id"), 80)
            val name = PluginOut.s(raw.opt("name"), 80)
            if (id.isEmpty() || name.isEmpty() || ContentFilter.isBlocked(listOf(name))) return@mapIndexedNotNull null
            val avatar = cover(PluginOut.url(raw.opt("avatar")), PluginOut.headers(raw.opt("avatarHeaders")))
            val rank = raw.optInt("rank", startRank + idx + 1)
            val score = PluginOut.s(raw.opt("score") ?: raw.opt("heat"), 80)
            val intro = PluginOut.s(raw.opt("intro"), 500)
            val subTitles = PluginOut.strings(raw.opt("subTitles"), 10)
            HGRankedActor(
                id = id, name = name, avatar = avatar, rank = rank, score = score, intro = intro,
                works = subTitles, change = raw.optInt("change", 3), changeNum = raw.optInt("changeNum", 0),
            )
        }
        val nextOff = o.optInt("nextOffset", offset + actors.size)
        val sess = PluginOut.s(o.opt("sessionId"), 500).ifEmpty { sessionId }
        return HGActorRankPage(
            actors = actors,
            date = PluginOut.s(o.opt("rankDate"), 40),
            hasMore = o.optBoolean("hasMore") && actors.isNotEmpty(),
            nextOffset = nextOff,
            sessionId = sess,
        )
    }

    /** Optional person / actor detail + filmography (`person({ id })`). */
    fun person(id: String): Pair<HGActorProfile, HGActorWorks> {
        val o = inst.call("person", JSONObject().put("id", id), 20.0) as? JSONObject ?: JSONObject()
        val p = o.optJSONObject("person") ?: o
        val actor = HGCelebrity(
            id = PluginOut.s(p.opt("id"), 80).ifEmpty { id },
            name = PluginOut.s(p.opt("name"), 80),
            avatar = cover(PluginOut.url(p.opt("avatar")), PluginOut.headers(p.opt("avatarHeaders"))),
            role = PluginOut.s(p.opt("role"), 80),
            intro = PluginOut.s(p.opt("intro"), 2000),
            pluginId = pid,
        )
        val related = PluginOut.objs(o.opt("related"), 40).mapNotNull { r ->
            val rid = PluginOut.s(r.opt("id"), 80); val rname = PluginOut.s(r.opt("name"), 80)
            if (rid.isEmpty() || rname.isEmpty()) null else HGCelebrity(
                id = rid, name = rname, avatar = cover(PluginOut.url(r.opt("avatar"))),
                role = PluginOut.s(r.opt("role"), 80), intro = PluginOut.s(r.opt("intro"), 500), pluginId = pid,
            )
        }
        val works = PluginOut.objs(o.opt("works"), 300).mapNotNull(::series).distinctBy { it.seriesId }
        val total = maxOf(o.optInt("total", 0), works.size)
        return HGActorProfile(actor, related) to HGActorWorks(works, total)
    }

    fun hasExport(name: String): Boolean = inst.has(name)

    /** Generic auth/account raw calls (idj1 optional exports). */
    fun callRaw(fn: String, arg: JSONObject = JSONObject(), timeout: Double = 20.0): JSONObject =
        (inst.call(fn, arg, timeout) as? JSONObject) ?: JSONObject()

    fun search(q: String, p: Int, cursor: String? = null): HGPage {
        val arg = JSONObject().put("keyword", q).put("page", p)
        if (!cursor.isNullOrEmpty()) arg.put("cursor", cursor)
        return page(inst.call("search", arg), p)
    }

    fun detail(series: HGSeries): HGSeriesDetail {
        seriesCache[series.seriesId] = series
        return detail(series.seriesId)
    }

    fun detail(seriesSid: String, page: Int = 1, cursor: String? = null): HGSeriesDetail {
        val id = parseSid(seriesSid)?.second ?: throw ProviderException.invalid("插件条目 id 无效")
        val cached = seriesCache[seriesSid]
        val hintTitle = cached?.title.orEmpty()
        val hintCover = cached?.cover.orEmpty()
        val hintDesc = cached?.subtitle.orEmpty()
        val hintTags = cached?.tags.orEmpty()
        val isLivePlugin = m.type == PluginType.live

        fun synthesizedLiveDetail(title: String = hintTitle, cover: String = hintCover, desc: String = hintDesc, tags: List<String> = hintTags): HGSeriesDetail {
            val resolvedTitle = title.ifBlank { id }
            if (ContentFilter.isBlocked(listOf(resolvedTitle) + tags)) throw ProviderException.unsupported("该内容已被过滤")
            return HGSeriesDetail(
                seriesId = seriesSid,
                title = resolvedTitle,
                cover = cover,
                desc = desc,
                totalEps = 1,
                episodes = listOf(HGEpisode(1, epVid(pid, id, id), title = resolvedTitle)),
                tags = tags,
                episodeLabel = "直播",
                source = m.name,
                isLive = true,
            )
        }

        if (isLivePlugin && ("detail" !in m.capabilities || !inst.has("detail"))) {
            return synthesizedLiveDetail()
        }
        val safePage = page.coerceAtLeast(1)
        val arg = JSONObject().put("id", id).put("page", safePage)
        if (!cursor.isNullOrEmpty()) arg.put("cursor", cursor)
        val o = try {
            inst.call("detail", arg) as? JSONObject ?: JSONObject()
        } catch (e: PluginException) {
            if (isLivePlugin && e.code == "E_UNSUPPORTED") return synthesizedLiveDetail()
            throw e
        }
        val title = PluginOut.s(o.opt("title"), 200).ifEmpty { if (isLivePlugin) hintTitle.ifBlank { id } else "" }
        val tags = PluginOut.strings(o.opt("tags")).ifEmpty { if (isLivePlugin) hintTags else emptyList() }
        if (ContentFilter.isBlocked(listOf(title) + tags)) throw ProviderException.unsupported("该内容已被过滤")
        val rawLines = PluginOut.objs(o.opt("lines"), 20)
        val playLines = rawLines.mapIndexedNotNull { li, line ->
            val lineName = PluginOut.s(line.opt("name"), 40).ifEmpty { "线路 ${li + 1}" }
            val lineEps = PluginOut.objs(line.opt("episodes"), 3000).mapIndexedNotNull { i, e ->
                val eid = PluginOut.s(e.opt("id"), 2000); if (eid.isEmpty()) null
                else HGEpisode(i + 1, epVid(pid, id, eid), e.optInt("duration"), PluginOut.s(e.opt("name"), 80).ifEmpty { "第${i + 1}集" }, page = lineName)
            }.mapIndexed { i, e -> e.copy(ep = i + 1) }
            if (lineEps.isEmpty()) null else HGPlayLine(id = "l$li", name = lineName, episodes = lineEps)
        }
        val eps = playLines.firstOrNull()?.episodes ?: PluginOut.objs(o.opt("episodes"), 3000).mapIndexedNotNull { i, e ->
            val eid = PluginOut.s(e.opt("id"), 2000)
            if (eid.isEmpty()) null else HGEpisode(i + 1, epVid(pid, id, eid), e.optInt("duration"), PluginOut.s(e.opt("name"), 80).ifEmpty { "第${i + 1}集" })
        }
        val cast = PluginOut.objs(o.opt("cast"), 40).mapNotNull { c ->
            val cname = PluginOut.s(c.opt("name"), 80)
            if (cname.isEmpty()) null else HGCelebrity(
                id = PluginOut.s(c.opt("id"), 80), name = cname,
                avatar = cover(PluginOut.url(c.opt("avatar"))),
                role = PluginOut.s(c.opt("role"), 80), intro = PluginOut.s(c.opt("intro"), 500),
                pluginId = pid,
            )
        }
        val rawSeasons = PluginOut.objs(o.opt("seasons"), 30).mapNotNull(::series).distinctBy { it.seriesId }
        val seasons = if (rawSeasons.any { app.iduanju.core.hongguo.SeasonParser.parse(it.title).explicit }) {
            app.iduanju.core.hongguo.SeasonParser.sorted(rawSeasons)
        } else {
            rawSeasons
        }
        val actorNames = if (cast.isNotEmpty()) cast.map { it.name } else PluginOut.strings(o.opt("actors"))
        val epLabel = PluginOut.s(o.opt("episodeLabel"), 40)
        val isListMode = PluginOut.s(o.opt("mode"), 20).equals("list", ignoreCase = true)
        val nestedItems = if (isListMode) PluginOut.objs(o.opt("items"), 2000).mapNotNull(::series).distinctBy { it.seriesId } else emptyList()
        val nestedTotal = if (isListMode) maxOf(o.optInt("total", 0), o.optInt("totalCount", 0), nestedItems.size) else 0
        val nestedHasMore = isListMode && o.optBoolean("hasMore", false)
        val nestedNextPage = if (isListMode) maxOf(safePage + 1, o.optInt("nextPage", safePage + 1)) else safePage + 1
        val nestedNextCursor = if (isListMode) PluginOut.s(o.opt("nextCursor") ?: o.opt("cursor"), 500).ifEmpty { null } else null
        val blocks = parseBlocks(
            raw = o.opt("blocks"), media = media, pid = pid, learnedUA = inst.host.learnedUA,
            skipDns = inst.host.fixture != null, log = { inst.host.log(it) },
            onCheckHost = { h -> allowsMediaHost(h) },
        )
        val isLiveDetail = isLivePlugin || o.optBoolean("isLive", false)
        val parsedEps = if (playLines.isNotEmpty()) playLines.first().episodes else eps
        val resolvedEps = if (isLiveDetail && parsedEps.isEmpty() && nestedItems.isEmpty() && blocks.isEmpty()) {
            listOf(HGEpisode(1, epVid(pid, id, id), title = title.ifBlank { id }))
        } else parsedEps
        return HGSeriesDetail(
            seriesId = seriesSid,
            title = title,
            cover = cover(PluginOut.coverUrl(o), PluginOut.headers(o.opt("coverHeaders")), transformOf(o.opt("coverTransform"))).ifEmpty { hintCover },
            desc = org.jsoup.parser.Parser.unescapeEntities(PluginOut.s(o.opt("desc"), 4000), false).replace(Regex("[\\s\\u00a0]+"), " ").trim().ifEmpty { if (isLiveDetail) hintDesc else "" },
            author = PluginOut.s(o.opt("director") ?: o.opt("author"), 80),
            actors = actorNames,
            onlineTime = o.optLong("onlineTime", 0L),
            totalEps = maxOf(o.optInt("totalEps", 0), resolvedEps.size),
            episodes = resolvedEps,
            relatedSeries = seasons,
            cast = cast,
            tags = tags,
            favoriteCount = o.optLong("favoriteCount", 0L),
            episodeLabel = epLabel.ifEmpty {
                when {
                    nestedItems.isNotEmpty() -> "共 $nestedTotal 部作品"
                    isLiveDetail -> if (resolvedEps.size > 1) "共${resolvedEps.size}个频道" else "直播"
                    resolvedEps.size > 1 -> "共${resolvedEps.size}集"
                    m.type == PluginType.shortdrama -> if (resolvedEps.isNotEmpty()) "共${resolvedEps.size}集" else "短剧"
                    else -> "长视频"
                }
            },
            rating = o.optDouble("rating", 0.0).let { if (it.isNaN()) 0.0 else it },
            ratingCount = PluginOut.s(o.opt("ratingCount"), 40),
            hotText = PluginOut.s(o.opt("hotText"), 40),
            source = m.name,
            lines = playLines,
            isLive = isLiveDetail,
            blocks = blocks,
            nestedItems = nestedItems,
            nestedHasMore = nestedHasMore,
            nestedTotal = nestedTotal,
            nestedNextPage = nestedNextPage,
            nestedNextCursor = nestedNextCursor,
            recommendations = PluginOut.objs(o.opt("recommendations"), 40)
                .mapNotNull(::series)
                .filterNot { it.seriesId == seriesSid }
                .distinctBy { it.seriesId },
        )
    }

    internal fun parseBlocks(
        raw: Any?,
        media: DomainPolicy,
        pid: String,
        learnedUA: String? = null,
        skipDns: Boolean = false,
        log: (String) -> Unit = {},
        onCheckHost: ((String) -> Boolean)? = null,
    ): List<HGDetailBlock> = Companion.parseBlocks(raw, media, pid, learnedUA, skipDns, log, onCheckHost)

    fun resolve(ep: HGEpisode): HGResolvedVideo {
        val resolveAttempt = dashResolveSequence.incrementAndGet()
        val (_, sidRaw, eid) = parseEp(ep.vid)
            ?: parseSid(ep.vid)?.let { (pluginId, rawSid) -> Triple(pluginId, rawSid, rawSid) }
            ?: throw ProviderException.invalid("插件剧集 id 无效")
        val o = inst.call("play", JSONObject().put("line", ep.page ?: "").put("episodeId", eid).put("id", sidRaw)) as? JSONObject ?: JSONObject()
        val rawStreams = PluginOut.objs(o.opt("streams"), 12)
        val pluginStreamCandidates = rawStreams.count { st ->
            PluginOut.s(st.opt("url"), 2000).isNotEmpty() ||
                (PluginOut.s(st.opt("format"), 20).equals("dash", ignoreCase = true) && st.optJSONObject("dash") != null)
        }
        val topSubtitles = parseSubtitles(o.opt("subtitles"))
        val streams = rawStreams.mapIndexedNotNull { i, st ->
            val rawUrl = PluginOut.url(st.opt("url"))
            val rawFormat = PluginOut.s(st.opt("format"), 20).lowercase()
            val fmt = rawFormat.ifEmpty { if (isM3u8Url(rawUrl)) "hls" else "mp4" }
            val rawDash = st.optJSONObject("dash")
            if (fmt == "dash") {
                val rawVideo = rawDash?.optJSONObject("video")
                val rawAudio = rawDash?.optJSONObject("audio")
                val candidateQualityId = diagnosticPositiveInt(st.opt("qualityId")) ?: diagnosticPositiveInt(rawVideo?.opt("id"))
                val sourceQn = diagnosticPositiveInt(st.opt("dashSourceQn"))?.toString() ?: "unknown"
                val probeQns = diagnosticProbeQns(st.optJSONArray("dashProbeQns"))
                val bilibiliDash = pid == "com.cue.bilibili"
                val parsed = parseDashInfoDiagnostic(
                    rawDash,
                    skipDns = inst.host.fixture != null,
                )
                val videoRepId = diagnosticPositiveInt(rawVideo?.opt("id"))?.toString() ?: "invalid"
                val audioRepId = diagnosticPositiveInt(rawAudio?.opt("id"))?.toString() ?: "invalid"
                val videoRep = diagnosticDimensions(rawVideo)
                if (parsed.info == null) {
                    val diagnostic = if (bilibiliDash) {
                        "[DASH] host_candidate rejected resolve_id=$resolveAttempt index=$i candidate_quality_id=${candidateQualityId ?: "unknown"}" +
                            " source_qn=$sourceQn probe_qns=$probeQns video_rep_id=$videoRepId video_rep=$videoRep" +
                            " audio_rep_id=$audioRepId stage=${parsed.stage ?: "unknown"} reason=${parsed.reason ?: "unknown"}" +
                            " destination_policy=unrestricted"
                    } else {
                        "[DASH] plugin_candidate rejected resolve_id=$resolveAttempt index=$i video_rep_id=$videoRepId" +
                            " audio_rep_id=$audioRepId stage=${parsed.stage ?: "unknown"} reason=${parsed.reason ?: "unknown"}" +
                            " destination_policy=unrestricted"
                    }
                    inst.host.log(diagnostic)
                    return@mapIndexedNotNull null
                }
                val dash = parsed.info
                val diagnostic = if (bilibiliDash) {
                    "[DASH] host_candidate accepted resolve_id=$resolveAttempt index=$i candidate_quality_id=${candidateQualityId ?: "unknown"}" +
                        " source_qn=$sourceQn probe_qns=$probeQns video_rep_id=${dash.video.id}" +
                        " video_rep=${dash.video.width}x${dash.video.height} audio_rep_id=${dash.audio.id}" +
                        " destination_policy=unrestricted"
                } else {
                    "[DASH] plugin_candidate accepted resolve_id=$resolveAttempt index=$i video_rep_id=${dash.video.id}" +
                        " video_rep=${dash.video.width}x${dash.video.height} audio_rep_id=${dash.audio.id}" +
                        " destination_policy=unrestricted"
                }
                inst.host.log(diagnostic)
                val video = dash.video
                val h = PluginOut.headers(st.opt("headers")).toMutableMap()
                if (h.keys.none { it.equals("user-agent", true) }) h["User-Agent"] = inst.host.learnedUA ?: PluginHost.DEFAULT_UA
                val name = PluginOut.s(st.opt("name"), 40).ifEmpty { "${video.height}P DASH" }
                return@mapIndexedNotNull HGStream(
                    streamId = "p$i", quality = name, url = video.url,
                    width = video.width ?: 0, height = video.height ?: 0, codec = video.codecs,
                    bitrate = video.bandwidth.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                    kind = HGStreamKind.dash, headers = h, format = "dash", dash = dash,
                    dashResolveId = resolveAttempt, dashCandidateIndex = i, subtitles = parseSubtitles(st.opt("subtitles")),
                )
            }
            val u = PluginOut.url(st.opt("url"))
            val url = runCatching { java.net.URI(u) }.getOrNull(); val host = url?.host
            // Destination host/IP is unrestricted; retain the HTTPS, no-userinfo and default-port contract.
            if (url == null || host == null || url.scheme != "https" || url.rawUserInfo != null || (url.port!=-1 && url.port!=443)) {
                inst.host.log("✕ 丢弃不符合 HTTPS/凭据/端口约束的流地址"); return@mapIndexedNotNull null
            }
            var key = PluginOut.s(st.opt("key"), 64)
            var inlineManifest: String? = null
            val rawM = st.optString("hlsManifest")
            if (rawM.contains("#EXTM3U") && rawM.length <= (2 shl 20)) {
                inlineManifest = rawM
            } else {
                st.optJSONObject("hls")?.let { hlsObj ->
                    val m = hlsObj.optString("manifest")
                    if (m.contains("#EXTM3U") && m.length <= (2 shl 20)) inlineManifest = m
                    if (key.isEmpty()) {
                        hlsObj.optJSONObject("keys")?.let { km ->
                            val firstKey = km.keys().asSequence().mapNotNull { km.optString(it).takeIf(String::isNotBlank) }.firstOrNull()
                            if (firstKey != null) {
                                val kd = runCatching { Base64Codec.decode(firstKey) }.getOrNull()
                                if (kd != null && kd.size == 16) key = kd.joinToString("") { "%02x".format(it) }
                            }
                        }
                    }
                }
            }
            val kind = when {
                fmt == "cenc" -> HGStreamKind.mp4Cenc
                fmt == "hls" || inlineManifest != null -> HGStreamKind.hls
                key.isNotEmpty() -> HGStreamKind.mp4Cenc
                else -> HGStreamKind.mp4Clear
            }
            val h = PluginOut.headers(st.opt("headers")).toMutableMap()
            if (h.keys.none { it.equals("user-agent", true) }) h["User-Agent"] = inst.host.learnedUA ?: PluginHost.DEFAULT_UA
            HGStream(
                streamId = "p$i",
                quality = PluginOut.s(st.opt("name"), 40).ifEmpty { host },
                url = u,
                width = diagnosticPositiveInt(st.opt("width"), HGDashLimits.MAX_DIMENSION) ?: 0,
                height = diagnosticPositiveInt(st.opt("height"), HGDashLimits.MAX_DIMENSION) ?: 0,
                codec = PluginOut.s(st.opt("codec") ?: st.opt("codecs"), 100),
                bitrate = diagnosticPositiveInt(st.opt("bitrate")) ?: diagnosticPositiveInt(st.opt("bandwidth")) ?: 0,
                key = key, kind = kind, headers = h, hlsManifest = inlineManifest, subtitles = parseSubtitles(st.opt("subtitles")),
            )
        }
        val first = streams.firstOrNull() ?: throw ProviderException.upstream(
            if (pluginStreamCandidates == 0) "插件 play() 未返回流地址"
            else "插件返回的流地址被宿主校验拒绝",
        )
        val attachedStreams = streams.map { stream -> stream.copy(subtitles = (stream.subtitles + topSubtitles).distinctBy { it.url }.take(20)) }
        val dm = parsePlayDanmaku(o.opt("danmaku"))
        return HGResolvedVideo(ep.vid, first.url, streams = attachedStreams, expiresAt = normalizeExpiresAt(o.optLong("expiresAt")),
            danmaku = dm.url, danmakuItems = dm.items, danmakuHeaders = dm.headers)
    }

    /** Plugin media URLs use the same scheme/credential/port contract as play().streams;
     * intentionally do not add an upstream-only DNS or public-IP filter here. */
    private fun validPluginMediaUrl(raw: Any?): String? {
        val url = PluginOut.url(raw)
        if (url.isEmpty()) return null
        val parsed = runCatching { java.net.URI(url) }.getOrNull() ?: return null
        if (parsed.scheme != "https" || parsed.host.isNullOrBlank() || parsed.rawUserInfo != null || (parsed.port != -1 && parsed.port != 443)) return null
        return url
    }

    private fun parseSubtitles(raw: Any?): List<HGSubtitle> {
        val array = raw as? JSONArray ?: return emptyList()
        val out = ArrayList<HGSubtitle>()
        val seen = HashSet<String>()
        for (i in 0 until minOf(array.length(), 40)) {
            val row = array.optJSONObject(i) ?: continue
            val url = validPluginMediaUrl(row.opt("url"))
            if (url == null) {
                inst.host.log("✕ 丢弃不符合插件播放地址规则的字幕项 #${i + 1}")
                continue
            }
            if (!seen.add(url)) continue
            val language = PluginOut.s(row.opt("lang"), 32).ifBlank { PluginOut.s(row.opt("language"), 32) }.ifBlank { null }
            val pathExt = runCatching { java.net.URI(url).path.substringAfterLast('.', "").lowercase() }.getOrNull().orEmpty()
            val format = PluginOut.s(row.opt("format"), 20).lowercase().ifBlank {
                pathExt.takeIf { it in setOf("vtt", "srt", "ass", "ssa", "ttml", "dfxp") }.orEmpty()
            }.ifBlank { null }
            val explicitName = PluginOut.s(row.opt("name"), 80).ifBlank { PluginOut.s(row.opt("label"), 80) }.ifBlank { PluginOut.s(row.opt("title"), 80) }
            val name = explicitName.ifBlank {
                language?.let { tag ->
                    when (tag.lowercase()) {
                        "zh", "zh-cn", "zh-hans", "chi", "zho" -> "简体中文"
                        "zh-tw", "zh-hant", "zh-hk" -> "繁体中文"
                        "en", "en-us", "eng" -> "English"
                        "ja", "jpn" -> "日本語"
                        "ko", "kor" -> "한국어"
                        else -> tag
                    }
                } ?: "外挂字幕"
            }.let { base -> if (explicitName.isBlank() && format != null) "$base (${format.uppercase()})" else base }
            out += HGSubtitle(name, url, language, format)
            if (out.size >= 20) break
        }
        return out
    }

    private data class PlayDanmaku(val url: String? = null, val headers: Map<String, String> = emptyMap(), val items: List<HGDanmaku>? = null)

    private fun parsePlayDanmaku(raw: Any?): PlayDanmaku {
        if (raw is String) {
            val url = PluginOut.url(raw)
            if (url.isNotEmpty()) return validPluginMediaUrl(url)?.let { PlayDanmaku(url = it) } ?: PlayDanmaku()
            if (raw.trimStart().startsWith("<")) return PlayDanmaku(items = parseDanmakuPayload(raw).items.takeIf { it.isNotEmpty() })
            return PlayDanmaku()
        }
        val row = raw as? JSONObject ?: return PlayDanmaku()
        val url = PluginOut.url(row.opt("url"))
        val headers = PluginOut.headers(row.opt("headers"))
        if (url.isNotEmpty()) return validPluginMediaUrl(url)?.let { PlayDanmaku(url = it, headers = headers) } ?: PlayDanmaku()
        if (row.has("items")) return PlayDanmaku(items = parseDanmakuPayload(row).items.takeIf { it.isNotEmpty() })
        if (row.has("xml")) return PlayDanmaku(items = parseDanmakuPayload(row).items.takeIf { it.isNotEmpty() })
        return PlayDanmaku()
    }

    fun hasDanmaku(): Boolean = "danmaku" in m.capabilities || DANMAKU_EXPORT_RE.containsMatchIn(inst.bundle.source)

    /** Official or third-party comments through the plugin's `danmaku` export (docs/plugins/SPEC_ZH.md). Blocking. */
    fun danmaku(episodeVid: String): HGDanmakuResult {
        if (!hasDanmaku()) return HGDanmakuResult(emptyList(), error = "当前片源不支持弹幕")
        val (_, sidRaw, eid) = parseEp(episodeVid) ?: return HGDanmakuResult(emptyList(), error = "插件剧集 id 无效")
        val raw = try {
            val arg = JSONObject()
                .put("episodeKey", eid)
                .put("episodeId", eid)
                .put("seriesId", sidRaw)
                .put("id", sidRaw)
                .put("from", 0)
                .put("to", 0)
            inst.call("danmaku", arg, 27.0)
        } catch (e: PluginException) {
            return HGDanmakuResult(emptyList(), error = e.friendly)
        }
        return parseDanmakuPayload(raw)
    }

    private fun parseDanmakuPayload(raw: Any?): HGDanmakuResult {
        val maxItems = 12_000
        if (raw is String) {
            val items = parseXmlDanmaku(raw, maxItems)
            return HGDanmakuResult(items, truncated = items.size >= maxItems)
        }
        val obj = raw as? JSONObject
        val xml = obj?.optString("xml", "")?.ifEmpty { obj.optString("raw", "") }.orEmpty()
        if (xml.isNotEmpty()) {
            val items = parseXmlDanmaku(xml, maxItems)
            return HGDanmakuResult(items, truncated = items.size >= maxItems)
        }
        val arr: JSONArray = when {
            raw is JSONArray -> raw
            obj != null -> listOf("items", "danmaku", "danmuku", "data", "comments")
                .firstNotNullOfOrNull { obj.optJSONArray(it) } ?: JSONArray()
            else -> JSONArray()
        }
        val items = ArrayList<HGDanmaku>()
        val seen = HashSet<String>()
        for (i in 0 until minOf(arr.length(), maxItems * 2)) {
            val parsed = parseSingleDanmaku(arr.opt(i)) ?: continue
            if (!seen.add(String.format("%.3f|", parsed.time) + parsed.text)) continue
            items.add(parsed)
            if (items.size >= maxItems) break
        }
        items.sortBy { it.time }
        return HGDanmakuResult(items, truncated = (obj?.optBoolean("truncated") == true) || arr.length() > maxItems)
    }

    private fun parseSingleDanmaku(entry: Any?): HGDanmaku? {
        if (entry is JSONArray && entry.length() >= 5) {
            val t = numVal(entry.opt(0)) ?: return null
            if (!t.isFinite() || t < 0 || t > 604_800) return null
            val txt = PluginOut.s(entry.opt(4), 200)
            if (txt.isEmpty()) return null
            return HGDanmaku(t, txt, 0, normColor(entry.opt(2)), normMode(entry.opt(1)))
        }
        val row = entry as? JSONObject ?: return null
        val p = row.optString("p", "")
        if (p.isNotEmpty()) {
            val txt = PluginOut.s(row.opt("m") ?: row.opt("text") ?: row.opt("c"), 200)
            if (txt.isEmpty()) return null
            val fields = p.split(",")
            val t = fields.firstOrNull()?.toDoubleOrNull() ?: return null
            if (!t.isFinite() || t < 0 || t > 604_800) return null
            val colorInt = (if (fields.size >= 5) fields[3] else fields.getOrNull(2))?.toIntOrNull()
            val color = colorInt?.let { String.format("#%06X", it.coerceIn(0, 0xFFFFFF)) } ?: normColor(row.opt("color"))
            val mode = normMode(fields.getOrNull(1) ?: row.opt("mode"))
            return HGDanmaku(t, txt, row.optInt("likes", 0).coerceAtLeast(0), color, mode)
        }
        val text = PluginOut.s(row.opt("text") ?: row.opt("content") ?: row.opt("m"), 200)
        if (text.isEmpty() || text.length > 200) return null
        val time = numVal(row.opt("time")) ?: numVal(row.opt("progress"))?.let { it / 1000.0 } ?: return null
        if (!time.isFinite() || time < 0 || time > 604_800) return null
        return HGDanmaku(time, text, row.optInt("likes", 0).coerceAtLeast(0), normColor(row.opt("color")), normMode(row.opt("mode")))
    }

    private fun parseXmlDanmaku(xml: String, limit: Int): List<HGDanmaku> {
        val out = ArrayList<HGDanmaku>()
        val re = Regex("""<d\b[^>]*\bp\s*=\s*"([^"]+)"[^>]*>([\s\S]*?)</d>""", RegexOption.IGNORE_CASE)
        for (m in re.findAll(xml)) {
            val p = m.groupValues[1]
            val body = m.groupValues[2]
                .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replace("&apos;", "'").trim()
            val item = parseSingleDanmaku(JSONObject().put("p", p).put("m", body)) ?: continue
            out.add(item)
            if (out.size >= limit) break
        }
        out.sortBy { it.time }
        return out
    }

    private fun numVal(v: Any?): Double? = when (v) {
        is Number -> v.toDouble()
        is String -> v.trim().toDoubleOrNull()
        else -> null
    }

    private fun normColor(raw: Any?): String {
        if (raw is Number) return String.format("#%06X", raw.toInt().coerceIn(0, 0xFFFFFF))
        val s = PluginOut.s(raw, 16).trim()
        if (Regex("^#[0-9A-Fa-f]{6}$").matches(s)) return s.uppercase()
        if (Regex("^[0-9A-Fa-f]{6}$").matches(s)) return "#" + s.uppercase()
        s.toIntOrNull()?.let { return String.format("#%06X", it.coerceIn(0, 0xFFFFFF)) }
        return "#FFFFFF"
    }

    private fun normMode(raw: Any?): HGDanmaku.Mode = when (PluginOut.s(raw, 12).lowercase()) {
        "top", "5" -> HGDanmaku.Mode.top
        "bottom", "4" -> HGDanmaku.Mode.bottom
        else -> HGDanmaku.Mode.scroll
    }

    companion object {
        /** Strictly map plugin DASH data into the host contract. No URL is returned unless independently checked. */
        internal fun parseDashInfo(
            raw: JSONObject?,
            skipDns: Boolean = false,
        ): HGDashInfo? = parseDashInfoDiagnostic(raw, skipDns).info

        @Suppress("UNUSED_PARAMETER")
        internal fun parseDashInfoDiagnostic(
            raw: JSONObject?,
            skipDns: Boolean = false,
        ): DashParseDiagnostic {
            if (raw == null) return DashParseDiagnostic(stage = "manifest", reason = "missing")
            val duration = raw.opt("duration").finiteNumber()
                ?: return DashParseDiagnostic(stage = "manifest.duration", reason = "missing_or_invalid")
            val minBufferTime = raw.opt("minBufferTime").finiteNumber()
                ?: return DashParseDiagnostic(stage = "manifest.min_buffer_time", reason = "missing_or_invalid")
            if (duration !in HGDashLimits.MIN_DURATION_SECONDS..HGDashLimits.MAX_DURATION_SECONDS) {
                return DashParseDiagnostic(stage = "manifest.duration", reason = "outside_allowed_range")
            }
            if (minBufferTime !in HGDashLimits.MIN_MIN_BUFFER_SECONDS..HGDashLimits.MAX_MIN_BUFFER_SECONDS) {
                return DashParseDiagnostic(stage = "manifest.min_buffer_time", reason = "outside_allowed_range")
            }
            val video = parseDashTrackDiagnostic(raw.optJSONObject("video"), video = true)
            if (video.track == null) return DashParseDiagnostic(stage = video.stage, reason = video.reason)
            val audio = parseDashTrackDiagnostic(raw.optJSONObject("audio"), video = false)
            if (audio.track == null) return DashParseDiagnostic(stage = audio.stage, reason = audio.reason)
            return DashParseDiagnostic(info = HGDashInfo(duration, minBufferTime, video.track, audio.track))
        }

        private fun parseDashTrackDiagnostic(
            raw: JSONObject?,
            video: Boolean,
        ): DashTrackParseDiagnostic {
            val role = if (video) "video" else "audio"
            fun reject(field: String, reason: String = "invalid") = DashTrackParseDiagnostic(stage = "$role.$field", reason = reason)
            if (raw == null) return reject("track", "missing")
            val id = raw.opt("id").positiveInt() ?: return reject("track.id")
            val mimeType = PluginOut.s(raw.opt("mimeType") ?: raw.opt("mime_type"), 80).lowercase()
            val codecs = PluginOut.s(raw.opt("codecs") ?: raw.opt("codec"), 100)
            val codecSupported = if (video) {
                mimeType == "video/mp4" && Regex("^(?:avc1\\.[0-9A-Fa-f]{6}|avc3\\.[0-9A-Fa-f]{6}|hev1\\.[A-Za-z0-9.]{1,80}|hvc1\\.[A-Za-z0-9.]{1,80}|av01\\.[A-Za-z0-9.]{1,80}|vp09\\.[A-Za-z0-9.]{1,80})$").matches(codecs)
            } else {
                mimeType == "audio/mp4" && Regex("^(?:mp4a\\.40\\.(?:2|5|29)|ac-3|ec-3|opus)$", RegexOption.IGNORE_CASE).matches(codecs)
            }
            if (!codecSupported) return reject("track.mime_or_codec", "unsupported")

            val bandwidth = raw.opt("bandwidth").positiveLong() ?: return reject("track.bandwidth", "missing_or_invalid")
            if (bandwidth > HGDashLimits.MAX_BANDWIDTH) return reject("track.bandwidth", "above_limit")
            val width: Int?
            val height: Int?
            val frameRate: String?
            if (video) {
                width = raw.opt("width").positiveInt() ?: return reject("track.width")
                height = raw.opt("height").positiveInt() ?: return reject("track.height")
                if (width > HGDashLimits.MAX_DIMENSION || height > HGDashLimits.MAX_DIMENSION) return reject("track.dimensions", "above_limit")
                frameRate = PluginOut.s(raw.opt("frameRate") ?: raw.opt("frame_rate"), 20).takeIf(::validFrameRate)
                    ?: return reject("track.frame_rate")
            } else {
                width = null
                height = null
                frameRate = null
            }

            val segmentBase = raw.optJSONObject("SegmentBase") ?: raw.optJSONObject("segment_base")
            val initialization = raw.opt("initializationRange") ?: raw.opt("initialization_range") ?: raw.opt("initRange") ?: raw.opt("init_range")
                ?: segmentBase?.opt("Initialization")?.let { init ->
                    if (init is JSONObject) init.opt("range") ?: init.opt("Range") else init
                }
            val index = raw.opt("indexRange") ?: raw.opt("index_range") ?: segmentBase?.opt("indexRange") ?: segmentBase?.opt("index_range")
            val initializationRange = PluginOut.s(initialization, 40).takeIf(::validByteRange) ?: return reject("track.initialization_range")
            val indexRange = PluginOut.s(index, 40).takeIf(::validByteRange) ?: return reject("track.index_range")

            val primary = PluginOut.s(raw.opt("url") ?: raw.opt("baseUrl") ?: raw.opt("base_url"), 2000)
            val rawBackups = ArrayList<String>()
            for (key in listOf("backupUrls", "backup_urls", "backupUrl", "backup_url")) {
                when (val value = raw.opt(key)) {
                    is JSONArray -> for (i in 0 until minOf(value.length(), 20)) rawBackups += PluginOut.s(value.opt(i), 2000)
                    is String -> rawBackups += PluginOut.s(value, 2000)
                }
            }
            val failures = sortedSetOf<String>()
            val safeUrls = (listOf(primary) + rawBackups).asSequence()
                .filter(String::isNotBlank)
                .distinct()
                .filter { url ->
                    val result = validateDashUrl(url)
                    if (!result.accepted) failures.add(result.reason)
                    result.accepted
                }
                .take(21)
                .toList()
            if (safeUrls.isEmpty()) {
                return reject("url", "no_safe_candidates:${failures.joinToString("+").ifEmpty { "no_candidates" }}")
            }
            return DashTrackParseDiagnostic(
                track = HGDashTrack(
                    id = id, url = safeUrls.first(), backupUrls = safeUrls.drop(1), mimeType = mimeType,
                    codecs = codecs, bandwidth = bandwidth, width = width, height = height, frameRate = frameRate,
                    initializationRange = initializationRange, indexRange = indexRange,
                ),
            )
        }

        private fun validateDashUrl(raw: String): DashUrlValidation {
            if (raw.length > 2000 || raw.any { it.code < 0x20 || it.code == 0x7f }) return DashUrlValidation(false, "url_invalid")
            val uri = runCatching { java.net.URI(raw) }.getOrNull() ?: return DashUrlValidation(false, "url_invalid")
            val host = uri.host?.takeIf(String::isNotBlank) ?: return DashUrlValidation(false, "host_invalid")
            if (!uri.scheme.equals("https", ignoreCase = true)) return DashUrlValidation(false, "scheme_not_https")
            if (uri.rawUserInfo != null) return DashUrlValidation(false, "credentials_present")
            if (uri.port != -1 && uri.port != 443) return DashUrlValidation(false, "port_not_allowed")
            if (uri.rawFragment != null) return DashUrlValidation(false, "fragment_present")
            return DashUrlValidation(true, "accepted")
        }

        private fun validByteRange(value: String): Boolean {
            val match = Regex("^(0|[1-9][0-9]{0,12})-(0|[1-9][0-9]{0,12})$").matchEntire(value) ?: return false
            val start = match.groupValues[1].toLongOrNull() ?: return false
            val end = match.groupValues[2].toLongOrNull() ?: return false
            return start <= end && end <= HGDashLimits.MAX_RANGE
        }

        private fun validFrameRate(value: String): Boolean {
            if (value.length > 20 || !Regex("^[0-9]{1,5}(?:\\.[0-9]{1,6})?(?:/[1-9][0-9]{0,4})?$").matches(value)) return false
            val parts = value.split('/')
            val numerator = parts[0].toDoubleOrNull() ?: return false
            val denominator = parts.getOrNull(1)?.toDoubleOrNull() ?: 1.0
            val rate = numerator / denominator
            return rate.isFinite() && rate in 0.1..240.0
        }

        private fun Any?.finiteNumber(): Double? = (this as? Number)?.toDouble()?.takeIf(Double::isFinite)
        private fun Any?.positiveLong(): Long? {
            val value = (this as? Number)?.toDouble() ?: return null
            if (!value.isFinite() || value < 1.0 || value > Long.MAX_VALUE.toDouble() || value % 1.0 != 0.0) return null
            return value.toLong().takeIf { it > 0 }
        }
        private fun Any?.positiveInt(): Int? = positiveLong()?.takeIf { it <= Int.MAX_VALUE }?.toInt()

        @Suppress("UNUSED_PARAMETER")
        internal fun parseBlocks(
            raw: Any?,
            media: DomainPolicy,
            pid: String,
            learnedUA: String? = null,
            skipDns: Boolean = false,
            log: (String) -> Unit = {},
            onCheckHost: ((String) -> Boolean)? = null,
        ): List<HGDetailBlock> {
            val list = PluginOut.objs(raw, 80)
            if (list.isEmpty()) return emptyList()
            fun transformOfObj(v: Any?): JSONObject? {
                val o = v as? JSONObject ?: return null
                return if (o.optString("type") in setOf("stripes", "aes", "xor")) o else null
            }
            fun hostAllowed(h: String): Boolean = h.isNotBlank()
            fun safeImage(u: String, headers: Map<String, String> = emptyMap(), transform: JSONObject? = null): String {
                val h = runCatching { java.net.URI(u).host }.getOrNull() ?: return ""
                if (!hostAllowed(h)) return ""
                val encrypted = transform != null ||
                    app.iduanju.core.huangguo.CoverCrypto.kind(u) != app.iduanju.core.huangguo.CoverCrypto.Kind.plain
                return if (headers.isNotEmpty() || encrypted) PluginMedia.ref(pid, u, headers, transform) else u
            }
            val out = ArrayList<HGDetailBlock>()
            for ((idx, item) in list.withIndex()) {
                when (PluginOut.s(item.opt("type"), 20).lowercase()) {
                    "text" -> {
                        val rawText = (item.opt("text") as? String)?.trim()?.take(12000).orEmpty()
                        if (rawText.isEmpty() || ContentFilter.isBlocked(listOf(rawText))) continue
                        val heading = PluginOut.s(item.opt("style"), 20).equals("heading", ignoreCase = true)
                        out += HGDetailBlock.Text(id = "b$idx", text = rawText, heading = heading)
                    }
                    "image" -> {
                        val u = PluginOut.url(item.opt("url"))
                        val ref = safeImage(u, PluginOut.headers(item.opt("headers")), transformOfObj(item.opt("transform")))
                        if (ref.isEmpty()) continue
                        val caption = PluginOut.s(item.opt("caption"), 300).ifEmpty { null }
                        if (caption != null && ContentFilter.isBlocked(listOf(caption))) continue
                        out += HGDetailBlock.Image(id = "b$idx", url = ref, caption = caption)
                    }
                    "video", "audio" -> {
                        val isAudio = PluginOut.s(item.opt("type"), 20).equals("audio", ignoreCase = true)
                        val u = PluginOut.url(item.opt("url"))
                        val uri = runCatching { java.net.URI(u) }.getOrNull()
                        val host = uri?.host
                        if (uri == null || host == null || uri.scheme != "https" || uri.rawUserInfo != null ||
                            (uri.port != -1 && uri.port != 443) || !hostAllowed(host)
                        ) {
                            log("✕ 丢弃不符合 HTTPS/凭据/端口约束的详情视频块 ${host ?: u.take(40)}")
                            continue
                        }
                        val fmt = PluginOut.s(item.opt("format"), 16).lowercase().ifEmpty {
                            if (u.lowercase().contains(".m3u8")) "hls" else if (isAudio) "mp3" else "mp4"
                        }
                        val posterUrl = PluginOut.url(item.opt("poster"))
                        val posterRef = if (posterUrl.isNotEmpty()) {
                            safeImage(
                                posterUrl,
                                PluginOut.headers(item.opt("posterHeaders") ?: item.opt("headers")),
                                transformOfObj(item.opt("posterTransform") ?: item.opt("transform")),
                            ).ifEmpty { null }
                        } else null
                        val hdrs = LinkedHashMap(PluginOut.headers(item.opt("headers")))
                        if (hdrs.keys.none { it.equals("user-agent", ignoreCase = true) }) {
                            hdrs["User-Agent"] = learnedUA ?: PluginHost.DEFAULT_UA
                        }
                        val caption = PluginOut.s(item.opt("caption"), 300).ifEmpty { null }
                        if (caption != null && ContentFilter.isBlocked(listOf(caption))) continue
                        out += if (isAudio) HGDetailBlock.Audio(
                            id = "b$idx", url = u, format = fmt, poster = posterRef, headers = hdrs, caption = caption,
                        ) else HGDetailBlock.Video(
                            id = "b$idx", url = u, format = fmt, poster = posterRef, headers = hdrs, caption = caption,
                        )
                    }
                }
            }
            return out
        }
        private val DANMAKU_EXPORT_RE = Regex("""(?:async\s+)?danmaku\s*(?:\(|:)""")
        private fun b64(s: String) = Base64Codec.encodeUrlNoPadding(s.toByteArray())
        private fun unb64(s: String) = String(Base64Codec.decodeUrl(s))
        /** Plugin `expiresAt` has historically been emitted as seconds or milliseconds. Normalize
         * once to epoch milliseconds so cache readers use one unit; missing/non-positive stays 0. */
        internal fun normalizeExpiresAt(raw: Long): Long = when {
            raw <= 0L -> 0L
            raw < 1_000_000_000_000L -> if (raw > Long.MAX_VALUE / 1000L) Long.MAX_VALUE else raw * 1000L
            else -> raw
        }

        /** Decide HLS from the path extension only, not a query or fragment that happens to contain `.m3u8`. */
        fun isM3u8Url(raw: String): Boolean = runCatching {
            java.net.URI(raw).path?.substringAfterLast('/', "")?.endsWith(".m3u8", ignoreCase = true) == true
        }.getOrDefault(false)

        fun isPlugin(id: String) = id.startsWith("plugin:")
        fun sid(pid: String, id: String) = "plugin:$pid:${b64(id)}"
        fun parseSid(s: String): Pair<String, String>? { val p = s.split(":"); return if (p.size == 3 && p[0] == "plugin") runCatching { p[1] to unb64(p[2]) }.getOrNull() else null }
        fun epVid(pid: String, id: String, ep: String) = "plugin:$pid:${b64(id)}:${b64(ep)}"
        fun parseEp(s: String): Triple<String, String, String>? { val p = s.split(":"); return if (p.size == 4 && p[0] == "plugin") runCatching { Triple(p[1], unb64(p[2]), unb64(p[3])) }.getOrNull() else null }
        fun pluginId(s: String): String? = s.split(":").takeIf { it.size >= 3 && it[0] == "plugin" }?.get(1)
    }
}
