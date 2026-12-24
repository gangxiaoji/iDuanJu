package app.iduanju.tool

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolStoreTest {
    @Test
    fun favoritesAndRecentRoundTripThroughPortableItems() {
        val first = ToolStore(MemoryPrefs())
        first.setFavorite("com.example.lookup", "search", true)
        first.recordOpen("com.example.lookup", "search")

        val second = ToolStore(MemoryPrefs())
        second.importPortableJson(first.exportPortableJson())

        assertTrue(second.isFavorite("com.example.lookup", "search"))
        assertEquals(listOf("com.example.lookup:search"), second.recent)
    }

    @Test
    fun olderPortableItemCannotUndoNewerLocalChoice() {
        val store = ToolStore(MemoryPrefs())
        store.importPortableJson(JSONArray().put(item(favorite = true, rank = 0, updatedAt = 200L)))
        store.importPortableJson(JSONArray().put(item(favorite = false, rank = -1, updatedAt = 100L)))

        assertTrue(store.isFavorite("com.example.lookup", "search"))
        assertEquals(listOf("com.example.lookup:search"), store.recent)
    }

    @Test
    fun applyingPortableRowsDoesNotClearUnrelatedLocalTools() {
        val store = ToolStore(MemoryPrefs())
        store.importPortableJson(JSONArray()
            .put(item(favorite = true, rank = 0, updatedAt = 100L))
            .put(item("com.example.other:open", favorite = true, rank = 1, updatedAt = 100L)))
        store.importPortableJson(JSONArray().put(item(favorite = false, rank = -1, updatedAt = 200L)))

        assertFalse(store.isFavorite("com.example.lookup", "search"))
        assertTrue(store.isFavorite("com.example.other", "open"))
    }

    @Test
    fun writesPreserveUnknownLocalStateFields() {
        val prefs = MemoryPrefs(JSONObject()
            .put("states", JSONObject().put("com.example.lookup:search", JSONObject().put("page", 3)))
            .put("history", JSONArray().put(JSONObject().put("key", "com.example.lookup:search").put("summary", "local only").put("createdAtMs", 123L)))
            .put("futureField", "keepme").toString())
        val store = ToolStore(prefs)
        store.setFavorite("com.example.lookup", "search", true)

        val saved = JSONObject(prefs.value)
        assertEquals(3, saved.getJSONObject("states").getJSONObject("com.example.lookup:search").getInt("page"))
        assertEquals("local only", saved.getJSONArray("history").getJSONObject(0).getString("summary"))
        assertEquals("keepme", saved.getString("futureField"))
    }

    @Test
    fun clearingOnePluginDoesNotTouchAnother() {
        val store = ToolStore(InMemoryToolPrefs())
        store.recordOpen("plugin.a", "tool.one")
        store.recordOpen("plugin.b", "tool.two")
        store.setFavorite("plugin.a:tool.one", true)
        store.setFavorite("plugin.b:tool.two", true)

        store.clearPlugin("plugin.a")

        assertFalse(store.recent.contains("plugin.a:tool.one"))
        assertTrue(store.recent.contains("plugin.b:tool.two"))
        assertFalse(store.favorites.contains("plugin.a:tool.one"))
        assertTrue(store.favorites.contains("plugin.b:tool.two"))
    }

    @Test
    fun historyAndRecentCanBeClearedIndependently() {
        val backend = InMemoryToolPrefs()
        val store = ToolStore(backend)
        store.setFavorite("plugin.a:tool", true)
        store.recordOpen("plugin.a", "tool")
        store.recordResult("plugin.a", "tool", "结果", emptyMap(), emptySet())

        store.clearHistory()
        assertTrue(store.history.isEmpty())
        assertTrue(store.recent.isNotEmpty())
        assertTrue(store.favorites.isNotEmpty())
        store.clearRecent()
        assertTrue(store.recent.isEmpty())
        assertTrue(store.favorites.isNotEmpty())
        assertTrue(ToolStore(backend).history.isEmpty())
    }

    @Test
    fun persistsBoundedHistoryAndOnlyAllowedState() {
        val backend = InMemoryToolPrefs()
        val store = ToolStore(backend)
        repeat(105) { store.recordResult("plugin.a", "tool", "结果$it", mapOf("safe" to it, "secret" to "no"), setOf("safe")) }

        assertEquals(100, store.history.size)
        assertEquals("结果104", store.history.first().summary)
        assertEquals("104", store.stateFor("plugin.a", "tool")["safe"]?.toString())
        assertFalse(store.stateFor("plugin.a", "tool").containsKey("secret"))
        val reopened = ToolStore(backend)
        assertEquals(100, reopened.history.size)
        assertEquals("104", reopened.stateFor("plugin.a", "tool")["safe"]?.toString())
    }

    private fun item(
        key: String = "com.example.lookup:search",
        favorite: Boolean,
        rank: Int,
        updatedAt: Long,
    ) = JSONObject()
        .put("key", key)
        .put("favorite", favorite)
        .put("rank", rank)
        .put("updatedAtMs", updatedAt)

    private class MemoryPrefs(var value: String = "") : ToolPrefs {
        override fun read(): String = value
        override fun write(value: String) { this.value = value }
    }
}

class InMemoryToolPrefs : ToolPrefs {
    private var value = ""
    override fun read(): String = value
    override fun write(value: String) { this.value = value }
}
