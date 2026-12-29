package app.iduanju.music

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PluginMusicPlaylistSearchTest {
    @Test fun extractsPlaylistArraysFromLegacyAndWrappedResults() {
        val expected = JSONArray().put(JSONObject().put("id", "p1").put("name", "Playlist"))
        assertEquals(1, (PluginMusic.extractPlaylistArray(expected) as JSONArray).length())
        assertEquals(1, (PluginMusic.extractPlaylistArray(JSONObject().put("items", expected)) as JSONArray).length())
        assertEquals(1, (PluginMusic.extractPlaylistArray(JSONObject().put("data", JSONObject().put("playlists", expected))) as JSONArray).length())
        assertNull(PluginMusic.extractPlaylistArray(JSONObject().put("message", "not a playlist response")))
    }
}
