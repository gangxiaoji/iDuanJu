package app.iduanju.rss

import app.iduanju.core.rss.RssArticle
import app.iduanju.core.rss.RssUrlPolicy
import org.json.JSONArray
import org.json.JSONObject

class RssBackup(private val store: RssStorage) {
    fun exportJson(): JSONObject {
        val feeds = store.feeds()
        check(feeds.size <= MAX_FEEDS) { "RSS 订阅数量超过备份上限（$MAX_FEEDS），未导出 RSS 数据" }
        val articles = feeds.flatMap { feed -> allArticles(feed.id) }.distinctBy { it.id }
        check(articles.size <= MAX_ARTICLES) { "RSS 文章数量超过备份上限（$MAX_ARTICLES），未导出 RSS 数据" }
        val tombstones = store.tombstones()
        check(tombstones.size <= MAX_TOMBSTONES) { "RSS 删除记录数量超过备份上限（$MAX_TOMBSTONES），未导出 RSS 数据" }
        return JSONObject()
            .put("version", 1)
            .put("exportedAtMs", System.currentTimeMillis())
            .put("feeds", JSONArray(feeds.map(::feedJson)))
            .put("articles", JSONArray(articles.map(::articleJson)))
            .put("tombstones", JSONArray(tombstones.map {
                JSONObject().put("feedId", it.feedId).put("deletedAtMs", it.deletedAtMs)
            }))
    }

    fun importJson(value: JSONObject, merge: Boolean) {
        require(value.toString().toByteArray(Charsets.UTF_8).size <= 32 shl 20) { "RSS 备份超过 32 MiB" }
        val feeds = objects(value.optJSONArray("feeds"), 5000).mapNotNull(::feedFromJson)
        val articles = objects(value.optJSONArray("articles"), 50_000).mapNotNull(::articleFromJson)
        val tombstones = objects(value.optJSONArray("tombstones"), 5000).mapNotNull { row ->
            val id = row.optString("feedId").take(2000)
            if (id.isEmpty()) null else RssFeedTombstone(id, row.optLong("deletedAtMs", 0L).coerceAtLeast(0L))
        }
        val localDeleted = store.tombstones().associate { it.feedId to it.deletedAtMs }
        tombstones.forEach { tombstone ->
            if (tombstone.deletedAtMs > localDeleted[tombstone.feedId].orZero()) {
                store.removeFeed(tombstone.feedId, tombstone.deletedAtMs)
            }
        }
        if (!merge) {
            val incoming = feeds.mapTo(HashSet()) { it.id }
            store.feeds().filter { it.id !in incoming }.forEach { store.removeFeed(it.id) }
        }
        feeds.forEach { feed ->
            val deleted = store.deletedFeedAt(feed.id)
            if (deleted >= feed.updatedAtMs && deleted > 0L) return@forEach
            val existing = store.feeds().firstOrNull { it.id == feed.id }
            if (existing == null || feed.updatedAtMs >= existing.updatedAtMs) store.upsertFeed(feed)
        }
        articles.forEach { incoming ->
            if (!store.hasFeed(incoming.feedId)) return@forEach
            val existing = store.article(incoming.id)
            val metadata = if (existing == null || incoming.updatedAtMs >= existing.updatedAtMs) incoming else existing
            val state = if (existing == null || incoming.stateUpdatedAtMs >= existing.stateUpdatedAtMs) incoming else existing
            store.upsertArticles(incoming.feedId, listOf(metadata.copy(
                content = existing?.content.orEmpty(),
                read = state.read,
                starred = state.starred,
                readLater = state.readLater,
                stateUpdatedAtMs = state.stateUpdatedAtMs,
            )))
        }
    }

    fun writeV2Files(): Map<String, String> {
        val root = exportJson()
        val files = linkedMapOf(
            "rss/subscriptions.json" to JSONObject().put("version", 1).put("feeds", root.optJSONArray("feeds")).toString(),
            "rss/articles.json" to JSONObject().put("version", 1).put("articles", root.optJSONArray("articles")).toString(),
            "rss/tombstones.json" to JSONObject().put("version", 1).put("tombstones", root.optJSONArray("tombstones")).toString(),
        )
        var totalBytes = 0L
        files.forEach { (path, text) ->
            val bytes = text.toByteArray(Charsets.UTF_8).size
            check(bytes <= MAX_FILE_BYTES) { "$path 超过 8 MiB 备份上限，未导出 RSS 数据" }
            totalBytes += bytes
        }
        check(totalBytes <= MAX_TOTAL_BYTES) { "RSS 备份文件总量超过 24 MiB 上限，未导出 RSS 数据" }
        return files
    }

