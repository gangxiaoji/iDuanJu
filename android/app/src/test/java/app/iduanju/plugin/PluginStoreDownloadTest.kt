package app.iduanju.plugin

import app.iduanju.core.plugin.PluginException
import app.iduanju.core.util.NetGuard
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.net.UnknownHostException

class PluginStoreDownloadTest {
    @After fun resetGuardState() {
        NetGuard.resolverOverride = null
        PluginStore.allowInsecureURLs = false
    }

    private fun client(respond: (okhttp3.Request) -> Response): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(Interceptor { chain -> respond(chain.request()) })
        .build()

    private fun response(request: okhttp3.Request, code: Int, body: String = "", headers: Map<String, String> = emptyMap()): Response {
        val builder = Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code in 200..299) "OK" else "Redirect")
            .body(body.toResponseBody("application/json".toMediaType()))
        headers.forEach { (name, value) -> builder.header(name, value) }
        return builder.build()
    }

    @Test fun realFixedWorkerUrlUsesProductionDownloadPathWithPublicAnswers() {
        val seen = mutableListOf<String>()
        NetGuard.resolverOverride = { host ->
            assertEquals("bilibili-public-idj1.peppered-page.workers.dev", host)
            listOf("104.21.27.42", "172.67.168.228", "2606:4700:3033::ac43:a8e4", "2606:4700:3036::6815:1b2a")
        }
        val body = """{"plugins":[{"id":"com.cue.bilibili","version":"0.1.15"}]}"""
        val downloaded = PluginStore.download(FIXED_SUBSCRIPTION_URL, client { request ->
            seen += request.url.toString()
            response(request, 200, body)
        })
        assertEquals(listOf(FIXED_SUBSCRIPTION_URL), seen)
        assertEquals("0.1.15", JSONObject(downloaded).getJSONArray("plugins").getJSONObject(0).getString("version"))
    }

    @Test fun lookupFailureIsDistinctFailClosedAndDoesNotLeakPathOrQuery() {
        var requests = 0
        NetGuard.resolverOverride = { throw UnknownHostException("resolver secret") }
        try {
            PluginStore.download("https://api.bilibili.com/private/path?token=secret-token", client { request ->
                requests++
                response(request, 200, "{}")
            })
            throw AssertionError("DNS failure must stop the request")
        } catch (e: PluginException) {
            assertEquals("E_NETWORK", e.code)
            assertTrue(e.message.orEmpty().contains("DNS 解析失败"))
            assertTrue(e.message.orEmpty().contains("api.bilibili.com"))
            assertFalse(e.message.orEmpty().contains("private/path"))
            assertFalse(e.message.orEmpty().contains("secret-token"))
            assertFalse(e.message.orEmpty().contains("resolver secret"))
        }
        assertEquals(0, requests)
    }

    @Test fun emptyDnsAnswerAndMixedPublicPrivateAnswersRemainBlocked() {
        NetGuard.resolverOverride = { host ->
            when (host) {
                "empty.example.com" -> emptyList()
                "mixed.example.com" -> listOf("8.8.8.8", "10.1.2.3")
                else -> listOf("8.8.8.8")
            }
        }
        for ((host, code, diagnostic) in listOf(
            Triple("empty.example.com", "E_NETWORK", "DNS 返回空结果"),
            Triple("mixed.example.com", "E_PERMISSION", "DNS 混合返回"),
        )) {
            var requests = 0
            try {
                PluginStore.download("https://$host/subscription?token=secret", client { request ->
                    requests++
                    response(request, 200, "{}")
                })
                throw AssertionError("$host must be rejected")
            } catch (e: PluginException) {
                assertEquals(code, e.code)
                assertTrue(e.message.orEmpty().contains(diagnostic))
                assertFalse(e.message.orEmpty().contains("/subscription"))
                assertFalse(e.message.orEmpty().contains("secret"))
            }
            assertEquals(0, requests)
        }
    }

    @Test fun legacyFakeIpDownloadNeedsNoVpnGateAndEachRequestPinsItsDnsAnswer() {
        val url = "https://fake-ip-test.example.com/subscription.json"
        var lookups = 0
        var requests = 0
        NetGuard.resolverOverride = { host ->
            assertEquals("fake-ip-test.example.com", host)
            lookups++
            when (lookups) {
                1 -> listOf("198.18.3.175")
                2 -> listOf("198.18.3.175", "8.8.8.8")
                else -> listOf("10.0.0.9")
            }
        }
        val body = """{"plugins":[]}"""
        val testClient = client { request ->
            requests++
            response(request, 200, body)
        }

        var firstPin = emptyList<String>()
        val downloaded = PluginStore.download(url, testClient) { requestClient, request ->
            firstPin = requestClient.dns.lookup(request.url.host).map { it.hostAddress?.substringBefore('%').orEmpty() }
        }
        assertEquals(body, downloaded)
        assertEquals(listOf("198.18.3.175"), firstPin)
        assertEquals(1, lookups)
        assertEquals(1, requests)
        assertFalse("v1.0.22 plugin guard does not block the benchmark range", app.iduanju.core.util.LegacyNetGuard.isBlockedIP("198.18.3.175"))

        var secondPin = emptyList<String>()
        assertEquals(body, PluginStore.download(url, testClient) { requestClient, request ->
            secondPin = requestClient.dns.lookup(request.url.host).map { it.hostAddress?.substringBefore('%').orEmpty() }
        })
        assertEquals(listOf("198.18.3.175", "8.8.8.8"), secondPin)
        assertEquals(2, lookups)
        assertEquals(2, requests)

        try {
            PluginStore.download(url, testClient)
            throw AssertionError("a private rebinding remains blocked by the v1.0.22 address policy")
        } catch (e: PluginException) {
            assertEquals("E_PERMISSION", e.code)
            assertTrue(e.message.orEmpty().contains("10.0.0.9"))
        }
        assertEquals(3, lookups)
        assertEquals("private rebinding must not reach the downloader", 2, requests)
    }

    @Test fun pinnedFakeIpIsAvailableAtTheProductionRequestBoundaryWithoutVpnState() {
        val url = "https://socket-time.fake-ip.example/subscription.json"
        var requestPrepared = false
        var networkRequests = 0
        NetGuard.resolverOverride = { listOf("198.18.3.175") }
        val testClient = client { request ->
            networkRequests++
            response(request, 200, "{}")
        }
        var pinned = emptyList<String>()
        val downloaded = PluginStore.download(url, testClient) { requestClient, request ->
            requestPrepared = true
            pinned = requestClient.dns.lookup(request.url.host).map { it.hostAddress?.substringBefore('%').orEmpty() }
        }

        assertEquals("{}", downloaded)
        assertTrue("production downloader should construct the pinned request", requestPrepared)
        assertEquals(listOf("198.18.3.175"), pinned)
        assertEquals(1, networkRequests)
    }

    @Test fun legacyPrivateMixedAnswersAndPluginLiteralTargetsRemainBlocked() {
        NetGuard.resolverOverride = { host -> when (host) {
            "mixed-public-fake.example.com" -> listOf("198.18.3.175", "8.8.8.8")
            "mixed-private-fake.example.com" -> listOf("198.18.3.175", "192.168.1.4")
            else -> listOf("8.8.8.8")
        } }
        var requests = 0
        val client = client { request ->
            requests++
            response(request, 200, "{}")
        }
        var pinned = emptyList<String>()
        assertEquals("{}", PluginStore.download("https://mixed-public-fake.example.com/subscription.json", client) { requestClient, request ->
            pinned = requestClient.dns.lookup(request.url.host).map { it.hostAddress?.substringBefore('%').orEmpty() }
        })
        assertEquals(listOf("198.18.3.175", "8.8.8.8"), pinned)
        assertEquals(1, requests)

        for ((host, phrase) in listOf(
            "mixed-private-fake.example.com" to "192.168.1.4",
        )) {
            try {
                PluginStore.download("https://$host/subscription.json", client)
                throw AssertionError("private answer mixed with Fake-IP for $host must be rejected")
            } catch (e: PluginException) {
                assertEquals("E_PERMISSION", e.code)
                assertTrue(e.message.orEmpty().contains(phrase))
            }
        }
        try {
            PluginStore.download("https://198.18.3.175/subscription.json", client)
            throw AssertionError("literal Fake-IP URL must remain prohibited")
        } catch (e: PluginException) {
            assertEquals("E_INSTALL", e.code)
        }
        assertEquals("literal URL must not reach the downloader", 1, requests)
    }

    @Test fun redirectIsRevalidatedAndPrivateSecondHopNeverReachesClient() {
        val requestedHosts = mutableListOf<String>()
        NetGuard.resolverOverride = { host -> when (host) {
            "bilibili-public-idj1.peppered-page.workers.dev" -> listOf("104.21.27.42", "172.67.168.228")
            "private.example.com" -> listOf("192.168.1.7")
            else -> listOf("8.8.8.8")
        } }
        try {
            PluginStore.download(FIXED_SUBSCRIPTION_URL, client { request ->
                requestedHosts += request.url.host
                response(request, 302, headers = mapOf("Location" to "https://private.example.com/private/path?token=secret"))
            }) { requestClient, request ->
                assertFalse("implicit redirects must be disabled so every hop is revalidated", requestClient.followRedirects)
                assertEquals("bilibili-public-idj1.peppered-page.workers.dev", request.url.host)
            }
            throw AssertionError("private redirect destination must be rejected")
        } catch (e: PluginException) {
            assertEquals("E_PERMISSION", e.code)
            assertTrue(e.message.orEmpty().contains("第 2 跳"))
            assertTrue(e.message.orEmpty().contains("private.example.com"))
            assertTrue(e.message.orEmpty().contains("DNS 返回非公网地址"))
            assertFalse(e.message.orEmpty().contains("/private/path"))
            assertFalse(e.message.orEmpty().contains("secret"))
        }
        assertEquals(listOf("bilibili-public-idj1.peppered-page.workers.dev"), requestedHosts)
    }

    @Test fun livePublicPluginFeedsUseProductionDownloaderAndKeepFixedWorkerVersion() {
        assumeTrue("run with -Plive=true to access public plugin feeds", System.getProperty("idj.live") == "true")
        NetGuard.resolverOverride = null
        val sources = listOf(
            "https://my-name-is-alan.github.io/idj-plugins/subscription.json",
            FIXED_SUBSCRIPTION_URL,
        )
        for (source in sources) {
            val json = JSONObject(PluginStore.download(source))
            assertTrue("$source must be an idj1 plugin subscription", json.has("plugins"))
            assertTrue("$source must contain plugins", json.getJSONArray("plugins").length() > 0)
            if (source == FIXED_SUBSCRIPTION_URL) {
                val versions = (0 until json.getJSONArray("plugins").length()).mapNotNull {
                    json.getJSONArray("plugins").getJSONObject(it).optString("version").takeIf(String::isNotBlank)
                }
                assertTrue("fixed Worker must remain at plugin version 0.1.15", "0.1.15" in versions)
            }
        }
    }

    companion object {
        private const val FIXED_SUBSCRIPTION_URL = "https://bilibili-public-idj1.peppered-page.workers.dev/subscription.json"
    }
}
