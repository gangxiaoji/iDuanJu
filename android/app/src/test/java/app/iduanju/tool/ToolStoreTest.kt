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
            .put("history", JSONArray().put(JSONObject().put("summary", "local only"))).toString())
        val store = ToolStore(prefs)
        store.setFavorite("com.example.lookup", "search", true)

        val saved = JSONObject(prefs.value)
        assertEquals(3, saved.getJSONObject("states").getJSONObject("com.example.lookup:search").getInt("page"))
        assertEquals("local only", saved.getJSONArray("history").getJSONObject(0).getString("summary"))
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
