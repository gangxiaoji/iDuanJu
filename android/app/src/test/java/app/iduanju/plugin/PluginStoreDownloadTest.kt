package app.iduanju.plugin

import app.iduanju.core.plugin.PluginException
import app.iduanju.core.util.NetGuard
import okhttp3.Dns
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
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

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

    @Test fun emptyDnsAndResolverFailureFollowV1022InsteadOfFailClosed() {
        val urls = listOf("empty-answer.download-test.example", "resolver-error.download-test.example")
        val body = "{}"
        for (host in urls) {
            var requests = 0
            NetGuard.resolverOverride = { requested ->
                assertEquals(host, requested)
                // Production DNS failures are converted to empty lists before NetGuard applies its old policy.
                emptyList()
            }
            val downloaded = PluginStore.download("https://$host/subscription.json", client { request ->
                requests++
                response(request, 200, body)
            }) { requestClient, request ->
                assertSame("the production downloader keeps ordinary OkHttp DNS", Dns.SYSTEM, requestClient.dns)
                assertFalse("redirects remain manually checked per hop", requestClient.followRedirects)
                assertEquals(host, request.url.host)
            }
            assertEquals(body, downloaded)
            assertEquals(1, requests)
        }
    }

    @Test fun mixedPublicPrivateAnswersRemainBlockedByTheOldAddressBlocklist() {
        NetGuard.resolverOverride = { host ->
            assertEquals("mixed.example.com", host)
            listOf("8.8.8.8", "10.1.2.3")
        }
        var requests = 0
        try {
            PluginStore.download("https://mixed.example.com/subscription?token=secret", client { request ->
                requests++
                response(request, 200, "{}")
            })
            throw AssertionError("a private DNS answer remains blocked")
        } catch (e: PluginException) {
            assertEquals("E_INSTALL", e.code)
            assertTrue(e.message.orEmpty().contains("解析到本机或内网"))
        }
        assertEquals(0, requests)
    }

    @Test fun fakeIpDownloadNeedsNoVpnGateOrDnsPinning() {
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

        var requestPrepared = false
        val downloaded = PluginStore.download(url, testClient) { requestClient, request ->
            requestPrepared = true
            assertSame(Dns.SYSTEM, requestClient.dns)
            assertEquals("fake-ip-test.example.com", request.url.host)
        }
        assertEquals(body, downloaded)
        assertTrue(requestPrepared)
        assertEquals(1, lookups)
        assertEquals(1, requests)
        assertFalse("v1.0.22 plugin guard does not block the benchmark range", NetGuard.isBlockedIP("198.18.3.175"))
    }

    @Test fun fakeIpIsAvailableAtTheProductionRequestBoundaryWithoutVpnState() {
        val url = "https://socket-time.fake-ip.example/subscription.json"
        var requestPrepared = false
        var networkRequests = 0
        NetGuard.resolverOverride = { listOf("198.18.3.175") }
        val testClient = client { request ->
            networkRequests++
            response(request, 200, "{}")
        }
        var requestedHosts = emptyList<String>()
        val downloaded = PluginStore.download(url, testClient) { requestClient, request ->
            requestPrepared = true
            assertSame("the exact request client keeps platform DNS", Dns.SYSTEM, requestClient.dns)
            requestedHosts = listOf(request.url.host)
        }

        assertEquals("{}", downloaded)
        assertTrue("production downloader should prepare the ordinary request", requestPrepared)
        assertEquals(listOf("socket-time.fake-ip.example"), requestedHosts)
        assertEquals(1, networkRequests)
    }

    @Test fun oldPrivateMixedAnswersAndPluginLiteralTargetsRemainBlocked() {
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
        var requested = emptyList<String>()
        assertEquals("{}", PluginStore.download("https://mixed-public-fake.example.com/subscription.json", client) { requestClient, request ->
            assertSame(Dns.SYSTEM, requestClient.dns)
            requested = listOf(request.url.host)
        })
        assertEquals(listOf("mixed-public-fake.example.com"), requested)
        assertEquals(1, requests)

        for (host in listOf("mixed-private-fake.example.com")) {
            try {
                PluginStore.download("https://$host/subscription.json", client)
                throw AssertionError("private answer mixed with Fake-IP for $host must be rejected")
            } catch (e: PluginException) {
                assertEquals("E_INSTALL", e.code)
                assertTrue(e.message.orEmpty().contains("解析到本机或内网"))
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
            assertEquals("E_INSTALL", e.code)
            assertTrue(e.message.orEmpty().contains("解析到本机或内网"))
            assertFalse(e.message.orEmpty().contains("/private/path"))
            assertFalse(e.message.orEmpty().contains("secret"))
        }
        assertEquals(listOf("bilibili-public-idj1.peppered-page.workers.dev"), requestedHosts)
    }

    @Test fun publicRelativeAndCrossHostRedirectsAreFetchedOneHopAtATime() {
        val requested = mutableListOf<String>()
        NetGuard.resolverOverride = { host -> when (host) {
            "bilibili-public-idj1.peppered-page.workers.dev" -> listOf("104.21.27.42", "172.67.168.228")
            "cdn.example.com" -> listOf("8.8.8.8")
            else -> error("unexpected host $host")
        } }
        val testClient = client { request ->
            requested += request.url.toString()
            when (request.url.host to request.url.encodedPath) {
                "bilibili-public-idj1.peppered-page.workers.dev" to "/subscription.json" ->
                    response(request, 302, headers = mapOf("Location" to "/releases/current.json"))
                "bilibili-public-idj1.peppered-page.workers.dev" to "/releases/current.json" ->
                    response(request, 307, headers = mapOf("Location" to "https://cdn.example.com/bilibili-public.idjplugin"))
                "cdn.example.com" to "/bilibili-public.idjplugin" -> response(request, 200, "{}")
                else -> error("unexpected request ${request.url}")
            }
        }

        val downloaded = PluginStore.download(FIXED_SUBSCRIPTION_URL, testClient) { requestClient, _ ->
            assertFalse("every redirect must be followed manually", requestClient.followRedirects)
            assertFalse("HTTPS redirects must be checked manually", requestClient.followSslRedirects)
        }

        assertEquals("{}", downloaded)
        assertEquals(
            listOf(
                FIXED_SUBSCRIPTION_URL,
                "https://bilibili-public-idj1.peppered-page.workers.dev/releases/current.json",
                "https://cdn.example.com/bilibili-public.idjplugin",
            ),
            requested,
        )
    }

    @Test fun httpsRedirectCannotDowngradeToHttp() {
        NetGuard.resolverOverride = { listOf("104.21.27.42") }
        var requests = 0
        try {
            PluginStore.download(FIXED_SUBSCRIPTION_URL, client { request ->
                requests++
                response(request, 302, headers = mapOf("Location" to "http://cdn.example.com/plugin.idjplugin"))
            })
            throw AssertionError("HTTPS-to-HTTP redirect must be rejected")
        } catch (e: PluginException) {
            assertEquals("E_INSTALL", e.code)
            assertTrue(e.message.orEmpty().contains("只支持无凭证的 HTTPS"))
        }
        assertEquals("downgrade target must never reach the downloader", 1, requests)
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
                val entry = (0 until json.getJSONArray("plugins").length())
                    .map { json.getJSONArray("plugins").getJSONObject(it) }
                    .single { it.optString("id") == "com.cue.bilibili" }
                assertEquals("0.1.15", entry.getString("version"))
                assertEquals("bilibili-public.idjplugin", entry.getString("manifest"))
                val bundleUrl = java.net.URI(source).resolve(entry.getString("manifest")).toString()
                val manifest = JSONObject(PluginStore.download(bundleUrl)).getJSONObject("manifest")
                assertEquals("com.cue.bilibili", manifest.getString("id"))
                assertEquals("0.1.15", manifest.getString("version"))
            }
        }
    }

    companion object {
        private const val FIXED_SUBSCRIPTION_URL = "https://bilibili-public-idj1.peppered-page.workers.dev/subscription.json"
    }
}
