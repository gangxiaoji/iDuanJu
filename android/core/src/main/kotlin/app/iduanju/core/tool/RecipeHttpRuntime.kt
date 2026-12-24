package app.iduanju.core.tool

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.net.URLEncoder

/** A bounded HTTP operation; execution is supplied by the platform adapter. */
data class RecipeHttpRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val body: ByteArray? = null,
    val contentType: String? = null,
    val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    val followRedirects: Boolean = true,
) {
    companion object {
        const val DEFAULT_TIMEOUT_MS = 20_000L
        const val MAX_TIMEOUT_MS = 30_000L
        const val MAX_REQUEST_BYTES = 2 * 1024 * 1024
        const val MAX_RESPONSE_BYTES = 2 * 1024 * 1024
    }
}

data class RecipeHttpResponse(
    val status: Int,
    val url: String,
    val headers: Map<String, String>,
    val body: String,
)

fun interface RecipeHttpExecutor {
    fun execute(request: RecipeHttpRequest): RecipeHttpResponse
}

data class RecipeResult(
    val value: Any?,
    val status: Int,
    val url: String,
    val headers: Map<String, String>,
)

/** URL checks deliberately constrain only scheme, userinfo, and standard scheme-matched ports. */
object RecipeUrlPolicy {
    fun parse(raw: String): HttpUrl {
        val authority = raw.trim().substringAfter("://", "").takeWhile { it !in "/?#" }
        if ('@' in authority) throw RecipeException("E_URL", "Recipe URL 不允许携带用户凭证")
        val url = raw.toHttpUrlOrNull() ?: throw RecipeException("E_URL", "Recipe URL 无效")
        if (url.scheme != "http" && url.scheme != "https") {
            throw RecipeException("E_URL", "Recipe 只允许 HTTP/HTTPS")
        }
        if (url.username.isNotEmpty() || url.password.isNotEmpty()) {
            throw RecipeException("E_URL", "Recipe URL 不允许携带用户凭证")
        }
        val expected = if (url.scheme == "https") 443 else 80
        if (url.port != expected) {
            throw RecipeException("E_URL", "Recipe URL 端口必须与协议匹配（${url.scheme}:$expected）")
        }
        return url
    }
}

class RecipeException(val code: String, message: String) : Exception(message)

/** Executes only declarative HTTP recipes. No WebView, native callback, stream, or SSE path exists here. */
object RecipeHttpRuntime {
    fun execute(
        recipe: JSONObject,
        values: Map<String, Any?>,
        executor: RecipeHttpExecutor,
        state: Map<String, Any?> = emptyMap(),
        settings: Map<String, Any?> = emptyMap(),
        env: Map<String, Any?> = emptyMap(),
    ): RecipeResult {
        if (recipe.has("mode") && !recipe.optString("mode").equals("recipe", true)) {
            throw RecipeException("E_UNSUPPORTED", "仅支持 Recipe 模式")
        }
        if (recipe.optBoolean("web") || recipe.has("native") || recipe.has("action")) {
            throw RecipeException("E_UNSUPPORTED", "不支持 Web 或 Native 工具")
        }
        val rawRequest = recipe.optJSONObject("request") ?: throw RecipeException("E_PARSE", "Recipe 缺少 request")
        if (rawRequest.optBoolean("stream") || rawRequest.optBoolean("sse") ||
            rawRequest.optString("responseType").lowercase() in setOf("sse", "event-stream", "stream")) {
            throw RecipeException("E_UNSUPPORTED", "不支持 SSE 或流式响应")
        }

        val request = buildRequest(rawRequest, values, state, settings, env)
        val response = try {
            executor.execute(request)
        } catch (error: RecipeException) {
            throw error
        } catch (error: Exception) {
            throw RecipeException("E_NETWORK", error.message ?: "Recipe 请求失败")
        }
        val size = response.body.toByteArray(Charsets.UTF_8).size
        if (size > RecipeHttpRequest.MAX_RESPONSE_BYTES) {
            throw RecipeException("E_LIMIT", "Recipe 响应超过 2 MiB")
        }
        if (response.status !in 200..299) throw RecipeException("E_HTTP", "HTTP ${response.status}")
        val extract = recipe.optJSONObject("extract") ?: JSONObject().put("type", "text")
        val value = extract(extract, response.body, response.url)
        if (value == null || value == JSONObject.NULL || value == "" || (value is JSONArray && value.length() == 0)) {
            throw RecipeException("E_PARSE", "Recipe 提取结果为空")
        }
        return RecipeResult(value, response.status, response.url, response.headers)
    }

