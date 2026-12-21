package app.iduanju.core.rss

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RssFeedParserTest {
    @Test
    fun parsesRssFeedWithMetadataAndAbsoluteMediaUrls() {
        val feed = RssFeedParser.parse(fixture("mixed-feed.xml"), "https://example.com/feed")

        assertEquals("示例频道", feed.title)
        assertEquals("https://example.com/", feed.siteUrl)
        assertEquals(2, feed.articles.size)
        val first = feed.articles[0]
        assertEquals("第一篇文章", first.title)
        assertEquals("guide-1", first.id)
        assertEquals("https://example.com/articles/1", first.link)
        assertEquals(1700000000000L, first.publishedAtMs)
        assertEquals("https://example.com/cover.jpg", first.cover)
        assertEquals("作者甲", first.author)
        assertTrue(first.content.contains("<strong>完整正文</strong>"))
    }

    @Test
    fun parsesAtomLinksDatesAndContent() {
        val xml = """
            <feed xmlns="http://www.w3.org/2005/Atom">
              <title>Atom 示例</title>
              <link href="https://example.com/home" rel="alternate" />
              <entry>
                <id>tag:example.com,2026:entry-1</id>
                <title>Atom 文章</title>
                <link href="/articles/atom-1" />
                <published>2026-01-02T03:04:05Z</published>
                <author><name>作者乙</name></author>
                <summary>摘要</summary>
                <content type="html">&lt;p&gt;正文&lt;/p&gt;</content>
              </entry>
            </feed>
        """.trimIndent()

        val article = RssFeedParser.parse(xml, "https://example.com/feed").articles.single()
        assertEquals("tag:example.com,2026:entry-1", article.id)
        assertEquals("https://example.com/articles/atom-1", article.link)
        assertEquals(1767323045000L, article.publishedAtMs)
        assertEquals("作者乙", article.author)
        assertEquals("<p>正文</p>", article.content)
    }

    @Test
    fun acceptsEmptyFeedAndFallsBackToLinkForIdentity() {
        val empty = RssFeedParser.parse("<rss><channel><title>空频道</title></channel></rss>", "https://example.com/feed")
        assertEquals("空频道", empty.title)
        assertTrue(empty.articles.isEmpty())

        val feed = RssFeedParser.parse(
            """<rss><channel><item><title>无 GUID</title><link>/a</link><pubDate>bad</pubDate></item></channel></rss>""",
            "https://example.com/feeds/main.xml",
        )
        assertEquals("https://example.com/a", feed.articles.single().id)
        assertEquals(0L, feed.articles.single().publishedAtMs)
    }

    @Test
    fun validatesProtocolsCredentialsAndStandardPortPairingWithoutHostFiltering() {
        val feed = RssFeedParser.parse(
            """<rss><channel>
                <item><title>环回地址</title><link>http://127.0.0.1/a</link></item>
                <item><title>本地域名</title><link>http://feed.local/a</link></item>
                <item><title>匹配标准端口</title><link>http://example.com:80/a</link></item>
                <item><title>错误端口配对</title><link>http://example.com:443/a</link></item>
                <item><title>凭据</title><link>https://user@example.com/a</link></item>
                <item><title>非 HTTP</title><link>ftp://example.com/a</link></item>
                <item><title>无效媒体</title><link>/media</link><enclosure url="file:///secret" type="image/png" /></item>
            </channel></rss>""",
            "https://example.com/feed",
        )
        assertEquals("http://127.0.0.1/a", feed.articles[0].link)
        assertEquals("http://feed.local/a", feed.articles[1].link)
        assertEquals("http://example.com:80/a", feed.articles[2].link)
        assertEquals("", feed.articles[3].link)
        assertEquals("", feed.articles[4].link)
        assertEquals("", feed.articles[5].link)
        assertEquals("https://example.com/media", feed.articles[6].link)
        assertEquals("", feed.articles[6].cover)
    }

    @Test
    fun rssUrlPolicyChecksSyntaxWithoutFilteringHostOrIpCategories() {
        assertTrue(RssUrlPolicy.isSafeHttpUrl("http://127.0.0.1/feed"))
        assertTrue(RssUrlPolicy.isSafeHttpUrl("https://router.local/feed"))
        assertTrue(RssUrlPolicy.isSafeHttpUrl("https://example.com:443/article"))
        assertFalse(RssUrlPolicy.isSafeHttpUrl("https://user@example.com/article"))
        assertFalse(RssUrlPolicy.isSafeHttpUrl("http://example.com:443/article"))
        assertFalse(RssUrlPolicy.isSafeHttpUrl("file:///secret"))
    }

    @Test
    fun enforcesDocumentSizeLimit() {
        val xml = "<rss><channel><title>${"x".repeat((8 shl 20) + 1)}</title></channel></rss>"
        val error = runCatching { RssFeedParser.parse(xml, "https://example.com/feed") }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsDoctypeAndExternalEntities() {
        RssFeedParser.parse(
            "<!DOCTYPE x [<!ENTITY xxe SYSTEM 'file:///x'>]><rss/>",
            "https://example.com/feed",
        )
    }

    @Test
    fun rejectsBlankDocument() {
        val error = runCatching { RssFeedParser.parse("", "https://example.com/feed") }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
    }

    private fun fixture(name: String): String = requireNotNull(
        RssFeedParserTest::class.java.getResourceAsStream("/rss/$name"),
    ).bufferedReader().readText()
}
