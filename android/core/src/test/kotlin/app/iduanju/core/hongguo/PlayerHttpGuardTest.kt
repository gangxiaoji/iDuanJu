package app.iduanju.core.hongguo

import app.iduanju.core.util.NetGuard
import app.iduanju.core.util.LegacyNetGuard
import java.net.InetAddress
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.net.Proxy
import java.net.UnknownHostException
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest

class PlayerHttpGuardTest {
    @After fun resetGuardState() {
        NetGuard.resolverOverride = null
    }

    @Test fun playerClientUsesLegacyFakeIpAllowanceAndRechecksPrivateRebinding() {
        var readingLookups = 0
        NetGuard.resolverOverride = { host ->
            when (host) {
                "reading.snssdk.com" -> {
                    readingLookups++
                    if (readingLookups == 1) listOf("198.18.3.175") else listOf("10.0.0.9")
                }
                "private-redirect.example" -> listOf("192.168.1.8")
                "public.example" -> listOf("8.8.8.8")
                else -> listOf("8.8.8.8")
            }
        }

        val client = HGNet.newPlayerHttpClient(Proxy.NO_PROXY)
        assertTrue("same-protocol redirects remain compatible for the existing player callers", client.followRedirects)
        assertFalse("the player client must not follow HTTPS-to-HTTP downgrades", client.followSslRedirects)
        assertEquals(
            listOf("198.18.3.175"),
            client.dns.lookup("reading.snssdk.com").map { it.hostAddress.substringBefore('%') },
        )
        try {
            client.dns.lookup("reading.snssdk.com")
            throw AssertionError("the v1.0.22 private blocklist must reject a later private answer")
        } catch (_: UnknownHostException) { }
        assertEquals(2, readingLookups)

        assertEquals(listOf("8.8.8.8"), client.dns.lookup("public.example").map { it.hostAddress.substringBefore('%') })
        try {
            client.dns.lookup("private-redirect.example")
            throw AssertionError("a redirect target resolving to a private address must be rejected")
        } catch (_: UnknownHostException) { }
    }

    @Test fun playerRedirectToPrivateHostIsRejectedBeforeSecondSocketRequest() {
        val server = MockWebServer()
        server.start()
        try {
            val privateRedirect = "http://private-redirect.example:${server.port}/blocked"
            server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", privateRedirect))
            server.enqueue(MockResponse().setResponseCode(200).setBody("must not be reached"))
            NetGuard.resolverOverride = { host ->
                when (host) {
                    "public.example" -> listOf("8.8.8.8")
                    "private-redirect.example" -> listOf("192.168.1.8")
                    else -> error("unexpected host $host")
                }
            }

            val client = localSocketClient()
            assertDnsGuardRejects {
                client.newCall(Request.Builder().url("http://public.example:${server.port}/start").build())
                    .execute().use { it.body?.string(); Unit }
            }
            assertEquals(1, server.requestCount)
        } finally {
            server.shutdown()
        }
    }

    @Test fun sameHostRedirectRechecksDnsAndBlocksRebindingBeforeSecondSocketRequest() {
        val server = MockWebServer()
        server.start()
        try {
            val sameHostRedirect = "http://public.example:${server.port}/second"
            server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", sameHostRedirect))
            server.enqueue(MockResponse().setResponseCode(200).setBody("must not be reached"))
            var lookups = 0
            NetGuard.resolverOverride = { host ->
                assertEquals("public.example", host)
                lookups++
                if (lookups == 1) listOf("8.8.8.8") else listOf("10.0.0.9")
            }

            val client = localSocketClient()
            assertEquals("disable multiplexed pooled connections", listOf(Protocol.HTTP_1_1), client.protocols)
            assertDnsGuardRejects {
                client.newCall(Request.Builder().url("http://public.example:${server.port}/first").build())
                    .execute().use { it.body?.string(); Unit }
            }
            assertEquals(2, lookups)
            assertEquals(1, server.requestCount)
        } finally {
            server.shutdown()
        }
    }

