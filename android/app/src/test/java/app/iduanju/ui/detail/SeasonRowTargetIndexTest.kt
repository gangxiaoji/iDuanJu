package app.iduanju.ui.detail

import org.junit.Assert.assertEquals
import org.junit.Test

/** 选季行首个可见项回归测试：焦点应停在当前季，而不是列表开头。 */
class SeasonRowTargetIndexTest {

    private val elevenSeasons = (1..11).map { "plugin:p:season-$it" }

    @Test
    fun currentSeasonInMiddleTargetsItsIndex() {
        assertEquals(5, seasonRowTargetIndex(elevenSeasons, "plugin:p:season-6"))
    }

    @Test
    fun currentSeasonAtEndTargetsLastIndex() {
        assertEquals(10, seasonRowTargetIndex(elevenSeasons, "plugin:p:season-11"))
    }

    @Test
    fun currentSeasonFirstTargetsZero() {
        assertEquals(0, seasonRowTargetIndex(elevenSeasons, "plugin:p:season-1"))
    }

    @Test
    fun missingCurrentSeasonFallsBackToFirst() {
        assertEquals(0, seasonRowTargetIndex(elevenSeasons, "plugin:p:unknown"))
        assertEquals(0, seasonRowTargetIndex(listOf("only"), "only"))
    }

    @Test
    fun emptySeasonListTargetsZero() {
        assertEquals(0, seasonRowTargetIndex(emptyList(), "plugin:p:season-1"))
    }
}