    private fun buildRequest(
        source: JSONObject,
        values: Map<String, Any?>,
        state: Map<String, Any?>,
        settings: Map<String, Any?>,
        env: Map<String, Any?>,
    ): RecipeHttpRequest {
        val method = source.optString("method", "GET").uppercase()
        if (method !in ALLOWED_METHODS) throw RecipeException("E_PARSE", "Recipe HTTP 方法不支持")
        val urlRaw = substitute(source.optString("url"), values + state)
        var url = RecipeUrlPolicy.parse(urlRaw)
        source.optJSONObject("query")?.let { query ->
            val builder = url.newBuilder()
            query.keys().asSequence().take(MAX_HEADERS).forEach { key ->
                builder.addQueryParameter(key.take(200), query.opt(key)?.toString().orEmpty().take(4000))
            }
            url = builder.build()
        }
        val headers = LinkedHashMap<String, String>()
        source.optJSONObject("headers")?.let { input ->
            input.keys().asSequence().take(MAX_HEADERS).forEach { key ->
                val value = input.opt(key)?.toString().orEmpty()
                if (key.isNotBlank() && !key.contains(Regex("[\\r\\n:]")) && !value.contains(Regex("[\\r\\n]"))) {
                    headers[key.take(200)] = resolve(value, values, state, settings, env).toString().take(4000)
                }
            }
        }
        var inferredContentType: String? = null
        val body = source.opt("body")?.takeUnless { it == JSONObject.NULL }?.let {
            val resolved = resolve(it, values, state, settings, env)
            val spec = resolved as? JSONObject
            when {
                spec?.has("$" + "json") == true -> {
                    inferredContentType = "application/json; charset=utf-8"
                    jsonBytes(spec.opt("$" + "json"))
                }
                spec?.has("$" + "form") == true -> {
                    inferredContentType = "application/x-www-form-urlencoded; charset=utf-8"
                    val form = spec.optJSONObject("$" + "form") ?: JSONObject()
                    form.keys().asSequence().take(200).joinToString("&") { key ->
                        encode(key) + "=" + encode(form.opt(key)?.toString().orEmpty())
                    }.toByteArray(Charsets.UTF_8)
                }
                spec?.has("$" + "text") == true -> {
                    inferredContentType = "text/plain; charset=utf-8"
                    spec.opt("$" + "text")?.toString()?.toByteArray(Charsets.UTF_8)
                }
                else -> {
                    inferredContentType = "application/json; charset=utf-8"
                    jsonBytes(resolved)
                }
            }
        }
        if ((body?.size ?: 0) > RecipeHttpRequest.MAX_REQUEST_BYTES) {
            throw RecipeException("E_LIMIT", "Recipe 请求体超过 2 MiB")
        }
        val contentType = source.optString("contentType").takeIf { it.isNotBlank() }
            ?: inferredContentType
        val timeout = source.optLong("timeoutMs", RecipeHttpRequest.DEFAULT_TIMEOUT_MS)
            .coerceIn(1_000L, RecipeHttpRequest.MAX_TIMEOUT_MS)
        return RecipeHttpRequest(
            method = method,
            url = url.toString(),
            headers = headers,
            body = body,
            contentType = contentType,
            timeoutMs = timeout,
            followRedirects = source.optBoolean("followRedirects", true),
        )
    }