    @Test fun separatePlayerCallsReResolveDnsBeforeOpeningSecondSocket() {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(MockResponse().setResponseCode(200).setBody("first response"))
            server.enqueue(MockResponse().setResponseCode(200).setBody("must not be reached"))
            var lookups = 0
            NetGuard.resolverOverride = { host ->
                assertEquals("public.example", host)
                lookups++
                if (lookups == 1) listOf("8.8.8.8") else listOf("10.0.0.9")
            }

            val client = localSocketClient()
            val url = "http://public.example:${server.port}/resource"
            client.newCall(Request.Builder().url(url).build()).execute().use { response ->
                assertEquals(200, response.code)
            }
            assertEquals("close", server.takeRequest().getHeader("Connection"))

            assertDnsGuardRejects {
                client.newCall(Request.Builder().url(url).build()).execute().use { it.body?.string(); Unit }
            }
            assertEquals(2, lookups)
            assertEquals("private rebinding must be rejected before the second socket request", 1, server.requestCount)
        } finally {
            server.shutdown()
        }
    }

    @Test fun sameHostRedirectKeepsLegacyFakeIpAllowedWithoutVpnState() {
        val server = MockWebServer()
        server.start()
        try {
            val sameHostRedirect = "http://reading.snssdk.com:${server.port}/second"
            var lookups = 0
            var responses = 0
            NetGuard.resolverOverride = { host ->
                assertEquals("reading.snssdk.com", host)
                lookups++
                listOf("198.18.3.175")
            }
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    responses++
                    return if (responses == 1) {
                        MockResponse().setResponseCode(302).addHeader("Location", sameHostRedirect)
                    } else {
                        MockResponse().setResponseCode(200).setBody("ok")
                    }
                }
            }

            val client = localSocketClient()
            client.newCall(Request.Builder().url("http://reading.snssdk.com:${server.port}/first").build()).execute().use { response ->
                assertEquals(200, response.code)
                assertEquals("ok", response.body?.string())
            }
            assertEquals("a fresh DNS lookup is pinned for each redirect hop", 2, lookups)
            assertEquals(2, server.requestCount)
        } finally {
            server.shutdown()
        }
    }

    private fun localSocketClient(): OkHttpClient {
        val guarded = LegacyNetGuard.guardedDns()
        val testDns = object : Dns {
            override fun lookup(host: String): List<InetAddress> {
                // The real guard checks each host and DNS result first; map accepted test answers to
                // MockWebServer only so the production OkHttp redirect/socket path can run locally.
                guarded.lookup(host)
                return listOf(InetAddress.getByAddress(host, byteArrayOf(127, 0, 0, 1)))
            }
        }
        return HGNet.newPlayerHttpClient(Proxy.NO_PROXY, testDns)
    }

    private fun assertDnsGuardRejects(block: () -> Unit) {
        val failure = runCatching(block).exceptionOrNull()
        assertNotNull("the guarded player request should fail closed", failure)
        assertTrue(
            "failure must be caused by a guarded DNS rejection",
            generateSequence(failure) { it.cause }.any { it is UnknownHostException },
        )
    }

    @Test fun liveReadingPreloadRouteUsesTheGuardedPlayerClient() {
        assumeTrue("run with -Plive=true to access the public preload endpoint", System.getProperty("idj.live") == "true")
        NetGuard.resolverOverride = null
        val client = HGNet.newPlayerHttpClient(Proxy.NO_PROXY)
        val request = Request.Builder()
            .url("https://reading.snssdk.com/novel/player/multi_video_model/preload/v1?drScene=preload&deviceLevel=4")
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            assertTrue("guarded player request should receive an HTTP response", response.code in 200..599)
            assertEquals("reading.snssdk.com", response.request.url.host)
        }
    }
}
