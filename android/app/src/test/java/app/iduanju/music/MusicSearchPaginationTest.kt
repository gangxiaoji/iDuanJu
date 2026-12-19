package app.iduanju.music

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicSearchPaginationTest {
    @Test
    fun pluginSearchParserAcceptsArrayFallbackAndNestedResponseShapes() {
        val direct = JSONArray("""[{"id":"1","title":"A"}]""")
        assertEquals(1, (PluginMusic.extractSearchTrackArray(direct) as JSONArray).length())

        for (key in listOf("items", "songs", "list", "data")) {
            val response = JSONObject().put(key, JSONArray("""[{"id":"2","title":"B"}]"""))
            assertEquals("response key $key", 1, (PluginMusic.extractSearchTrackArray(response) as JSONArray).length())
        }
        val nested = JSONObject("""{"data":{"list":[{"id":"3","title":"C"}]}}""")
        assertEquals(1, (PluginMusic.extractSearchTrackArray(nested) as JSONArray).length())
        assertEquals(null, PluginMusic.extractSearchTrackArray(JSONObject("""{"data":{}}""")))
    }

    @Test
    fun pluginSearchHasMoreHonorsExplicitFlagsThenUsesCompatiblePageSizeFallback() {
        assertTrue(PluginMusic.parseSearchHasMore(JSONObject("""{"hasMore":true}"""), 3, 50))
        assertFalse(PluginMusic.parseSearchHasMore(JSONObject("""{"hasMore":false}"""), 50, 50))
        assertTrue(PluginMusic.parseSearchHasMore(JSONObject("""{"isEnd":false}"""), 4, 50))
        assertFalse(PluginMusic.parseSearchHasMore(JSONObject("""{"isEnd":true}"""), 15, 50))
        assertFalse(PluginMusic.parseSearchHasMore(JSONObject("""{"hasMore":true}"""), 0, 50))
        assertTrue(PluginMusic.parseSearchHasMore(JSONObject(), 15, 50))
        assertFalse(PluginMusic.parseSearchHasMore(JSONObject(), 14, 50))
        assertTrue(PluginMusic.parseSearchHasMore(JSONArray(), 10, 10))
    }

    @Test
    fun sourceBucketsInterleaveAndDeduplicateWithinTheAggregatedPage() {
        val nas = track("nas-1")
        val a1 = track("a-1")
        val a2 = track("a-2")
        val b1 = track("b-1")
        val duplicated = track("nas-1")

        assertEquals(
            listOf("nas-1", "a-1", "b-1", "a-2"),
            mergeMusicSearchBuckets(listOf(nas), listOf(listOf(a1, a2), listOf(b1, duplicated))).map { it.id },
        )
    }

    @Test
    fun appendedPageKeepsEarlierItemsAndDropsRepeatedIdsWithoutLosingNewItems() {
        val firstPage = listOf(track("one"), track("two"))
        val secondPage = listOf(track("two"), track("three"), track("one"))

        assertEquals(
            listOf("one", "two", "three"),
            appendUniqueMusicTracks(firstPage, secondPage).map { it.id },
        )
    }

    private fun track(id: String) = MusicTrack(
        id = id,
        title = id,
        artist = "Artist",
        sourceId = MusicSourceKind.PLUGIN.id,
    )
}
