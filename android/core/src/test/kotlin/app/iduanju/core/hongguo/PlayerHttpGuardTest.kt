package app.iduanju.core.hongguo

import app.iduanju.core.util.NetGuard
import java.net.Proxy
import okhttp3.Dns
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerHttpGuardTest {
    @After fun resetDnsFixture() {
        NetGuard.resolverOverride = null
    }

    @Test fun playerClientKeepsV1022DefaultDnsRedirectAndProtocolBehavior() {
        val client = HGNet.newPlayerHttpClient(Proxy.NO_PROXY)
        assertSame("v1.0.22 uses the platform resolver, not per-hop DNS pinning", Dns.SYSTEM, client.dns)
        assertTrue("same-scheme redirects remain enabled", client.followRedirects)
        assertTrue("HTTPS-to-HTTP redirects keep the v1.0.22 OkHttp default", client.followSslRedirects)
        assertFalse("the client must not force HTTP/1.1 only", client.protocols == listOf(Protocol.HTTP_1_1))
    }

    @Test fun playerClientFollowsOrdinaryRedirectsWithoutConnectionClosePolicy() {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "/second"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))
        server.start()
        try {
            val client = HGNet.newPlayerHttpClient(Proxy.NO_PROXY)
            client.newCall(Request.Builder().url(server.url("/first")).build()).execute().use { response ->
                assertEquals(200, response.code)
                assertEquals("ok", response.body?.string())
            }
            assertEquals(2, server.requestCount)
            val first = server.takeRequest()
            val second = server.takeRequest()
            assertFalse("the client must not inject Connection: close", first.getHeader("Connection")?.equals("close", true) == true)
            assertEquals("/second", second.path)
        } finally {
            server.shutdown()
        }
    }
}
