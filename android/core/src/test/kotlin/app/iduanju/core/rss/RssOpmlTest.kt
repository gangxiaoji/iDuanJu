package app.iduanju.core.rss

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RssOpmlTest {
    @Test
    fun importsNestedGroupsAndRoundTrips() {
        val input = """<opml version="2.0"><body><outline text="技术"><outline text="示例 &amp; 测试" xmlUrl="https://EXAMPLE.com:443/rss"/></outline><outline text="未分组" xmlUrl="https://example.org/feed"/></body></opml>"""
        val feeds = RssOpml.parse(input)

        assertEquals(listOf("技术"), feeds.first().groups)
        assertEquals("示例 & 测试", feeds.first().name)
        assertEquals("https://example.com/rss", feeds.first().url)
        assertEquals(emptyList<String>(), feeds.last().groups)
        assertEquals(feeds, RssOpml.parse(RssOpml.export(feeds)))
    }

    @Test
    fun deduplicatesUrlsWithoutHostFilteringAndRejectsInvalidUrlSyntax() {
        val feeds = RssOpml.parse(
            """<opml><body>
                <outline text="一" xmlUrl="https://example.com/rss"/>
                <outline text="重复" xmlUrl="https://EXAMPLE.com:443/rss"/>
                <outline text="本机" xmlUrl="http://127.0.0.1/rss"/>
                <outline text="本地域名" xmlUrl="http://router.local/rss"/>
                <outline text="标准端口" xmlUrl="http://example.net:80/feed"/>
                <outline text="文件" xmlUrl="file:///tmp/feed.xml"/>
                <outline text="凭据" xmlUrl="https://user@example.org/feed"/>
                <outline text="错误端口一" xmlUrl="http://example.org:443/feed"/>
                <outline text="错误端口二" xmlUrl="https://example.org:80/feed"/>
                <outline text="无地址"/>
            </body></opml>""",
        )

        assertEquals(4, feeds.size)
        assertEquals("一", feeds.first().name)
        assertTrue(feeds.any { it.url == "http://127.0.0.1/rss" })
        assertTrue(feeds.any { it.url == "http://router.local/rss" })
        assertTrue(feeds.any { it.url == "http://example.net/feed" })
    }

    @Test
    fun identitiesAreStableAndUrlSafe() {
        val feed = RssIds.feed("https://example.com/中文?a=1&b=2")
        val pluginFeedA = RssIds.pluginFeed("demo.source", "feed-a")
        val pluginFeedB = RssIds.pluginFeed("demo.source", "feed-b")
        val article = RssIds.pluginArticle("demo.source", pluginFeedA, "文章/1")
        val sameRemoteIdInOtherFeed = RssIds.pluginArticle("demo.source", pluginFeedB, "文章/1")

        assertEquals(feed, RssIds.feed("https://example.com/中文?a=1&b=2"))
        assertTrue(feed.startsWith("rss:"))
        assertTrue(article.startsWith("plugin:demo.source:article:"))
        assertTrue(article != sameRemoteIdInOtherFeed)
        assertEquals("文章/1", RssIds.decodePluginArticleId("demo.source", pluginFeedA, article))
        assertEquals(null, RssIds.decodePluginArticleId("demo.source", pluginFeedB, article))
        assertFalse(article.substringAfterLast(':').contains('/'))
        assertFalse(article.endsWith("="))
    }
}
