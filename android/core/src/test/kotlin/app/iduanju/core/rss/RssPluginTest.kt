package app.iduanju.core.rss

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RssPluginTest {
    @Test
    fun normalizesPluginArticle() {
        val article = RssPlugin.normalizeArticle(
            JSONObject("""{"id":"a1","feedId":"untrusted","title":"标题","link":"https://example.com/a1","publishedAtMs":1700000000000,"unread":true,"starred":true}"""),
            "feed1",
        )!!

        assertEquals("a1", article.id)
        assertEquals("feed1", article.feedId)
        assertEquals(1700000000000L, article.publishedAtMs)
        assertFalse(article.read)
        assertTrue(article.starred)
    }

    @Test
    fun dropsInvalidRowsAndDeduplicatesPages() {
        val page = RssPlugin.normalizePage(
            JSONObject()
                .put("items", JSONArray()
                    .put("not-an-object")
                    .put(JSONObject().put("id", "a").put("title", "有效").put("link", "https://example.com/a"))
                    .put(JSONObject().put("id", "a").put("title", "重复").put("link", "https://example.com/a"))
                    .put(JSONObject().put("id", "").put("title", "无 ID").put("link", "https://example.com/b"))
                    .put(JSONObject().put("id", "c").put("title", "环回地址").put("link", "http://127.0.0.1/c"))
                    .put(JSONObject().put("id", "d").put("title", "本地域名").put("link", "https://service.local/d"))
                    .put(JSONObject().put("id", "e").put("title", "非 HTTP").put("link", "ftp://example.com/e"))
                    .put(JSONObject().put("id", "f").put("title", "凭据").put("link", "https://user@example.com/f"))
                    .put(JSONObject().put("id", "g").put("title", "错误端口").put("link", "https://example.com:80/g")))
                .put("hasMore", true)
                .put("nextCursor", "next"),
            "feed1",
        )

        assertEquals(listOf("a", "c", "d"), page.items.map { it.id })
        assertTrue(page.hasMore)
        assertEquals("next", page.nextCursor)
        assertFalse(RssPlugin.normalizePage(JSONObject().put("hasMore", true), "feed1").hasMore)
        assertNull(RssPlugin.normalizeArticle(JSONObject().put("id", "x").put("title", "无链接"), "feed1"))
    }

}
