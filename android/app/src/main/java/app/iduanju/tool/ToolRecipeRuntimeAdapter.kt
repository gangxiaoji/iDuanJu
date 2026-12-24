package app.iduanju.tool

import android.content.Context
import app.iduanju.core.plugin.PluginException
import app.iduanju.core.tool.RecipeException
import app.iduanju.core.tool.RecipeHttpRuntime
import app.iduanju.core.tool.RecipeResult
import app.iduanju.core.tool.RecipeUrlPolicy
import app.iduanju.plugin.PluginStore
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.File

/** A deliberately small view of the idj1 tool catalog; unsupported tools never enter the UI. */
data class RecipeToolDefinition(
    val key: String,
    val name: String,
    val description: String,
    val outputTitle: String,
    val recipe: JSONObject,
    val fields: List<RecipeToolField>,
)

data class RecipeToolField(
    val key: String,
    val label: String,
    val type: Type,
    val required: Boolean,
    val defaultValue: String,
    val options: List<Option> = emptyList(),
) {
    enum class Type { TEXT, TEXTAREA, NUMBER, SELECT }
    data class Option(val value: String, val label: String)
}

data class RecipeToolCatalog(
    val plugin: PluginStore.Installed,
    val tools: List<RecipeToolDefinition>,
    val warning: String? = null,
)

/**
 * Native app bridge for idj1 `type: tool` plugins. Catalog JS is executed by the installed plugin instance;
 * HTTP recipes are always executed via that same instance's PluginHost and the shared bounded runtime.
 */
class ToolRecipeRuntimeAdapter(private val context: Context, private val store: PluginStore) {
    fun loadCatalog(plugin: PluginStore.Installed): RecipeToolCatalog {
        if (!plugin.enabled || plugin.type != TOOL_TYPE) throw RecipeException("E_UNSUPPORTED", "仅支持已启用的工具插件")
        if (!SAFE_PLUGIN_ID.matches(plugin.id)) throw RecipeException("E_PARSE", "工具插件 ID 无效")
        val bundleFile = File(File(File(context.filesDir, "plugins"), plugin.id), "bundle.idjplugin")
        if (!bundleFile.isFile || bundleFile.length() !in 1..MAX_PLUGIN_BYTES.toLong()) {
            throw RecipeException("E_LIMIT", "工具插件包不存在或超过 2 MiB")
        }

        val instance = store.video(plugin.id).inst
        val returned = instance.call("catalog", JSONObject(), CATALOG_TIMEOUT_SECONDS)
        val catalog = asJson(returned)
        val encodedSize = catalog.toString().toByteArray(Charsets.UTF_8).size
        if (encodedSize > MAX_CATALOG_BYTES) throw RecipeException("E_LIMIT", "工具目录超过 256 KiB")

        val rawTools = when (catalog) {
            is JSONArray -> catalog
            is JSONObject -> catalog.optJSONArray("tools") ?: catalog.optJSONArray("items")
            else -> null
        } ?: throw RecipeException("E_PARSE", "工具目录缺少 tools 数组")
        val result = ArrayList<RecipeToolDefinition>()
        var rejected = 0
        val count = minOf(rawTools.length(), MAX_TOOLS_PER_CATALOG)
        for (index in 0 until count) {
            val tool = rawTools.optJSONObject(index)
            if (tool == null) {
                rejected++
                continue
            }
            if (tool.toString().toByteArray(Charsets.UTF_8).size > MAX_TOOL_BYTES) { rejected++; continue }
            val parsed = runCatching { parseTool(tool, index) }.getOrNull()
            if (parsed == null) rejected++ else {
                val uniqueKey = if (result.any { it.key == parsed.key }) "${parsed.key}#$index" else parsed.key
                result += parsed.copy(key = uniqueKey)
            }
        }
        val warning = when {
            rawTools.length() > MAX_TOOLS_PER_CATALOG -> "工具数已限制为 $MAX_TOOLS_PER_CATALOG 个。"
            rejected > 0 -> "$rejected 个不支持或无效的目录项已隐藏。"
            else -> null
        }
        return RecipeToolCatalog(plugin, result, warning)
    }

