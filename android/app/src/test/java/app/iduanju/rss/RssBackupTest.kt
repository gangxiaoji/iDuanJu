package app.iduanju.rss

import app.iduanju.core.rss.RssArticle
import app.iduanju.core.rss.RssIds
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.json.JSONObject

class RssBackupTest {
    @Test
    fun deletedFeedDoesNotReturnAfterRoundTrip() = runBlocking {
        val store = FakeRssStorage()
        val repository = RssRepository(store, fetch = { RSS })
        val id = repository.addFeed(URL)
        val backup = RssBackup(store)
        val exported = backup.exportJson()

        repository.removeFeed(id)
        backup.importJson(exported, merge = true)

        assertFalse(repository.hasFeed(id))
        assertTrue(store.deletedFeedAt(id) > 0L)
    }

    @Test
    fun roundTripKeepsMetadataAndStateButNotBody() {
        val source = FakeRssStorage()
        source.upsertFeed(RssFeedRecord("feed", "频道", URL, groups = listOf("技术"), updatedAtMs = 10L))
        source.upsertArticles("feed", listOf(RssArticle(
            id = "article", feedId = "feed", title = "标题", link = "https://example.com/a",
            summary = "摘要", content = "正文秘密", tags = listOf("AI 硬件", "公司"), read = true, starred = true,
        )))
        val json = RssBackup(source).exportJson()

        assertFalse(json.toString().contains("正文秘密"))
        val target = FakeRssStorage()
        RssBackup(target).importJson(json, merge = true)
        val restored = target.article("article")!!
        assertTrue(restored.read)
        assertTrue(restored.starred)
        assertEquals("", restored.content)
        assertEquals(listOf("AI 硬件", "公司"), restored.tags)
        assertEquals(listOf("技术"), target.feeds().single().groups)
        assertEquals(setOf("rss/subscriptions.json", "rss/articles.json", "rss/tombstones.json"), RssBackup(source).writeV2Files().keys)
    }

    @Test
    fun newerImportedStateCanExplicitlyUnmarkExistingFlags() {
        val target = FakeRssStorage()
        target.upsertFeed(RssFeedRecord("feed", "频道", URL, updatedAtMs = 1L))
        target.upsertArticles("feed", listOf(RssArticle(
            id = "article", feedId = "feed", title = "标题", link = "https://example.com/a",
            read = true, starred = true, readLater = true, stateUpdatedAtMs = 100L,
        )))
        val remote = FakeRssStorage()
        remote.upsertFeed(RssFeedRecord("feed", "频道", URL, updatedAtMs = 2L))
        remote.upsertArticles("feed", listOf(RssArticle(
            id = "article", feedId = "feed", title = "标题", link = "https://example.com/a",
            read = false, starred = false, readLater = false, stateUpdatedAtMs = 200L,
        )))

        RssBackup(target).importJson(RssBackup(remote).exportJson(), merge = true)

        val imported = target.article("article")!!
        assertFalse(imported.read)
        assertFalse(imported.starred)
        assertFalse(imported.readLater)
        assertEquals(200L, imported.stateUpdatedAtMs)
    }

    @Test
    fun archiveWithoutRssFilesLeavesExistingRssAlone() {
        val store = FakeRssStorage()
        store.upsertFeed(RssFeedRecord("feed", "频道", URL, updatedAtMs = 1L))

        RssBackup(store).importV2Files(emptyMap(), merge = true)

        assertEquals("feed", store.feeds().single().id)
    }

    @Test
    fun twoWayFileMergeKeepsUniqueRecordsAndNewestTombstoneAndState() {
        val local = FakeRssStorage()
        local.upsertFeed(RssFeedRecord("local", "本机频道", URL, updatedAtMs = 10L))
        local.upsertFeed(RssFeedRecord("shared", "旧频道名", URL, updatedAtMs = 10L))
        local.upsertFeed(RssFeedRecord("deleted", "已删除频道", URL, updatedAtMs = 40L))
        local.upsertArticles("local", listOf(RssArticle(
            id = "local-article", feedId = "local", title = "本机文章", link = "https://example.com/local",
        )))
        local.upsertArticles("shared", listOf(RssArticle(
            id = "shared-article", feedId = "shared", title = "旧标题", link = "https://example.com/shared",
            updatedAtMs = 10L, read = true, stateUpdatedAtMs = 100L,
        )))
        local.upsertArticles("deleted", listOf(RssArticle(
            id = "deleted-article", feedId = "deleted", title = "旧文章", link = "https://example.com/deleted",
        )))

        val peer = FakeRssStorage()
        peer.upsertFeed(RssFeedRecord("peer", "对端频道", "https://example.com/peer.xml", updatedAtMs = 20L))
        peer.upsertFeed(RssFeedRecord("shared", "新频道名", URL, updatedAtMs = 20L))
        peer.upsertArticles("peer", listOf(RssArticle(
            id = "peer-article", feedId = "peer", title = "对端文章", link = "https://example.com/peer",
        )))
        peer.upsertArticles("shared", listOf(RssArticle(
            id = "shared-article", feedId = "shared", title = "新标题", link = "https://example.com/shared",
            updatedAtMs = 20L, read = false, stateUpdatedAtMs = 50L,
        )))
        peer.removeFeed("deleted", deletedAtMs = 100L)

        val localFiles = RssBackup(local).writeV2Files()
        val peerFiles = RssBackup(peer).writeV2Files().mapValues { JSONObject(it.value) }
        val merged = RssBackup(FakeRssStorage()).mergeV2Files(localFiles, peerFiles)
        val target = FakeRssStorage()
        RssBackup(target).importV2Files(merged.mapValues { JSONObject(it.value) }, merge = true)

        assertEquals(setOf("local", "peer", "shared"), target.feeds().map { it.id }.toSet())
        assertEquals(100L, target.deletedFeedAt("deleted"))
        assertEquals(setOf("local-article", "peer-article", "shared-article"), target.articles(RssQuery()).map { it.id }.toSet())
        assertEquals("新标题", target.article("shared-article")?.title)
        assertTrue(target.article("shared-article")?.read == true)
        assertEquals(100L, target.article("shared-article")?.stateUpdatedAtMs)
    }