    fun importV2Files(files: Map<String, JSONObject>, merge: Boolean = true) {
        if (RSS_PATHS.none(files::containsKey)) return
        val root = JSONObject()
            .put("version", 1)
            .put("feeds", files["rss/subscriptions.json"]?.optJSONArray("feeds") ?: JSONArray())
            .put("articles", files["rss/articles.json"]?.optJSONArray("articles") ?: JSONArray())
            .put("tombstones", files["rss/tombstones.json"]?.optJSONArray("tombstones") ?: JSONArray())
        importJson(root, merge)
    }

    /** Merge the current device's RSS snapshot with peer files before a two-way backup is written. */
    fun mergeV2Files(localFiles: Map<String, String>, peerFiles: Map<String, JSONObject>): Map<String, String> {
        if (RSS_PATHS.none { localFiles.containsKey(it) || peerFiles.containsKey(it) }) return emptyMap()

        fun rows(path: String, key: String, limit: Int): List<JSONObject> = buildList {
            localFiles[path]?.let { addAll(objects(JSONObject(it).optJSONArray(key), limit)) }
            peerFiles[path]?.let { addAll(objects(it.optJSONArray(key), limit)) }
        }

        val feeds = LinkedHashMap<String, RssFeedRecord>()
        rows("rss/subscriptions.json", "feeds", MAX_FEEDS * 2).mapNotNull(::feedFromJson).forEach { incoming ->
            val existing = feeds[incoming.id]
            if (existing == null || incoming.updatedAtMs >= existing.updatedAtMs) feeds[incoming.id] = incoming
        }

        val tombstones = LinkedHashMap<String, Long>()
        rows("rss/tombstones.json", "tombstones", MAX_TOMBSTONES * 2).forEach { row ->
            val id = row.optString("feedId").take(2000)
            if (id.isNotEmpty()) {
                val deletedAt = row.optLong("deletedAtMs", 0L).coerceAtLeast(0L)
                tombstones[id] = maxOf(tombstones[id] ?: 0L, deletedAt)
            }
        }
        feeds.values.toList().forEach { feed ->
            val deletedAt = tombstones[feed.id] ?: 0L
            if (deletedAt > 0L && deletedAt >= feed.updatedAtMs) feeds.remove(feed.id)
            else if (deletedAt > 0L) tombstones.remove(feed.id)
        }
        check(feeds.size <= MAX_FEEDS) { "RSS 订阅数量超过备份上限（$MAX_FEEDS），未导出 RSS 数据" }
        check(tombstones.size <= MAX_TOMBSTONES) { "RSS 删除记录数量超过备份上限（$MAX_TOMBSTONES），未导出 RSS 数据" }

        val articleVersions = LinkedHashMap<String, Pair<RssArticle, RssArticle>>()
        rows("rss/articles.json", "articles", MAX_ARTICLES * 2).mapNotNull(::articleFromJson).forEach { incoming ->
            val (metadata, state) = articleVersions[incoming.id] ?: (incoming to incoming)
            articleVersions[incoming.id] =
                (if (incoming.updatedAtMs >= metadata.updatedAtMs) incoming else metadata) to
                (if (incoming.stateUpdatedAtMs >= state.stateUpdatedAtMs) incoming else state)
        }

        val activeFeedIds = feeds.keys
        val mergedArticles = articleVersions.values.mapNotNull { (metadata, state) ->
            if (metadata.feedId !in activeFeedIds) null else metadata.copy(
                read = state.read,
                starred = state.starred,
                readLater = state.readLater,
                stateUpdatedAtMs = state.stateUpdatedAtMs,
            )
        }.sortedBy { it.id }
        check(mergedArticles.size <= MAX_ARTICLES) { "RSS 文章数量超过备份上限（$MAX_ARTICLES），未导出 RSS 数据" }
        val output = linkedMapOf(
            "rss/subscriptions.json" to JSONObject().put("version", 1)
                .put("feeds", JSONArray(feeds.values.sortedBy { it.id }.map(::feedJson))).toString(),
            "rss/articles.json" to JSONObject().put("version", 1)
                .put("articles", JSONArray(mergedArticles.map(::articleJson))).toString(),
            "rss/tombstones.json" to JSONObject().put("version", 1)
                .put("tombstones", JSONArray(tombstones.entries.sortedBy { it.key }.map { (id, deletedAt) ->
                    JSONObject().put("feedId", id).put("deletedAtMs", deletedAt)
                })).toString(),
        )
        var totalBytes = 0L
        output.forEach { (path, text) ->
            val bytes = text.toByteArray(Charsets.UTF_8).size
            check(bytes <= MAX_FILE_BYTES) { "$path 超过 8 MiB 备份上限，未导出 RSS 数据" }
            totalBytes += bytes
        }
        check(totalBytes <= MAX_TOTAL_BYTES) { "RSS 备份文件总量超过 24 MiB 上限，未导出 RSS 数据" }
        return output
    }

