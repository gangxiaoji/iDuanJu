package app.iduanju.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.json.JSONObject

class AdultHistorySyncTest {
    @Test
    fun oldHistoryMetadataDefaultsToNoAdultPartitionsAndNewMetadataRoundTrips() {
        val old = WatchHistoryMeta.fromJSON(JSONObject("""{"deleted":{"legacy":9},"clearedAt":10}"""))
        assertEquals(mapOf("legacy" to 9L), old.deleted)
        assertTrue(old.adultDeleted.isEmpty())
        assertTrue(old.adultClearedAt.isEmpty())

        val current = WatchHistoryMeta(
            deleted = mapOf("ordinary" to 11L),
            clearedAt = 12L,
            adultDeleted = mapOf("folder-A" to mapOf("adult-series" to 13L)),
            adultClearedAt = mapOf("folder-B" to 14L),
        )
        assertEquals(current, WatchHistoryMeta.fromJSON(current.toJSON()))
    }

    @Test
    fun ordinaryMergePreservesAdultFolderTombstonesAndDeletedAdultEntryStaysDeleted() {
        val localMeta = WatchHistoryMeta(
            adultDeleted = mapOf("folder-A" to mapOf("adult-series" to 100L)),
            adultClearedAt = mapOf("folder-B" to 200L),
        )
        val (_, mergedMeta) = LibraryStore.mergeWatchHistoryState(
            localItems = emptyList(),
            localMeta = localMeta,
            incomingItems = emptyList(),
            incomingMeta = WatchHistoryMeta(adultDeleted = mapOf("folder-A" to mapOf("adult-series" to 120L))),
        )
        assertEquals(120L, mergedMeta.adultDeleted["folder-A"]?.get("adult-series"))
        assertEquals(200L, mergedMeta.adultClearedAt["folder-B"])

        val staleAdultRecord = WatchProgress(
            seriesId = "adult-series", title = "标题", cover = "", episodeIndex = 0, episodeNumber = 1,
            seconds = 10.0, duration = 100.0, updatedAt = 110L,
            homeGroupId = "folder-A", homeGroupAdult = true,
        )
        val (restored, _) = LibraryStore.mergeWatchHistoryState(
            localItems = emptyList(),
            localMeta = WatchHistoryMeta(deleted = mergedMeta.adultDeleted["folder-A"].orEmpty()),
            incomingItems = listOf(staleAdultRecord),
            incomingMeta = WatchHistoryMeta(),
        )
        assertTrue(restored.isEmpty())
    }
}
