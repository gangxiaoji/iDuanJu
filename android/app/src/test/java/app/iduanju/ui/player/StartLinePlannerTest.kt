package app.iduanju.ui.player

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 开播选线：上次实际看的源（手动选的或自动切到的）存在 preferredLine 里。
 * 重进时详情页先恢复首选线、恢复前不把 lineId 交给播放器（播放器 startLineId 为 null），
 * 会话就按 preferredLine 落到上次的源；电视端选集器显式选的线仍优先。
 */
class StartLinePlannerTest {

    private val fourLines = listOf("l0" to true, "l1" to true, "l2" to true, "l3" to true)

    @Test
    fun reentryWithoutStartLineUsesStoredPreferredLine() {
        // 自动切源/手动选源后重进：preferredLine=l2，播放器没拿到 startLineId（详情恢复前传 null），必须落在 l2 而不是第一条。
        assertEquals(2, StartLinePlanner.chooseIndex(fourLines, startLineId = null, preferredLineId = "l2", tvFallback = false))
    }

    @Test
    fun restoredDetailLineIdAgreesWithPreferredLine() {
        // 详情页恢复后传的请求线与 preferredLine 一致时仍落在上次的源。
        assertEquals(2, StartLinePlanner.chooseIndex(fourLines, startLineId = "l2", preferredLineId = "l2", tvFallback = false))
    }

    @Test
    fun explicitStartLineWinsOverStalePreferredOnTv() {
        // 电视端：选集器里刚选的线优先于旧 preferredLine，不能被存档盖回去。
        assertEquals(2, StartLinePlanner.chooseIndex(fourLines, startLineId = "l2", preferredLineId = "l0", tvFallback = true))
    }

    @Test
    fun preferredLineMissingUsesStartLine() {
        assertEquals(1, StartLinePlanner.chooseIndex(fourLines, startLineId = "l1", preferredLineId = null, tvFallback = false))
    }

    @Test
    fun unknownPreferredIdFallsBackToStartLine() {
        assertEquals(1, StartLinePlanner.chooseIndex(fourLines, startLineId = "l1", preferredLineId = "lx", tvFallback = false))
    }

    @Test
    fun preferredLineWithoutEpisodesIsSkipped() {
        val lines = listOf("l0" to true, "l1" to false, "l2" to true)
        assertEquals(2, StartLinePlanner.chooseIndex(lines, startLineId = "l2", preferredLineId = "l1", tvFallback = false))
    }

    @Test
    fun nothingRememberedNonTvStartsAtFirstLine() {
        assertEquals(0, StartLinePlanner.chooseIndex(fourLines, startLineId = null, preferredLineId = null, tvFallback = false))
    }

    @Test
    fun nothingMatchedTvFallsBackToFirstNonEmptyLine() {
        val lines = listOf("l0" to false, "l1" to true, "l2" to true)
        assertEquals(1, StartLinePlanner.chooseIndex(lines, startLineId = "lx", preferredLineId = "ly", tvFallback = true))
    }
}