    private fun allArticles(feedId: String): List<RssArticle> {
        val result = ArrayList<RssArticle>()
        var page = 1
        while (true) {
            val rows = store.articles(RssQuery(feedId = feedId, page = page++, pageSize = 500))
            result += rows
            if (rows.size < 500) break
        }
        return result
    }

    private fun feedJson(feed: RssFeedRecord) = JSONObject()
        .put("id", feed.id).put("name", feed.name).put("url", feed.url)
        .put("siteUrl", feed.siteUrl).put("icon", feed.icon).put("groups", JSONArray(feed.groups))
        .put("pluginId", feed.pluginId).put("updatedAtMs", feed.updatedAtMs)

    private fun articleJson(article: RssArticle) = JSONObject()
        .put("id", article.id).put("feedId", article.feedId).put("title", article.title)
        .put("link", article.link).put("author", article.author).put("publishedAtMs", article.publishedAtMs)
        .put("updatedAtMs", article.updatedAtMs).put("summary", article.summary).put("cover", article.cover)
        .put("read", article.read).put("starred", article.starred).put("readLater", article.readLater)
        .put("stateUpdatedAtMs", article.stateUpdatedAtMs).put("tags", JSONArray(article.tags))

    private fun feedFromJson(row: JSONObject): RssFeedRecord? {
        val id = row.optString("id").take(2000)
        val name = row.optString("name").take(2000)
        val url = row.optString("url").take(4000)
        if (id.isEmpty() || name.isEmpty() || !RssUrlPolicy.isSafeHttpUrl(url)) return null
        val groups = (0 until minOf(row.optJSONArray("groups")?.length() ?: 0, 50)).map {
            row.optJSONArray("groups")?.optString(it)?.take(200).orEmpty()
        }.filter { it.isNotEmpty() }
        return RssFeedRecord(
            id, name, url,
            row.optString("siteUrl").take(4000).takeIf(RssUrlPolicy::isSafeHttpUrl).orEmpty(),
            row.optString("icon").take(4000).takeIf(RssUrlPolicy::isSafeHttpUrl).orEmpty(),
            groups, row.optString("pluginId").take(100), row.optLong("updatedAtMs", 0L).coerceAtLeast(0L),
        )
    }

    private fun articleFromJson(row: JSONObject): RssArticle? {
        val id = row.optString("id").take(4000)
        val feedId = row.optString("feedId").take(2000)
        val title = row.optString("title").take(2000)
        val link = row.optString("link").take(4000)
        if (id.isEmpty() || feedId.isEmpty() || title.isEmpty() || !RssUrlPolicy.isSafeHttpUrl(link)) return null
        val tagArray = row.optJSONArray("tags")
        val tags = (0 until minOf(tagArray?.length() ?: 0, 30)).mapNotNull {
            tagArray?.optString(it)?.trim()?.take(200)?.takeIf(String::isNotEmpty)
        }.distinct()
        return RssArticle(
            id = id, feedId = feedId, title = title, link = link,
            author = row.optString("author").take(300),
            publishedAtMs = row.optLong("publishedAtMs", 0L).coerceAtLeast(0L),
            updatedAtMs = row.optLong("updatedAtMs", 0L).coerceAtLeast(0L),
            summary = row.optString("summary").take(12000), content = "",
            cover = row.optString("cover").take(4000).takeIf(RssUrlPolicy::isSafeHttpUrl).orEmpty(),
            read = row.optBoolean("read"),
            starred = row.optBoolean("starred"), readLater = row.optBoolean("readLater"),
            stateUpdatedAtMs = row.optLong("stateUpdatedAtMs", 0L).coerceAtLeast(0L), tags = tags,
        )
    }

    private fun objects(array: JSONArray?, limit: Int): List<JSONObject> {
        val count = array?.length() ?: 0
        require(count <= limit) { "RSS 备份记录数量超过上限（$limit），未导入 RSS 数据" }
        return (0 until count).mapNotNull { array?.optJSONObject(it) }
    }

    private fun Long?.orZero() = this ?: 0L

    private companion object {
        const val MAX_FEEDS = 5000
        const val MAX_ARTICLES = 50_000
        const val MAX_TOMBSTONES = 5000
        const val MAX_FILE_BYTES = 8 shl 20
        const val MAX_TOTAL_BYTES = 24 shl 20
        val RSS_PATHS = setOf("rss/subscriptions.json", "rss/articles.json", "rss/tombstones.json")
    }
}
