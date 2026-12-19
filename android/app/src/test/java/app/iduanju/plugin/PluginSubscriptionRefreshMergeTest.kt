package app.iduanju.plugin

import app.iduanju.core.plugin.PluginSubscription
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class PluginSubscriptionRefreshMergeTest {
    @Test
    fun `batch refresh preserves additions and does not resurrect deletions`() {
        val originalA = PluginSubscription("https://example.com/a.json", name = "A", fetchedAt = 1L)
        val originalB = PluginSubscription("https://example.com/b.json", name = "B", fetchedAt = 1L)
        val addedDuringFetch = PluginSubscription("https://example.com/c.json", name = "C", fetchedAt = 2L)
        val refreshedA = originalA.copy(name = "A updated", fetchedAt = 3L)
        val refreshedB = originalB.copy(name = "B updated", fetchedAt = 3L)

        val merged = PluginStore.mergeSubscriptionRefreshResults(
            current = listOf(originalA, addedDuringFetch),
            snapshot = listOf(originalA, originalB),
            refreshed = listOf(refreshedA, refreshedB),
        )

        assertEquals(listOf(refreshedA, addedDuringFetch), merged)
        assertEquals(false, merged.any { it.url == originalB.url })
    }

    @Test
    fun `stale batch result does not replace a subscription refreshed meanwhile`() {
        val original = PluginSubscription("https://example.com/a.json", name = "A", fetchedAt = 1L)
        val newerCurrent = original.copy(name = "A manual update", fetchedAt = 2L)
        val staleBatchResult = original.copy(name = "A stale auto update", fetchedAt = 3L)

        val merged = PluginStore.mergeSubscriptionRefreshResults(
            current = listOf(newerCurrent),
            snapshot = listOf(original),
            refreshed = listOf(staleBatchResult),
        )

        assertSame(newerCurrent, merged.single())
    }
}
