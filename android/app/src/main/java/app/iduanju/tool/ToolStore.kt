package app.iduanju.tool

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

/** Minimal persistence port keeps the portable merge logic JVM-testable. */
internal interface ToolPrefs {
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

/** Only favorites and recent ordering are portable; transient inputs/results/history bodies stay local. */
class ToolStore internal constructor(private val prefs: ToolPrefs) {
    constructor(context: Context) : this(AndroidToolPrefs(context))

    var favorites by mutableStateOf<Set<String>>(emptySet())
        private set
    var recent by mutableStateOf<List<String>>(emptyList())
        private set
    private val updated = LinkedHashMap<String, Long>()
    private var unknownFields = JSONObject()

    init { load() }

    fun isFavorite(pluginId: String, toolId: String): Boolean = key(pluginId, toolId) in favorites

    fun setFavorite(pluginId: String, toolId: String, enabled: Boolean) {
        val itemKey = key(pluginId, toolId)
        favorites = if (enabled) favorites + itemKey else favorites - itemKey
        updated[itemKey] = System.currentTimeMillis()
        persist()
    }

    fun recordOpen(pluginId: String, toolId: String) {
        val itemKey = key(pluginId, toolId)
        recent = (listOf(itemKey) + recent.filterNot { it == itemKey }).take(MAX_RECENT)
        updated[itemKey] = System.currentTimeMillis()
        persist()
    }

    fun portableItems(): List<ToolPortableItem> {
        val keys = (updated.keys + favorites + recent).distinct()
        return keys.map { itemKey ->
            ToolPortableItem(itemKey, itemKey in favorites, recent.indexOf(itemKey), updated[itemKey] ?: 0L)
        }.sortedBy { it.key }
    }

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

    private fun load() {
        val root = runCatching { JSONObject(prefs.read().ifBlank { "{}" }) }.getOrElse { JSONObject() }
        favorites = strings(root.optJSONArray("favorites")).filter(::validKey).toSet()
        recent = strings(root.optJSONArray("recent")).filter(::validKey).take(MAX_RECENT)
        root.optJSONObject("updated")?.let { source ->
            source.keys().forEach { itemKey ->
                if (validKey(itemKey)) updated[itemKey] = source.optLong(itemKey, 0L).coerceAtLeast(0L)
            }
        }
        // Preserve future compatible fields (e.g. a newer app's local-only history/state) on writes.
        unknownFields = JSONObject(root.toString()).apply {
            remove("favorites"); remove("recent"); remove("updated")
        }
    }

    private fun persist() {
        val root = JSONObject(unknownFields.toString())
            .put("favorites", JSONArray(favorites.sorted()))
            .put("recent", JSONArray(recent))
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

class ToolBackup(private val store: ToolStore) {
    fun exportJson(): JSONArray = store.exportPortableJson()
    fun importJson(value: JSONArray?) = store.importPortableJson(value)
}
