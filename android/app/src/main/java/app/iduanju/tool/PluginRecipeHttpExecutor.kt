package app.iduanju.tool

import app.iduanju.core.plugin.PluginException
import app.iduanju.core.plugin.PluginHost
import app.iduanju.core.tool.RecipeException
import app.iduanju.core.tool.RecipeHttpExecutor
import app.iduanju.core.tool.RecipeHttpRequest
import app.iduanju.core.tool.RecipeHttpResponse
import app.iduanju.core.tool.RecipeUrlPolicy
import app.iduanju.core.util.Base64Codec
import org.json.JSONObject

/** Recipe transport adapter. Network access is exclusively delegated to the plugin's existing PluginHost. */
class PluginRecipeHttpExecutor(private val host: PluginHost) : RecipeHttpExecutor {
    override fun execute(request: RecipeHttpRequest): RecipeHttpResponse {
        if (request.method !in ALLOWED_METHODS) throw RecipeException("E_PARSE", "Recipe HTTP 方法不支持")
        if ((request.body?.size ?: 0) > RecipeHttpRequest.MAX_REQUEST_BYTES) {
            throw RecipeException("E_LIMIT", "Recipe 请求体超过 2 MiB")
        }
        var url = RecipeUrlPolicy.parse(request.url)
        var method = request.method
        var body = request.body
        val headers = LinkedHashMap(request.headers)
        request.contentType?.let { headers["Content-Type"] = it }
        val timeoutMs = request.timeoutMs.coerceIn(1_000L, RecipeHttpRequest.MAX_TIMEOUT_MS)
        val deadline = System.nanoTime() + timeoutMs * 1_000_000L
        var redirects = 0

        host.beginCall()
        try {
            while (true) {
                val remainingMs = (deadline - System.nanoTime()) / 1_000_000L
                if (remainingMs <= 0) throw RecipeException("E_TIMEOUT", "Recipe 请求超时")
                val args = JSONObject()
                    .put("method", method)
                    .put("url", url.toString())
                    .put("headers", JSONObject(headers))
                    .put("timeout", minOf(remainingMs, RecipeHttpRequest.MAX_TIMEOUT_MS).toInt())
                    .put("maxResponseBytes", RecipeHttpRequest.MAX_RESPONSE_BYTES)
                    .put("responseType", "text")
                    // Each hop is sent back through PluginHost, which rechecks scheme, credentials and allowed ports.
                    .put("redirect", "manual")
                body?.let { args.put("body", Base64Codec.encode(it)).put("bodyType", "base64") }

                val raw = try {
                    host.handle("http.request", args.toString(), deadline)?.let(::JSONObject)
                        ?: throw RecipeException("E_NETWORK", "PluginHost 未返回响应")
                } catch (error: PluginException) {
                    throw RecipeException(error.code, error.message ?: error.friendly)
                }
                if (System.nanoTime() >= deadline) throw RecipeException("E_TIMEOUT", "Recipe 请求超时")
                val status = raw.optInt("status")
                val responseHeaders = raw.optJSONObject("headers")?.let { objectValue ->
                    objectValue.keys().asSequence().associateWith { objectValue.opt(it)?.toString().orEmpty() }
                }.orEmpty()
                val location = responseHeaders.entries.firstOrNull { it.key.equals("location", true) }?.value
                if (request.followRedirects && status in 300..399 && !location.isNullOrBlank()) {
                    if (redirects >= MAX_REDIRECTS) throw RecipeException("E_NETWORK", "Recipe 重定向次数过多")
                    val next = url.resolve(location) ?: throw RecipeException("E_URL", "Recipe 重定向 URL 无效")
                    val checked = RecipeUrlPolicy.parse(next.toString())
                    val dropsBody = status == 303 || ((status == 301 || status == 302) && method == "POST")
                    if (!sameOrigin(url, checked)) {
                        stripRedirectCredentialHeaders(headers)
                        if (body != null && !dropsBody) {
                            throw RecipeException("E_NETWORK", "Recipe 跨源重定向不能转发请求体")
                        }
                    }
                    if (dropsBody) {
                        method = "GET"
                        body = null
                        headers.keys.filter { it.equals("content-type", true) }.forEach(headers::remove)
                    }
                    url = checked
                    redirects++
                    continue
                }
                val responseBody = when (val value = raw.opt("body")) {
                    null, JSONObject.NULL -> ""
                    is String -> value
                    else -> value.toString()
                }
                if (responseBody.toByteArray(Charsets.UTF_8).size > RecipeHttpRequest.MAX_RESPONSE_BYTES) {
                    throw RecipeException("E_LIMIT", "Recipe 响应超过 2 MiB")
                }
                return RecipeHttpResponse(status, raw.optString("url").ifBlank { url.toString() }, responseHeaders, responseBody)
            }
        } finally {
            host.endCall()
        }
    }

    private fun sameOrigin(a: okhttp3.HttpUrl, b: okhttp3.HttpUrl) =
        a.scheme == b.scheme && a.host == b.host && a.port == b.port

    /** Mirrors PluginHost's existing cross-origin stripping markers without widening cookie scope. */
    private fun stripRedirectCredentialHeaders(headers: MutableMap<String, String>) {
        val markers = listOf("authorization", "auth", "cookie", "token", "secret", "credential", "apikey", "password", "signature", "session")
        headers.keys.filter { key ->
            val normalized = key.lowercase().filter(Char::isLetterOrDigit)
            markers.any(normalized::contains)
        }.forEach(headers::remove)
    }

    companion object {
        private const val MAX_REDIRECTS = 10
        private val ALLOWED_METHODS = setOf("GET", "POST", "PUT", "PATCH", "DELETE", "HEAD")
    }
}
