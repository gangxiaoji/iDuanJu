package app.iduanju.rss

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.iduanju.core.rss.RssArticle
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RssStoreStateMergeTest {
    @Test
    fun importingNewerArticleStateOverwritesAndUnmarksExistingSqliteState() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val suffix = System.nanoTime()
        val localDb = "rss-state-local-$suffix.db"
        val remoteDb = "rss-state-remote-$suffix.db"
        try {
            RssStore(context, localDb).use { localStore ->
                RssStore(context, remoteDb).use { remoteStore ->
                    val local = RssStoreStorage(localStore)
                    val remote = RssStoreStorage(remoteStore)
                    val feed = RssFeedRecord("feed", "频道", "https://example.com/feed.xml", updatedAtMs = 1L)
                    local.upsertFeed(feed)
                    remote.upsertFeed(feed)
                    local.upsertArticles("feed", listOf(RssArticle(
                        id = "article", feedId = "feed", title = "标题", link = "https://example.com/a",
                        read = true, starred = true, readLater = true, stateUpdatedAtMs = 100L,
                    )))
                    remote.upsertArticles("feed", listOf(RssArticle(
                        id = "article", feedId = "feed", title = "标题", link = "https://example.com/a",
                        read = false, starred = false, readLater = false, stateUpdatedAtMs = 200L,
                    )))

                    RssBackup(local).importJson(RssBackup(remote).exportJson(), merge = true)

                    val imported = local.article("article")!!
                    assertFalse(imported.read)
                    assertFalse(imported.starred)
                    assertFalse(imported.readLater)
                    assertEquals(200L, imported.stateUpdatedAtMs)
                }
            }
        } finally {
            context.deleteDatabase(localDb)
            context.deleteDatabase(remoteDb)
        }
    }
}