    fun execute(pluginId: String, tool: RecipeToolDefinition, values: Map<String, Any?>): RecipeResult {
        if (!SAFE_PLUGIN_ID.matches(pluginId)) throw RecipeException("E_PARSE", "工具插件 ID 无效")
        val installed = store.plugins.firstOrNull { it.id == pluginId && it.enabled && it.type == TOOL_TYPE }
            ?: throw RecipeException("E_UNSUPPORTED", "工具插件未启用")
        val bundleFile = File(File(File(context.filesDir, "plugins"), pluginId), "bundle.idjplugin")
        if (!bundleFile.isFile || bundleFile.length() !in 1..MAX_PLUGIN_BYTES.toLong()) {
            throw RecipeException("E_LIMIT", "工具插件包不存在或超过 2 MiB")
        }
        val boundedValues = LinkedHashMap<String, Any?>()
        if (values.size > MAX_INPUT_FIELDS) throw RecipeException("E_LIMIT", "输入字段过多")
        for ((key, value) in values) {
            if (key.length > MAX_FIELD_KEY_CHARS) throw RecipeException("E_LIMIT", "输入字段名过长")
            val textLength = value?.toString()?.length ?: 0
            if (textLength > MAX_INPUT_VALUE_CHARS) throw RecipeException("E_LIMIT", "输入内容超过限制")
            boundedValues[key] = value
        }

        val instance = store.video(installed.id).inst
        return RecipeHttpRuntime.execute(
            recipe = JSONObject(tool.recipe.toString()),
            values = boundedValues,
            executor = PluginRecipeHttpExecutor(instance.host),
        )
    }

    private fun parseTool(source: JSONObject, index: Int): RecipeToolDefinition? {
        if (!source.optString("mode").equals("recipe", ignoreCase = true)) return null
        if (source.optBoolean("web") || source.optBoolean("stream") || source.optBoolean("sse") ||
            source.has("native") || source.has("action")) return null
        val recipe = source.optJSONObject("recipe") ?: return null
        if (recipe.optBoolean("web") || recipe.optBoolean("stream") || recipe.optBoolean("sse") ||
            recipe.has("native") || recipe.has("action")) return null
        if (recipe.has("mode") && !recipe.optString("mode").equals("recipe", ignoreCase = true)) return null
        val request = recipe.optJSONObject("request") ?: return null
        val output = recipe.optJSONObject("output") ?: return null
        if (output.optString("type").isBlank()) return null
        val extractType = recipe.optJSONObject("extract")?.optString("type", "text")?.lowercase() ?: "text"
        if (extractType !in SUPPORTED_EXTRACT_TYPES) return null
        if (!validRequest(request)) return null
        val fields = parseFields(source, recipe) ?: return null
        val rawKey = source.optString("id").ifBlank { source.optString("key") }
            .ifBlank { source.optString("name") }.ifBlank { "tool-$index" }
        val key = rawKey.take(MAX_FIELD_KEY_CHARS)
        val name = source.optString("name").ifBlank { source.optString("title") }.ifBlank { key }
        val description = source.optString("description").take(MAX_DESCRIPTION_CHARS)
        return RecipeToolDefinition(
            key = key,
            name = name.take(MAX_TOOL_NAME_CHARS),
            description = description,
            outputTitle = output.optString("title").take(MAX_DESCRIPTION_CHARS).ifBlank { "结果" },
            recipe = JSONObject(recipe.toString()),
            fields = fields,
        )
    }

    private fun validRequest(request: JSONObject): Boolean {
        val url = request.optString("url").trim()
        if (url.isEmpty() || url.length > MAX_URL_CHARS || !url.startsWith("http", ignoreCase = true)) return false
        val method = request.optString("method", "GET").uppercase()
        if (method !in ALLOWED_METHODS || request.optBoolean("stream") || request.optBoolean("sse")) return false
        if (request.optString("responseType").lowercase() in UNSUPPORTED_RESPONSE_TYPES) return false
        return runCatching {
            val withValues = PLACEHOLDER.replace(url, "recipe-value")
            RecipeUrlPolicy.parse(withValues)
        }.isSuccess
    }

