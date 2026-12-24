package app.iduanju.tool

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

/** Minimal persistence port keeps the portable merge logic JVM-testable. */
interface ToolPrefs {
    fun read(): String
    fun write(value: String)
}

private class AndroidToolPrefs(context: Context) : ToolPrefs {
    private val prefs = context.applicationContext.getSharedPreferences("tools", Context.MODE_PRIVATE)
    override fun read(): String = prefs.getString("state", "").orEmpty()
    override fun write(value: String) { prefs.edit().putString("state", value).apply() }
}

data class ToolPortableItem(
    val key: String,
    val favorite: Boolean,
    val rank: Int,
    val updatedAtMs: Long,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("key", key)
        .put("favorite", favorite)
        .put("rank", rank)
        .put("updatedAtMs", updatedAtMs)
}

data class ToolHistoryEntry(
    val key: String,
    val summary: String,
    val createdAtMs: Long,
)

/**
 * Fork ToolStore (favorites/recent, LWW portable merge, unknown-field
 * preservation) merged with upstream tool history/state support.
 * Favorites and recent ordering are portable; history/state stay local.
 */
class ToolStore(private val prefs: ToolPrefs) {
    constructor(context: Context) : this(AndroidToolPrefs(context))

    var favorites by mutableStateOf<Set<String>>(emptySet())
        private set
    var recent by mutableStateOf<List<String>>(emptyList())
        private set
    var history by mutableStateOf<List<ToolHistoryEntry>>(emptyList())
        private set
    private var states = mutableMapOf<String, JSONObject>()
    private val updated = LinkedHashMap<String, Long>()
    private var unknownFields = JSONObject()

    init { load() }

    fun isFavorite(pluginId: String, toolId: String): Boolean = key(pluginId, toolId) in favorites

    fun setFavorite(key: String, enabled: Boolean) {
        if (!validKey(key)) return
        favorites = if (enabled) favorites + key else favorites - key
        updated[key] = System.currentTimeMillis()
        persist()
    }

    fun setFavorite(pluginId: String, toolId: String, enabled: Boolean) {
        setFavorite(key(pluginId, toolId), enabled)
    }

    fun recordOpen(pluginId: String, toolId: String) {
        val itemKey = key(pluginId, toolId)
        recent = (listOf(itemKey) + recent.filterNot { it == itemKey }).take(MAX_RECENT)
        updated[itemKey] = System.currentTimeMillis()
        persist()
    }

    fun recordResult(pluginId: String, toolId: String, summary: String, state: Map<String, Any?>, persistKeys: Set<String>) {
        val itemKey = key(pluginId, toolId)
        history = (listOf(ToolHistoryEntry(itemKey, summary.take(2000), System.currentTimeMillis())) + history)
            .filter { it.key == itemKey || it.key.startsWith("$pluginId:") }.let { own ->
                own.take(100) + history.filter { !it.key.startsWith("$pluginId:") }
            }.sortedByDescending { it.createdAtMs }.take(1000)
        val saved = JSONObject()
        state.filterKeys { it in persistKeys }.forEach { (stateKey, value) -> saved.put(stateKey.take(200), value) }
        states[itemKey] = saved
        persist()
    }

    fun stateFor(pluginId: String, toolId: String): Map<String, Any?> {
        val value = states[key(pluginId, toolId)] ?: return emptyMap()
        return value.keys().asSequence().associateWith { value.opt(it) }
    }

    fun portableItems(): List<ToolPortableItem> {
        val keys = (updated.keys + favorites + recent + states.keys).distinct()
        return keys.map { itemKey ->
            ToolPortableItem(itemKey, itemKey in favorites, recent.indexOf(itemKey), updated[itemKey] ?: 0L)
        }.sortedBy { it.key }
    }

    fun applyPortable(item: ToolPortableItem) = applyPortable(listOf(item))