    @Test
    fun pluginArticlesWithSameRemoteIdInDifferentFeedsSurviveTwoWayMerge() {
        val pluginId = "com.example.rss"
        val feedA = RssIds.pluginFeed(pluginId, "feed-a")
        val feedB = RssIds.pluginFeed(pluginId, "feed-b")
        val articleA = RssIds.pluginArticle(pluginId, feedA, "same-remote-id")
        val articleB = RssIds.pluginArticle(pluginId, feedB, "same-remote-id")
        val local = FakeRssStorage()
        local.upsertFeed(RssFeedRecord(feedA, "频道 A", URL, pluginId = pluginId, updatedAtMs = 10L))
        local.upsertArticles(feedA, listOf(RssArticle(
            id = articleA, feedId = feedA, title = "A 的文章", link = "https://example.com/a",
            read = true, stateUpdatedAtMs = 20L,
        )))
        val peer = FakeRssStorage()
        peer.upsertFeed(RssFeedRecord(feedB, "频道 B", URL, pluginId = pluginId, updatedAtMs = 11L))
        peer.upsertArticles(feedB, listOf(RssArticle(
            id = articleB, feedId = feedB, title = "B 的文章", link = "https://example.com/b",
            starred = true, stateUpdatedAtMs = 21L,
        )))

        val merged = RssBackup(FakeRssStorage()).mergeV2Files(
            RssBackup(local).writeV2Files(), RssBackup(peer).writeV2Files().mapValues { JSONObject(it.value) },
        )
        val target = FakeRssStorage()
        RssBackup(target).importV2Files(merged.mapValues { JSONObject(it.value) }, merge = true)

        assertTrue(articleA != articleB)
        assertEquals(setOf(articleA, articleB), target.articles(RssQuery()).map { it.id }.toSet())
        assertEquals(feedA, target.article(articleA)?.feedId)
        assertEquals(feedB, target.article(articleB)?.feedId)
        assertTrue(target.article(articleA)?.read == true)
        assertTrue(target.article(articleB)?.starred == true)
    }

    @Test
    fun importedUnsafeArticleLinksAreSkippedAndUnsafeCoversCleared() {
        val target = FakeRssStorage()
        val feeds = JSONArray().put(JSONObject().put("id", "feed").put("name", "频道").put("url", URL))
        val articles = JSONArray()
            .put(JSONObject().put("id", "unsafe").put("feedId", "feed").put("title", "危险")
                .put("link", "intent://launch#Intent;scheme=evil;end"))
            .put(JSONObject().put("id", "safe").put("feedId", "feed").put("title", "安全")
                .put("link", "https://example.com/article").put("cover", "file:///secret.jpg"))

        RssBackup(target).importJson(JSONObject().put("feeds", feeds).put("articles", articles), merge = true)

        assertEquals(null, target.article("unsafe"))
        assertEquals("", target.article("safe")?.cover)
    }

    @Test
    fun oversizedRssArchiveFileFailsInsteadOfBeingOmitted() {
        val store = FakeRssStorage()
        store.upsertFeed(RssFeedRecord("feed", "频道", URL, updatedAtMs = 1L))
        store.upsertArticles("feed", listOf(RssArticle(
            id = "article", feedId = "feed", title = "标题", link = "https://example.com/a",
            summary = "x".repeat((8 shl 20) + 1),
        )))

        val error = runCatching { RssBackup(store).writeV2Files() }.exceptionOrNull()
        assertTrue(error is IllegalStateException)
        assertTrue(error?.message.orEmpty().contains("8 MiB"))
    }

    private companion object {
        const val URL = "https://example.com/feed.xml"
        const val RSS = "<rss><channel><title>频道</title><item><guid>a</guid><title>标题</title><link>https://example.com/a</link></item></channel></rss>"
    }
}
