package app.iduanju.tool

import app.iduanju.core.plugin.PluginHost
import app.iduanju.core.plugin.PluginManifest
import app.iduanju.core.tool.RecipeException
import app.iduanju.core.tool.RecipeHttpRequest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PluginRecipeHttpExecutorTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test fun everyRedirectHopIsSubmittedThroughPluginHost() {
        val requested = mutableListOf<String>()
        val host = host().apply {
            fixture = { _, url ->
                requested += url
                if (url == "https://api.example.com/start") {
                    Triple(302, mapOf("location" to "https://127.0.0.1/next"), ByteArray(0))
                } else {
                    Triple(200, mapOf("content-type" to "text/plain"), "ok".toByteArray())
                }
            }
        }
        val response = PluginRecipeHttpExecutor(host).execute(RecipeHttpRequest("GET", "https://api.example.com/start"))
        assertEquals(listOf("https://api.example.com/start", "https://127.0.0.1/next"), requested)
        assertEquals("ok", response.body)
        assertEquals("https://127.0.0.1/next", response.url)
    }

    @Test fun initialAndRedirectSchemePortMismatchesAreRejectedBeforeThatHop() {
        var requests = 0
        val host = host().apply {
            fixture = { _, url ->
                requests++
                Triple(302, mapOf("location" to "https://127.0.0.1:80/next"), ByteArray(0))
            }
        }
        val executor = PluginRecipeHttpExecutor(host)
        val redirected = runCatching {
            executor.execute(RecipeHttpRequest("GET", "https://api.example.com/start"))
        }.exceptionOrNull()
        assertTrue(redirected is RecipeException)
        assertEquals(1, requests)

        val initial = runCatching {
            executor.execute(RecipeHttpRequest("GET", "http://api.example.com:443/start"))
        }.exceptionOrNull()
        assertTrue(initial is RecipeException)
        assertEquals("Only the original valid URL reached PluginHost", 1, requests)
    }

    @Test fun crossOriginRedirectCannotReplayRequestBody() {
        for (status in listOf(307, 308, 301, 302)) {
            val requested = mutableListOf<String>()
            val host = host().apply {
                fixture = { _, url ->
                    requested += url
                    Triple(status, mapOf("location" to "https://other.example/next"), ByteArray(0))
                }
            }
            val error = runCatching {
                PluginRecipeHttpExecutor(host).execute(RecipeHttpRequest(
                    "PUT", "https://api.example.com/start", body = "token=secret".toByteArray(),
                ))
            }.exceptionOrNull()
            assertTrue("status=$status", error is RecipeException)
            assertEquals("status=$status", "E_NETWORK", (error as RecipeException).code)
            assertEquals("status=$status", listOf("https://api.example.com/start"), requested)
        }
    }

    @Test fun userinfoIsRejectedWithoutCallingPluginHost() {
        var requests = 0
        val host = host().apply { fixture = { _, _ -> requests++; Triple(200, emptyMap(), byteArrayOf()) } }
        val error = runCatching {
            PluginRecipeHttpExecutor(host).execute(RecipeHttpRequest("GET", "https://user:pass@example.com/"))
        }.exceptionOrNull()
        assertTrue(error is RecipeException)
        assertEquals(0, requests)
    }

    @Test fun responseBodyHasAnIndependentRecipeBound() {
        val host = host().apply {
            fixture = { _, _ -> Triple(200, emptyMap(), ByteArray(RecipeHttpRequest.MAX_RESPONSE_BYTES + 1) { 'x'.code.toByte() }) }
        }
        val error = runCatching {
            PluginRecipeHttpExecutor(host).execute(RecipeHttpRequest("GET", "https://api.example.com/"))
        }.exceptionOrNull()
        assertTrue(error is RecipeException)
        assertEquals("E_LIMIT", (error as RecipeException).code)
    }

    @Test fun overallRecipeDeadlineIncludesPluginHostRateLimitWait() {
        var requests = 0
        val host = host().apply { fixture = { _, _ -> requests++; Triple(200, emptyMap(), byteArrayOf()) } }
        repeat(PluginHost.PER_MINUTE) {
            host.beginCall()
            host.handle("http.request", JSONObject().put("url", "https://api.example.com/fill").toString())
        }

        val started = System.nanoTime()
        val error = runCatching {
            PluginRecipeHttpExecutor(host).execute(RecipeHttpRequest(
                "GET", "https://api.example.com/deadline", timeoutMs = 1_000L,
            ))
        }.exceptionOrNull()

        assertTrue(error is RecipeException)
        assertEquals("E_TIMEOUT", (error as RecipeException).code)
        assertEquals(PluginHost.PER_MINUTE, requests)
        assertTrue(System.nanoTime() - started < java.util.concurrent.TimeUnit.SECONDS.toNanos(1))
    }

    private fun host(): PluginHost {
        val manifest = PluginManifest.decode(JSONObject("""
            {
              "schema":1,"id":"com.example.recipe","name":"Recipe test","version":"1.0.0",
              "author":{"name":"test"},"type":"video","adult":false,"minAppVersion":"1.0",
              "entry":"main.js","permissions":{"http":["example.com"]},"capabilities":["detail","play"]
            }
        """))
        return PluginHost(manifest, temporaryFolder.newFolder())
    }
}