    /** LWW per tool; a missing archive field never clears local state. */
    fun applyPortable(items: List<ToolPortableItem>) {
        if (items.isEmpty()) return
        val accepted = items.asSequence()
            .filter { validKey(it.key) && it.updatedAtMs >= 0L && it.rank >= -1 }
            .groupBy { it.key }
            .mapNotNull { (itemKey, rows) ->
                val incoming = rows.maxByOrNull { it.updatedAtMs } ?: return@mapNotNull null
                if (incoming.updatedAtMs > (updated[itemKey] ?: Long.MIN_VALUE)) itemKey to incoming else null
            }.toMap()
        if (accepted.isEmpty()) return

        var nextFavorites = favorites
        val ranks = LinkedHashMap<String, Int>()
        recent.forEachIndexed { index, itemKey -> ranks[itemKey] = index }
        accepted.forEach { (itemKey, item) ->
            nextFavorites = if (item.favorite) nextFavorites + itemKey else nextFavorites - itemKey
            if (item.rank >= 0) ranks[itemKey] = item.rank.coerceAtMost(MAX_RECENT - 1) else ranks.remove(itemKey)
            updated[itemKey] = item.updatedAtMs
        }
        favorites = nextFavorites
        recent = ranks.entries
            .sortedWith(compareBy<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .take(MAX_RECENT)
            .map { it.key }
        persist()
    }

    fun exportPortableJson(): JSONArray = JSONArray(portableItems().map(ToolPortableItem::toJson))

    fun importPortableJson(array: JSONArray?) {
        if (array == null) return
        val items = (0 until minOf(array.length(), MAX_PORTABLE_ITEMS)).mapNotNull { index ->
            val row = array.optJSONObject(index) ?: return@mapNotNull null
            val itemKey = row.optString("key").take(MAX_KEY_LENGTH)
            if (!validKey(itemKey)) return@mapNotNull null
            ToolPortableItem(
                key = itemKey,
                favorite = row.optBoolean("favorite"),
                rank = row.optInt("rank", -1).coerceAtLeast(-1),
                updatedAtMs = row.optLong("updatedAtMs", 0L).coerceAtLeast(0L),
            )
        }
        applyPortable(items)
    }

    fun replacePortableKeys(keys: Set<String>) {
        favorites = favorites.filter { it in keys }.toSet()
        recent = recent.filter { it in keys }
        val kept = updated.filterKeys { it in keys }
        updated.clear()
        updated.putAll(kept)
        persist()
    }

    fun clearHistory() {
        history = emptyList()
        persist()
    }

    fun clearRecent() {
        recent = emptyList()
        persist()
    }

    fun clearPlugin(pluginId: String) {
        favorites = favorites.filterNot { it.startsWith("$pluginId:") }.toSet()
        recent = recent.filterNot { it.startsWith("$pluginId:") }
        history = history.filterNot { it.key.startsWith("$pluginId:") }
        states.keys.filter { it.startsWith("$pluginId:") }.forEach(states::remove)
        updated.keys.filter { it.startsWith("$pluginId:") }.forEach(updated::remove)
        persist()
    }

    private fun load() {
        val root = runCatching { JSONObject(prefs.read().ifBlank { "{}" }) }.getOrElse { JSONObject() }
        favorites = strings(root.optJSONArray("favorites")).filter(::validKey).toSet()
        recent = strings(root.optJSONArray("recent")).filter(::validKey).take(MAX_RECENT)
        val historyArray = root.optJSONArray("history") ?: JSONArray()
        history = (0 until minOf(historyArray.length(), 1000)).mapNotNull { index ->
            val row = historyArray.optJSONObject(index) ?: return@mapNotNull null
            val itemKey = row.optString("key")
            if (!validKey(itemKey)) null else ToolHistoryEntry(itemKey, row.optString("summary").take(2000), row.optLong("createdAtMs"))
        }
        val stateObject = root.optJSONObject("states") ?: JSONObject()
        stateObject.keys().forEach { itemKey ->
            if (validKey(itemKey)) stateObject.optJSONObject(itemKey)?.let { states[itemKey] = it }
        }
        root.optJSONObject("updated")?.let { source ->
            source.keys().forEach { itemKey ->
                if (validKey(itemKey)) updated[itemKey] = source.optLong(itemKey, 0L).coerceAtLeast(0L)
            }
        }
        // Preserve future compatible fields on writes; history/states are owned above.
        unknownFields = JSONObject(root.toString()).apply {
            remove("favorites"); remove("recent"); remove("updated"); remove("history"); remove("states")
        }
    }

    private fun persist() {
        val stateJson = JSONObject()
        states.forEach { (itemKey, value) -> stateJson.put(itemKey, value) }
        val root = JSONObject(unknownFields.toString())
            .put("favorites", JSONArray(favorites.sorted()))
            .put("recent", JSONArray(recent))
            .put("history", JSONArray(history.map { row -> JSONObject().put("key", row.key).put("summary", row.summary).put("createdAtMs", row.createdAtMs) }))
            .put("states", stateJson)
            .put("updated", JSONObject().apply { updated.forEach { (itemKey, at) -> put(itemKey, at) } })
        prefs.write(root.toString())
    }

    private fun key(pluginId: String, toolId: String): String {
        require(pluginId.isNotBlank() && toolId.isNotBlank()) { "工具标识不能为空" }
        val itemKey = "$pluginId:$toolId"
        require(validKey(itemKey)) { "工具标识无效" }
        return itemKey
    }

    private fun validKey(value: String): Boolean = value.length in 3..MAX_KEY_LENGTH &&
        value.contains(':') && value.substringBefore(':').isNotBlank() && value.substringAfter(':').isNotBlank()

    private fun strings(array: JSONArray?): List<String> =
        (0 until minOf(array?.length() ?: 0, MAX_PORTABLE_ITEMS))
            .mapNotNull { array?.optString(it)?.take(MAX_KEY_LENGTH)?.takeIf(String::isNotBlank) }
            .distinct()

    private companion object {
        const val MAX_RECENT = 100
        const val MAX_PORTABLE_ITEMS = 5000
        const val MAX_KEY_LENGTH = 400
    }
}
