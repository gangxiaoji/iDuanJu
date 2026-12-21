package app.iduanju.core.tvbox

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.concurrent.TimeUnit

class TVBoxNetRedirectHeadersTest {
    @Test fun crossOriginRedirectStripsCredentialHeadersAndStillReachesTarget() {
        val server = MockWebServer()
        server.start()
        try {
            val source = server.url("/source").toString()
            // Same listener and port, different host origin: this also proves no destination filtering was added.
            val target = server.url("/target").toString().replace("localhost", "127.0.0.1")
            server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", target))
            server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))

            val headers = mapOf(
                "Authorization" to "Bearer private",
                "Cookie" to "session=private",
                "X-API-Key" to "api-private",
                "X-Session-ID" to "session-private",
                "X-Trace-Id" to "trace-123",
                "User-Agent" to "TVBox-redirect-test",
            )
            TVBoxNet().Scope(NetRules()).open(NetRequest(url = source, headers = headers)).use { response ->
                assertEquals(200, response.code)
                assertEquals("ok", response.body?.string())
            }

            val first = server.takeRequest(2, TimeUnit.SECONDS)
            val second = server.takeRequest(2, TimeUnit.SECONDS)
            assertNotNull(first)
            assertNotNull(second)
            assertEquals("Bearer private", first!!.getHeader("Authorization"))
            assertEquals("session=private", first.getHeader("Cookie"))
            assertEquals("/target", second!!.path)
            assertNull(second.getHeader("Authorization"))
            assertNull(second.getHeader("Cookie"))
            assertNull(second.getHeader("X-API-Key"))
            assertNull(second.getHeader("X-Session-ID"))
            assertEquals("trace-123", second.getHeader("X-Trace-Id"))
            assertEquals("TVBox-redirect-test", second.getHeader("User-Agent"))
        } finally {
            server.shutdown()
        }
    }

    @Test fun sameOriginRedirectRetainsAuthorizationAndCookieHeaders() {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "/target"))
            server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))
            val headers = mapOf(
                "Authorization" to "Bearer same-origin",
                "Cookie" to "session=same-origin",
                "X-Trace-Id" to "trace-same-origin",
            )

            TVBoxNet().Scope(NetRules()).open(NetRequest(url = server.url("/source").toString(), headers = headers)).use { response ->
                assertEquals(200, response.code)
                assertEquals("ok", response.body?.string())
            }

            val first = server.takeRequest(2, TimeUnit.SECONDS)
            val second = server.takeRequest(2, TimeUnit.SECONDS)
            assertNotNull(first)
            assertNotNull(second)
            assertEquals("Bearer same-origin", first!!.getHeader("Authorization"))
            assertEquals("session=same-origin", first.getHeader("Cookie"))
            assertEquals("Bearer same-origin", second!!.getHeader("Authorization"))
            assertEquals("session=same-origin", second.getHeader("Cookie"))
            assertEquals("trace-same-origin", second.getHeader("X-Trace-Id"))
        } finally {
            server.shutdown()
        }
    }
}
