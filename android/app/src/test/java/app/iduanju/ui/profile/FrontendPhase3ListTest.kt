package app.iduanju.ui.profile

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Phase-3 list unification: 我的 / 设置 / 插件 / 收藏库 share one token set —
 * 18dp card corners everywhere (no 15/16dp stragglers), 16dp page gutter,
 * 50dp minimum row height with 14/12dp row padding. Values only; no behaviour. */
class FrontendPhase3ListTest {

    @Test
    fun listCardsShareOneCornerToken() {
        assertEquals(18.dp, SettingsListTokens.cardCorner)
        assertEquals(10.dp, SettingsListTokens.cardBottomPadding)
        assertEquals(8.dp, SettingsListTokens.groupGap)
    }

    @Test
    fun listRowsShareHeightAndPaddingTokens() {
        assertEquals(50.dp, SettingsListTokens.rowMinHeight)
        assertEquals(14.dp, SettingsListTokens.rowHorizontalPadding)
        assertEquals(12.dp, SettingsListTokens.rowVerticalPadding)
        assertEquals(50.dp, SettingsListTokens.dividerStart)
    }

    @Test
    fun listPagesShareGutterAndSectionSpacing() {
        assertEquals(16.dp, SettingsListTokens.pageHorizontalPadding)
        assertEquals(18.dp, SettingsListTokens.sectionSpacing)
        // Gutter aligns cards on both edges; row text starts inside the divider line.
        assertTrue(SettingsListTokens.pageHorizontalPadding < SettingsListTokens.cardCorner)
        assertTrue(SettingsListTokens.dividerStart > SettingsListTokens.rowHorizontalPadding)
    }
}
