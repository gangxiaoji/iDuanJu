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
            })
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

    @Test fun liveFixedSubscriptionCanBeCheckedThroughProductionClient() {
        assumeTrue("run with -Plive=true to access the real subscription endpoint", System.getProperty("idj.live") == "true")
        NetGuard.resolverOverride = null
        val downloaded = PluginStore.download(FIXED_SUBSCRIPTION_URL)
        val json = JSONObject(downloaded)
        assertTrue(json.has("plugins"))
        assertTrue(json.getJSONArray("plugins").length() > 0)
    }

    companion object {
        private const val FIXED_SUBSCRIPTION_URL = "https://bilibili-public-idj1.peppered-page.workers.dev/subscription.json"
    }
}