    private fun parseFields(tool: JSONObject, recipe: JSONObject): List<RecipeToolField>? {
        val raw = tool.opt("inputs")?.takeUnless { it == JSONObject.NULL }
            ?: tool.opt("fields")?.takeUnless { it == JSONObject.NULL }
            ?: recipe.opt("inputs")?.takeUnless { it == JSONObject.NULL }
            ?: recipe.opt("fields")?.takeUnless { it == JSONObject.NULL }
            ?: return emptyList()
        val definitions = ArrayList<Pair<String?, JSONObject>>()
        when (raw) {
            is JSONArray -> {
                if (raw.length() > MAX_INPUT_FIELDS) return null
                for (index in 0 until raw.length()) definitions += null to (raw.optJSONObject(index) ?: return null)
            }
            is JSONObject -> {
                if (raw.length() > MAX_INPUT_FIELDS) return null
                for (key in raw.keys()) definitions += key to (raw.optJSONObject(key) ?: return null)
            }
            else -> return null
        }

        val keys = HashSet<String>()
        val fields = ArrayList<RecipeToolField>(definitions.size)
        for ((mapKey, spec) in definitions) {
            val key = spec.optString("key").ifBlank { spec.optString("name") }
                .ifBlank { spec.optString("id") }.ifBlank { mapKey.orEmpty() }
            if (!FIELD_KEY.matches(key) || !keys.add(key)) return null
            val type = when (spec.optString("type", "text").lowercase()) {
                "text", "string", "input" -> RecipeToolField.Type.TEXT
                "textarea", "multiline" -> RecipeToolField.Type.TEXTAREA
                "number", "integer", "float" -> RecipeToolField.Type.NUMBER
                "select", "enum" -> RecipeToolField.Type.SELECT
                else -> return null
            }
            val options = parseOptions(spec.optJSONArray("options"))
            if (type == RecipeToolField.Type.SELECT && options.isEmpty()) return null
            val rawDefault = spec.opt("default")?.takeUnless { it == JSONObject.NULL }?.toString().orEmpty()
            val defaultValue = rawDefault.take(if (type == RecipeToolField.Type.TEXTAREA) MAX_TEXTAREA_CHARS else MAX_TEXT_CHARS)
            fields += RecipeToolField(
                key = key,
                label = spec.optString("label").ifBlank { spec.optString("title") }.ifBlank { key }.take(MAX_FIELD_LABEL_CHARS),
                type = type,
                required = spec.optBoolean("required", false),
                defaultValue = defaultValue,
                options = options,
            )
        }
        return fields
    }

    private fun parseOptions(array: JSONArray?): List<RecipeToolField.Option> {
        if (array == null || array.length() > MAX_SELECT_OPTIONS) return emptyList()
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.opt(index)
                val option = when (item) {
                    is JSONObject -> {
                        val value = item.opt("value")?.toString().orEmpty()
                        val label = item.optString("label").ifBlank { item.optString("name") }.ifBlank { value }
                        value.takeIf { it.isNotEmpty() }?.let { RecipeToolField.Option(it.take(MAX_TEXT_CHARS), label.take(MAX_FIELD_LABEL_CHARS)) }
                    }
                    null, JSONObject.NULL -> null
                    else -> item.toString().take(MAX_TEXT_CHARS).let { RecipeToolField.Option(it, it) }
                }
                if (option != null && none { it.value == option.value }) add(option)
            }
        }
    }

    private fun asJson(value: Any?): Any {
        val json = when (value) {
            is JSONObject, is JSONArray -> value
            is String -> {
                if (value.toByteArray(Charsets.UTF_8).size > MAX_CATALOG_BYTES) {
                    throw RecipeException("E_LIMIT", "工具目录超过 256 KiB")
                }
                runCatching { JSONTokener(value).nextValue() }.getOrNull()
            }
            else -> null
        }
        return when (json) {
            is JSONObject -> json
            is JSONArray -> json
            else -> throw RecipeException("E_PARSE", "插件目录格式无效")
        }
    }

    companion object {
        const val MAX_TOOLS_PER_CATALOG = 100
        const val MAX_INPUT_FIELDS = 32
        const val MAX_INPUT_VALUE_CHARS = 16_000
        private const val TOOL_TYPE = "tool"
        private const val MAX_PLUGIN_BYTES = 2 * 1024 * 1024
        private const val MAX_CATALOG_BYTES = 256 * 1024
        private const val MAX_TOOL_BYTES = 32 * 1024
        private const val MAX_TOOL_NAME_CHARS = 120
        private const val MAX_DESCRIPTION_CHARS = 500
        private const val MAX_FIELD_LABEL_CHARS = 100
        private const val MAX_FIELD_KEY_CHARS = 80
        private const val MAX_URL_CHARS = 8_192
        private const val MAX_TEXT_CHARS = 4_000
        private const val MAX_TEXTAREA_CHARS = MAX_INPUT_VALUE_CHARS
        private const val MAX_SELECT_OPTIONS = 50
        private const val CATALOG_TIMEOUT_SECONDS = 8.0
        private val SAFE_PLUGIN_ID = Regex("^[A-Za-z0-9._-]{1,160}$")
        private val FIELD_KEY = Regex("^[A-Za-z0-9_.-]{1,80}$")
        internal val PLACEHOLDER = Regex("\\{[A-Za-z0-9_.-]+\\}")
        private val ALLOWED_METHODS = setOf("GET", "POST", "PUT", "PATCH", "DELETE", "HEAD")
        private val SUPPORTED_EXTRACT_TYPES = setOf("text", "json", "jsonpath", "regex", "css")
        private val UNSUPPORTED_RESPONSE_TYPES = setOf("sse", "event-stream", "stream", "arraybuffer", "array-buffer", "binary", "blob", "bytes")
    }
}
