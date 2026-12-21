package app.iduanju.core.tvbox

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.concurrent.TimeUnit

class TVBoxNetRedirectHeadersTest {
    @Test fun crossOrigin302RedirectStripsCredentialHeadersAndStillReachesTarget() =
        assertCrossOriginRedirectStripsCredentialHeadersAndStillReachesTarget(302)

    @Test fun crossOrigin307RedirectStripsCredentialHeadersAndStillReachesTarget() =
        assertCrossOriginRedirectStripsCredentialHeadersAndStillReachesTarget(307)

    @Test fun crossOrigin308RedirectStripsCredentialHeadersAndStillReachesTarget() =
        assertCrossOriginRedirectStripsCredentialHeadersAndStillReachesTarget(308)

    private fun assertCrossOriginRedirectStripsCredentialHeadersAndStillReachesTarget(code: Int) {
        val server = MockWebServer()
        server.start()
        try {
            val source = server.url("/source").toString()
            // Same listener and port, different host origin: no destination filtering should prevent this request.
            val target = server.url("/target").toString().replace("localhost", "127.0.0.1")
            val method = if (code == 307 || code == 308) "POST" else "GET"
            val payload = if (method == "POST") "request-body-$code" else null
            server.enqueue(MockResponse().setResponseCode(code).addHeader("Location", target))
            server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))

            val headers = mapOf(
                "Authorization" to "Bearer private",
                "Cookie" to "session=private",
                "X-API-Key" to "api-private",
                "X-Session-ID" to "session-private",
                "X-Trace-Id" to "trace-$code",
                "User-Agent" to "TVBox-redirect-test",
                "Content-Type" to "text/plain",
            )
            TVBoxNet().Scope(NetRules()).open(
                NetRequest(url = source, method = method, headers = headers, body = payload?.toByteArray()),
            ).use { response ->
                assertEquals(200, response.code)
                assertEquals("ok", response.body?.string())
            }

            val first = server.takeRequest(2, TimeUnit.SECONDS)
            val second = server.takeRequest(2, TimeUnit.SECONDS)
            assertNotNull(first)
            assertNotNull(second)
            assertEquals(method, first!!.method)
            assertEquals(method, second!!.method)
            assertEquals("Bearer private", first.getHeader("Authorization"))
            assertEquals("session=private", first.getHeader("Cookie"))
            assertEquals("/target", second.path)
            assertEquals("127.0.0.1:${server.port}", second.getHeader("Host"))
            assertNull(second.getHeader("Authorization"))
            assertNull(second.getHeader("Cookie"))
            assertNull(second.getHeader("X-API-Key"))
            assertNull(second.getHeader("X-Session-ID"))
            assertEquals("trace-$code", second.getHeader("X-Trace-Id"))
            assertEquals("TVBox-redirect-test", second.getHeader("User-Agent"))
            assertEquals("text/plain", second.getHeader("Content-Type"))
            if (payload != null) {
                assertEquals(payload, first.body.readUtf8())
                assertEquals(payload, second.body.readUtf8())
            }
        } finally {
            server.shutdown()
        }
    }

    @Test fun sameOriginRedirectRetainsCredentialHeaders() {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "/target"))
            server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))
            val headers = mapOf(
                "Authorization" to "Bearer same-origin",
                "Cookie" to "session=same-origin",
                "X-API-Key" to "api-same-origin",
                "X-Session-ID" to "session-same-origin",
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
            assertEquals("api-same-origin", second.getHeader("X-API-Key"))
            assertEquals("session-same-origin", second.getHeader("X-Session-ID"))
            assertEquals("trace-same-origin", second.getHeader("X-Trace-Id"))
        } finally {
            server.shutdown()
        }
    }
}
