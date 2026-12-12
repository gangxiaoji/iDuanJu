package app.iduanju.plugin

import app.iduanju.core.plugin.PluginException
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
    @After fun resetGuardState() { PluginStore.allowInsecureURLs = false }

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
        val body = """{"plugins":[{"id":"com.cue.bilibili","version":"0.1.15"}]}"""
        val downloaded = PluginStore.download(FIXED_SUBSCRIPTION_URL, client { request ->
            seen += request.url.toString()
            response(request, 200, body)
        })
        assertEquals(listOf(FIXED_SUBSCRIPTION_URL), seen)
        assertEquals("0.1.15", JSONObject(downloaded).getJSONArray("plugins").getJSONObject(0).getString("version"))
    }

    @Test fun unresolvedDestinationHostDoesNotTriggerAnAddressPolicyPrecheck() {
        val urls = listOf("empty-answer.download-test.example", "resolver-error.download-test.example")
        val body = "{}"
        for (host in urls) {
            var requests = 0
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

    @Test fun arbitraryHostsAndIpLiteralsReachTheDownloadClient() {
        var requests = 0
        val body = "{}"
        for (url in listOf(
            "https://mixed.example.com/subscription?token=secret",
            "https://192.168.1.12:443/subscription.json",
            "https://[::1]/subscription.json",
        )) {
            assertEquals(body, PluginStore.download(url, client { request ->
                requests++
                response(request, 200, body)
            }))
        }
        assertEquals(3, requests)
    }

    @Test fun fakeIpDownloadNeedsNoVpnGateOrDnsPinning() {
        val url = "https://fake-ip-test.example.com/subscription.json"
        var requests = 0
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
        assertEquals(1, requests)
    }

    @Test fun fakeIpIsAvailableAtTheProductionRequestBoundaryWithoutVpnState() {
        val url = "https://socket-time.fake-ip.example/subscription.json"
        var requestPrepared = false
        var networkRequests = 0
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

    @Test fun privateAndLiteralTargetsAreNotHostCategoryBlocks() {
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

        assertEquals("{}", PluginStore.download("https://mixed-private-fake.example.com/subscription.json", client) { requestClient, request ->
            assertSame(Dns.SYSTEM, requestClient.dns)
            requested = listOf(request.url.host)
        })
        assertEquals(listOf("mixed-private-fake.example.com"), requested)
        assertEquals("{}", PluginStore.download("https://198.18.3.175/subscription.json", client))
        assertEquals("{}", PluginStore.download("https://192.168.1.4/subscription.json", client))
        assertEquals("literal and privately resolved hosts reach the downloader", 4, requests)
    }

    @Test fun redirectIsRevalidatedAndPrivateSecondHopReachesClient() {
        val requestedHosts = mutableListOf<String>()
        val downloaded = PluginStore.download(FIXED_SUBSCRIPTION_URL, client { request ->
                requestedHosts += request.url.host
                if (request.url.host == "private.example.com") response(request, 200, "{}")
                else response(request, 302, headers = mapOf("Location" to "https://private.example.com/private/path?token=secret"))
            }) { requestClient, request ->
                assertFalse("implicit redirects must be disabled so every hop is revalidated", requestClient.followRedirects)
                assertTrue(request.url.host in setOf("bilibili-public-idj1.peppered-page.workers.dev", "private.example.com"))
            }
        assertEquals("{}", downloaded)
        assertEquals(listOf("bilibili-public-idj1.peppered-page.workers.dev", "private.example.com"), requestedHosts)
    }

    @Test fun publicRelativeAndCrossHostRedirectsAreFetchedOneHopAtATime() {
        val requested = mutableListOf<String>()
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
        var requests = 0
        try {
            PluginStore.download(FIXED_SUBSCRIPTION_URL, client { request ->
                requests++
                response(request, 302, headers = mapOf("Location" to "http://cdn.example.com/plugin.idjplugin"))
            })
            throw AssertionError("HTTPS-to-HTTP redirect must be rejected")
        } catch (e: PluginException) {
            assertEquals("E_INSTALL", e.code)
            assertTrue(e.message.orEmpty().contains("只支持无凭证的 HTTPS 地址和443端口"))
        }
        assertEquals("downgrade target must never reach the downloader", 1, requests)
    }

    @Test fun httpsCredentialsPortAndRedirectCapRulesRemainEnforced() {
        for (url in listOf(
            "http://downloads.example.com/plugin.idjplugin",
            "https://user:pass@downloads.example.com/plugin.idjplugin",
            "https://downloads.example.com:8443/plugin.idjplugin",
        )) {
            try {
                PluginStore.download(url, client { request -> response(request, 200, "{}") })
                throw AssertionError("URL constraints must remain enforced: $url")
            } catch (e: PluginException) {
                assertEquals("E_INSTALL", e.code)
                assertTrue(e.message.orEmpty().contains("只支持无凭证的 HTTPS 地址和443端口"))
            }
        }

        var requests = 0
        try {
            PluginStore.download("https://start.example.com/subscription.json", client { request ->
                requests++
                response(request, 302, headers = mapOf("Location" to "/next-$requests"))
            })
            throw AssertionError("redirect cap must remain enforced")
        } catch (e: PluginException) {
            assertEquals("E_INSTALL", e.code)
            assertTrue(e.message.orEmpty().contains("跳转过多"))
        }
        assertEquals("initial request and five followed redirect hops", 6, requests)
    }

    @Test fun livePublicPluginFeedsUseProductionDownloaderAndKeepFixedWorkerVersion() {
        assumeTrue("run with -Plive=true to access public plugin feeds", System.getProperty("idj.live") == "true")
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
