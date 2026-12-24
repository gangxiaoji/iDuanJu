package app.iduanju.core.tool

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecipeHttpRuntimeTest {
    @Test fun placeholderPatternEscapesBothBracesForAndroidIcuRegex() {
        // Android's ICU regex engine rejects an unescaped literal '}' (PatternSyntaxException),
        // which crashed ToolRecipeRuntimeAdapter class init on device while JVM tests passed.
        assertEquals("\\{([A-Za-z0-9_.-]+)\\}", RecipeHttpRuntime.PLACEHOLDER.pattern)
        val names = RecipeHttpRuntime.PLACEHOLDER.findAll("https://x/{id}/a/{user-name_1}").map { it.groupValues[1] }.toList()
        assertEquals(listOf("id", "user-name_1"), names)
    }

    @Test fun urlPolicyRejectsUserinfoAndSchemePortMismatchesButDoesNotBlockHosts() {
        for (bad in listOf(
            "http://user:pass@example.com/",
            "https://@example.com/",
            "https://example.com:80/",
            "http://example.com:443/",
            "file:///etc/passwd",
        )) {
            assertTrue("Expected rejection for $bad", runCatching { RecipeUrlPolicy.parse(bad) }.exceptionOrNull() is RecipeException)
        }
        for (allowed in listOf(
            "https://example.com/",
            "http://example.com/",
            "https://127.0.0.1/",
            "http://192.168.1.12/",
            "https://[::1]/",
            "http://localhost/",
            "https://service.local/",
        )) {
            assertEquals(allowed, RecipeUrlPolicy.parse(allowed).toString())
        }
    }

    @Test fun recipeResolvesInputsExecutesAndExtractsJsonWithinTimeoutBounds() {
        var received: RecipeHttpRequest? = null
        val recipe = JSONObject()
            .put("request", JSONObject()
                .put("method", "POST")
                .put("url", "https://api.example.com/items/{id}")
                .put("timeoutMs", 999_999)
                .put("body", JSONObject().put("\$json", JSONObject().put("query", JSONObject().put("\$value", "query")))))
            .put("extract", JSONObject().put("type", "jsonpath").put("rule", "$.data.name"))
        val result = RecipeHttpRuntime.execute(recipe, mapOf("id" to "a b", "query" to "测试"), RecipeHttpExecutor { request ->
            received = request
            RecipeHttpResponse(200, request.url, mapOf("content-type" to "application/json"), """{"data":{"name":"成功"}}""")
        })
        assertEquals("成功", result.value)
        assertEquals("https://api.example.com/items/a%20b", received?.url)
        assertEquals("POST", received?.method)
        assertTrue(received!!.timeoutMs in 1_000..RecipeHttpRequest.MAX_TIMEOUT_MS)
        assertFalse(received!!.body!!.isEmpty())
    }

    @Test fun boundedBodyAndResponseAndTimeoutAreEnforced() {
        val timeoutRecipe = JSONObject().put("request", JSONObject()
            .put("url", "https://api.example.com/")
            .put("timeoutMs", 1))
            .put("extract", JSONObject().put("type", "text"))
        var effectiveTimeout = 0L
        RecipeHttpRuntime.execute(timeoutRecipe, emptyMap(), RecipeHttpExecutor { request ->
            effectiveTimeout = request.timeoutMs
            RecipeHttpResponse(200, request.url, emptyMap(), "ok")
        })
        assertEquals(1_000L, effectiveTimeout)

        val oversizedResponse = runCatching {
            RecipeHttpRuntime.execute(timeoutRecipe, emptyMap(), RecipeHttpExecutor { request ->
                RecipeHttpResponse(200, request.url, emptyMap(), "x".repeat(RecipeHttpRequest.MAX_RESPONSE_BYTES + 1))
            })
        }.exceptionOrNull()
        assertTrue(oversizedResponse is RecipeException)
        assertEquals("E_LIMIT", (oversizedResponse as RecipeException).code)

        val oversizedRequest = JSONObject().put("request", JSONObject()
            .put("url", "https://api.example.com/")
            .put("body", JSONObject().put("\$text", "x".repeat(RecipeHttpRequest.MAX_REQUEST_BYTES + 1))))
        val requestError = runCatching {
            RecipeHttpRuntime.execute(oversizedRequest, emptyMap(), RecipeHttpExecutor { error("executor must not be called") })
        }.exceptionOrNull()
        assertTrue(requestError is RecipeException)
        assertEquals("E_LIMIT", (requestError as RecipeException).code)
    }

    @Test fun recipeRuntimeHasNoWebNativeOrSseExecutionPath() {
        val base = JSONObject().put("request", JSONObject().put("url", "https://api.example.com/"))
        val executor = RecipeHttpExecutor { error("unsupported recipes must not execute") }
        for (recipe in listOf(
            JSONObject(base.toString()).put("mode", "web"),
            JSONObject(base.toString()).put("mode", "native"),
            JSONObject(base.toString()).put("web", true),
            JSONObject(base.toString()).put("request", JSONObject().put("url", "https://api.example.com/").put("responseType", "sse")),
            JSONObject(base.toString()).put("request", JSONObject().put("url", "https://api.example.com/").put("stream", true)),
        )) {
            val error = runCatching { RecipeHttpRuntime.execute(recipe, emptyMap(), executor) }.exceptionOrNull()
            assertTrue(error is RecipeException)
            assertEquals("E_UNSUPPORTED", (error as RecipeException).code)
        }
    }

    @Test fun nonSuccessAndMissingExtractedValuesFailClearly() {
        val recipe = JSONObject().put("request", JSONObject().put("url", "https://api.example.com/"))
            .put("extract", JSONObject().put("type", "jsonpath").put("rule", "$.missing"))
        val missing = runCatching {
            RecipeHttpRuntime.execute(recipe, emptyMap(), RecipeHttpExecutor { request ->
                RecipeHttpResponse(200, request.url, emptyMap(), "{}")
            })
        }.exceptionOrNull()
        assertEquals("E_PARSE", (missing as RecipeException).code)
        val http = runCatching {
            RecipeHttpRuntime.execute(recipe, emptyMap(), RecipeHttpExecutor { request ->
                RecipeHttpResponse(503, request.url, emptyMap(), "busy")
            })
        }.exceptionOrNull()
        assertEquals("E_HTTP", (http as RecipeException).code)
    }
}
