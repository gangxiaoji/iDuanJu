package app.iduanju.ui.detail

import app.iduanju.core.hongguo.HGEpisode
import org.junit.Assert.assertEquals
import org.junit.Test

class EpisodeGroupsTest {
    private val eps210 = (1..210).map { HGEpisode(it, "vid-$it", 60, "第 $it 集") }

    @Test
    fun indexOfEpisodeFollowsCurrentEpisodeAcrossSegments() {
        // Boss 10:12 fig1: current ep183 (index 182) lives in the 181-210 segment.
        val ranges = EpisodeGroups.ranges(210)
        assertEquals(7, ranges.size)
        assertEquals(6, EpisodeGroups.indexOfEpisode(210, 182))
        assertEquals("181-210", EpisodeGroups.label(ranges[6], eps210))
        // First and last segments.
        assertEquals(0, EpisodeGroups.indexOfEpisode(210, 0))
        assertEquals(0, EpisodeGroups.indexOfEpisode(210, 29))
        assertEquals(1, EpisodeGroups.indexOfEpisode(210, 30))
        assertEquals(6, EpisodeGroups.indexOfEpisode(210, 209))
        // Out of range / empty fall back to the first segment.
        assertEquals(0, EpisodeGroups.indexOfEpisode(210, -1))
        assertEquals(0, EpisodeGroups.indexOfEpisode(210, 210))
        assertEquals(0, EpisodeGroups.indexOfEpisode(0, 0))
    }

    @Test
    fun indexOfEpisodeRecomputesForNewSeasonOnReopen() {
        // Season switch + reopen recomputes from the new season's current
        // episode: a 40-episode season watched at index 35 sits in segment 2.
        assertEquals(1, EpisodeGroups.indexOfEpisode(40, 35))
        assertEquals(0, EpisodeGroups.indexOfEpisode(40, 3))
        // Tablet-portrait 50-per-tab grouping follows the same rule.
        assertEquals(3, EpisodeGroups.indexOfEpisode(210, 182, groupLimit = 50))
    }

    @Test
    fun displayIndexAndGroupAtDisplayIndexAreInverseInBothOrders() {
        // Forward: display position == group.
        assertEquals(6, EpisodeGroups.displayIndex(6, reversed = false, rangeCount = 7))
        assertEquals(6, EpisodeGroups.groupAtDisplayIndex(6, reversed = false, rangeCount = 7))
        // Reversed (倒序): segments display last-first, so ep183's segment
        // (group 6) is the FIRST displayed tab and must scroll to position 0.
        assertEquals(0, EpisodeGroups.displayIndex(6, reversed = true, rangeCount = 7))
        assertEquals(6, EpisodeGroups.groupAtDisplayIndex(0, reversed = true, rangeCount = 7))
        assertEquals(6, EpisodeGroups.displayIndex(0, reversed = true, rangeCount = 7))
        assertEquals(0, EpisodeGroups.groupAtDisplayIndex(6, reversed = true, rangeCount = 7))
        // Round-trip every group in both orders.
        for (reversed in listOf(false, true)) {
            for (group in 0..6) {
                val shown = EpisodeGroups.displayIndex(group, reversed, 7)
                assertEquals(group, EpisodeGroups.groupAtDisplayIndex(shown, reversed, 7))
            }
        }
        // Clamping: stale group/empty ranges never scroll out of bounds.
        assertEquals(6, EpisodeGroups.displayIndex(99, reversed = false, rangeCount = 7))
        assertEquals(0, EpisodeGroups.displayIndex(0, reversed = false, rangeCount = 0))
        assertEquals(0, EpisodeGroups.groupAtDisplayIndex(3, reversed = true, rangeCount = 0))
    }
}
