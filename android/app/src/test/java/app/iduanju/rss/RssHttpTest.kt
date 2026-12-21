package app.iduanju.rss

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException

class RssHttpTest {
    @Test fun `standard HTTP and HTTPS ports are accepted for any host`() {
        assertEquals("http://localhost/feed", RssHttp.checked("http://localhost/feed".toHttpUrlOrNull()).toString())
        assertEquals("http://printer.local/rss", RssHttp.checked("http://printer.local/rss".toHttpUrlOrNull()).toString())
        assertEquals("https://127.0.0.1/feed", RssHttp.checked("https://127.0.0.1/feed".toHttpUrlOrNull()).toString())
    }

    @Test fun `non HTTP scheme userinfo and mismatched ports are rejected`() {
        assertThrows(IOException::class.java) { RssHttp.checked("ftp://example.com/feed".toHttpUrlOrNull()) }
        assertThrows(IOException::class.java) { RssHttp.checked("https://user:pass@example.com/feed".toHttpUrlOrNull()) }
        assertThrows(IOException::class.java) { RssHttp.checked("http://example.com:443/feed".toHttpUrlOrNull()) }
        assertThrows(IOException::class.java) { RssHttp.checked("https://example.com:80/feed".toHttpUrlOrNull()) }
    }

    @Test fun `redirects are revalidated and HTTPS cannot downgrade`() {
        val https = RssHttp.checked("https://example.com/feed".toHttpUrlOrNull())
        val http = RssHttp.checked("http://example.com/feed".toHttpUrlOrNull())
        assertEquals("https://other.local/rss", RssHttp.checkedRedirect(https, "https://other.local/rss").toString())
        assertEquals("https://example.com/rss", RssHttp.checkedRedirect(http, "https://example.com/rss").toString())
        assertThrows(IOException::class.java) { RssHttp.checkedRedirect(https, "http://other.local/rss") }
        assertThrows(IOException::class.java) { RssHttp.checkedRedirect(http, "http://other.local:443/rss") }
    }

    @Test fun `capped read stops at requested bound plus one`() {
        val input = ByteArrayInputStream(ByteArray(32) { it.toByte() })
        val bytes = RssHttp.run { input.readCapped(9) }
        assertEquals(9, bytes.size)
        assertEquals(8, bytes.last().toInt())
    }
}
