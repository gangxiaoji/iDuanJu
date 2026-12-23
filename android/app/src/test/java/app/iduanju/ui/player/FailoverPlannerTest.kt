package app.iduanju.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 自动切流/切线计划：先同线未试流（能播优先），流尽了切下一条未试线，全试完或次数用尽就停。 */
class FailoverPlannerTest {

    private fun next(
        autoSwitches: Int = 0,
        streamKeys: List<String> = listOf("0|s0|1", "0|s1|2", "0|s2|3"),
        triedStreamKeys: Set<String> = emptySet(),
        canPlay: List<Boolean> = List<Boolean>(streamKeys.size) { true },
        currentLine: Int = 0,
        triedLines: Set<Int> = emptySet(),
        lineHasEpisode: List<Boolean> = listOf(true, true, true),
    ): FailoverPlanner.Next = FailoverPlanner.next(
        autoSwitches = autoSwitches,
        maxAutoSwitches = 3,
        streamKeys = streamKeys,
        triedStreamKeys = triedStreamKeys,
        canPlay = canPlay,
        currentLine = currentLine,
        triedLines = triedLines,
        lineHasEpisode = lineHasEpisode,
    )

    @Test
    fun firstStreamFailsNextIsSecondStream() {
        val r = next(triedStreamKeys = setOf("0|s0|1"))
        assertEquals(FailoverPlanner.Next.Stream(1), r)
    }

    @Test
    fun consecutiveFailuresAdvanceOneByOne() {
        // 连续失败：已试 s0、s1 后计划必须给出 s2，而不是回到前面。
        val r = next(autoSwitches = 2, triedStreamKeys = setOf("0|s0|1", "0|s1|2"))
        assertEquals(FailoverPlanner.Next.Stream(2), r)
    }

    @Test
    fun playableStreamPreferredOverUnplayableEarlierOne() {
        val r = next(canPlay = listOf(false, true, true))
        assertEquals(FailoverPlanner.Next.Stream(1), r)
    }

    @Test
    fun allUnplayableFallsBackToFirstUntriedStream() {
        val r = next(canPlay = listOf(false, false, false))
        assertEquals(FailoverPlanner.Next.Stream(0), r)
    }

    @Test
    fun streamsExhaustedSwitchesToNextUntriedLine() {
        val r = next(
            triedStreamKeys = setOf("0|s0|1", "0|s1|2", "0|s2|3"),
            triedLines = emptySet(),
            lineHasEpisode = listOf(true, true, false),
        )
        assertEquals(FailoverPlanner.Next.Line(1), r)
    }

    @Test
    fun lineWithoutThisEpisodeIsSkipped() {
        val r = next(
            triedStreamKeys = setOf("0|s0|1", "0|s1|2", "0|s2|3"),
            lineHasEpisode = listOf(true, false, true),
        )
        assertEquals(FailoverPlanner.Next.Line(2), r)
    }

    @Test
    fun lastLineFailsTerminates() {
        val r = next(
            streamKeys = listOf("2|s0|1"),
            triedStreamKeys = setOf("2|s0|1"),
            canPlay = listOf(true),
            currentLine = 2,
            triedLines = setOf(0, 1),
            lineHasEpisode = listOf(true, true, true),
        )
        assertEquals(FailoverPlanner.Next.None, r)
    }

    @Test
    fun noLinesLeftTerminatesEvenWithBudget() {
        val r = next(
            streamKeys = emptyList(),
            canPlay = emptyList(),
            currentLine = 0,
            triedLines = setOf(1, 2),
            lineHasEpisode = listOf(true, true, true),
        )
        assertEquals(FailoverPlanner.Next.None, r)
    }

    @Test
    fun exhaustedSwitchBudgetStopsBeforeAnyCandidate() {
        assertEquals(FailoverPlanner.Next.None, next(autoSwitches = 3))
        assertTrue(next(autoSwitches = 2) is FailoverPlanner.Next.Stream)
    }

    @Test
    fun singleStreamSingleLineTerminates() {
        val r = next(
            streamKeys = listOf("0|s0|1"),
            triedStreamKeys = setOf("0|s0|1"),
            canPlay = listOf(true),
            currentLine = 0,
            triedLines = emptySet(),
            lineHasEpisode = listOf(true),
        )
        assertEquals(FailoverPlanner.Next.None, r)
    }
}
