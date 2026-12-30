package app.iduanju.ui.home

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Source selector first positioning (boss 2026-12-30, screenshot A2578852):
 * with the last source of a 57-source group selected, opening "选择分组与片源"
 * must land on that selected source (visible, with a little context above
 * it), not on the list top. No selected source near the top stays at 0.
 */
class HomeSelectorScrollTest {
    @Test
    fun `selected at end scrolls to near the end`() {
        // 57th row ends around 57 * (row + spacing); a two-row gap keeps the
        // selected row and its two predecessors in view.
        assertEquals(4700, homeSelectorScrollTarget(5000, 300))
    }

    @Test
    fun `selected near top stays at top`() {
        assertEquals(0, homeSelectorScrollTarget(100, 300))
        assertEquals(0, homeSelectorScrollTarget(300, 300))
        assertEquals(0, homeSelectorScrollTarget(0, 300))
    }

    @Test
    fun `gap smaller than offset scrolls by the difference`() {
        assertEquals(1, homeSelectorScrollTarget(301, 300))
    }
}