    private fun resolve(value: Any?, values: Map<String, Any?>, state: Map<String, Any?>, settings: Map<String, Any?>, env: Map<String, Any?>): Any? = when (value) {
        is JSONObject -> {
            val keys = value.keys().asSequence().toList()
            if (keys.size == 1 && keys.single() in setOf("$" + "value", "$" + "state", "$" + "settings", "$" + "env")) {
                val key = keys.single()
                val name = value.optString(key)
                when (key) {
                    "$" + "value" -> values[name]
                    "$" + "state" -> state[name]
                    "$" + "settings" -> settings[name]
                    else -> env[name]
                }
            } else JSONObject().also { output -> value.keys().forEach { key -> output.put(key, resolve(value.opt(key), values, state, settings, env)) } }
        }
        is JSONArray -> JSONArray((0 until value.length()).map { resolve(value.opt(it), values, state, settings, env) })
        else -> value
    }

    private fun substitute(raw: String, values: Map<String, Any?>): String {
        var result = raw.trim()
        PLACEHOLDER.findAll(raw).forEach { match ->
            val value = values[match.groupValues[1]]?.toString().orEmpty()
            result = result.replace(match.value, encode(value))
        }
        return result
    }

    private fun extract(rule: JSONObject, body: String, baseUrl: String): Any? = when (rule.optString("type", "text").lowercase()) {
        "text" -> body
        "json", "jsonpath" -> {
            val root = try { JSONTokener(body).nextValue() } catch (_: Exception) {
                throw RecipeException("E_PARSE", "Recipe 响应不是合法 JSON")
            }
            jsonPath(root, rule.optString("rule", "$"))
        }
        "regex" -> {
            val regex = try { Regex(rule.optString("rule")) } catch (_: Exception) {
                throw RecipeException("E_PARSE", "Recipe 正则无效")
            }
            val match = regex.find(body.take(MAX_EXTRACT_CHARS)) ?: return null
            match.groupValues.getOrNull(rule.optInt("group", 1))
                ?: throw RecipeException("E_PARSE", "Recipe 正则分组不存在")
        }
        "css" -> {
            val selector = rule.optString("rule").ifBlank { rule.optString("selector") }
            try {
                val nodes = org.jsoup.Jsoup.parse(body.take(MAX_EXTRACT_CHARS), baseUrl).select(selector).take(MAX_MATCHES)
                val attr = rule.optString("attr", "text")
                val selected = nodes.map { node -> if (attr == "text") node.text() else node.attr(attr) }
                if (rule.optBoolean("each")) JSONArray(selected) else selected.firstOrNull()
            } catch (error: Exception) {
                throw RecipeException("E_PARSE", "Recipe CSS 提取失败")
            }
        }
        else -> throw RecipeException("E_UNSUPPORTED", "不支持的提取方式")
    }

    private fun jsonPath(root: Any?, path: String): Any? {
        if (path.isBlank() || path == "$") return root
        var current = root
        val tokens = path.removePrefix("$").removePrefix(".").split('.').filter { it.isNotEmpty() }
        for (token in tokens) {
            val name = token.substringBefore('[')
            if (name.isNotEmpty()) current = when (val item = current) {
                is JSONObject -> if (item.has(name)) item.opt(name) else return null
                is JSONArray -> JSONArray((0 until item.length()).mapNotNull { (item.opt(it) as? JSONObject)?.opt(name) })
                else -> return null
            }
            Regex("\\[([0-9]+)]").findAll(token).forEach { match ->
                current = (current as? JSONArray)?.opt(match.groupValues[1].toInt()) ?: return null
            }
        }
        return current
    }

    private fun jsonBytes(value: Any?): ByteArray = when (value) {
        is JSONObject -> value.toString().toByteArray(Charsets.UTF_8)
        is JSONArray -> value.toString().toByteArray(Charsets.UTF_8)
        else -> JSONObject.quote(value?.toString().orEmpty()).toByteArray(Charsets.UTF_8)
    }
    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20").replace("%7E", "~")

    private const val MAX_HEADERS = 50
    private const val MAX_EXTRACT_CHARS = 4 shl 20
    private const val MAX_MATCHES = 5000
    private val ALLOWED_METHODS = setOf("GET", "POST", "PUT", "PATCH", "DELETE", "HEAD")
    internal val PLACEHOLDER = Regex("\\{([A-Za-z0-9_.-]+)\\}")
}
