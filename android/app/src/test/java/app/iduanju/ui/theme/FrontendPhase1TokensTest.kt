package app.iduanju.ui.theme

import androidx.compose.ui.graphics.Color
import app.iduanju.ui.components.dockVeilFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class FrontendPhase1TokensTest {

    private fun hueOf(color: Color): Float {
        val r = color.red
        val g = color.green
        val b = color.blue
        val mx = max(r, max(g, b))
        val mn = min(r, min(g, b))
        val d = mx - mn
        if (d == 0f) return 0f
        val hue = when (mx) {
            r -> ((g - b) / d) % 6f
            g -> ((b - r) / d) + 2f
            else -> ((r - g) / d) + 4f
        }
        return (hue * 60f + 360f) % 360f
    }

    @Test
    fun darkAndLightAccentsShareUnifiedTealHueFamily() {
        val darkHue = hueOf(IdjAccentDark)
        val lightHue = hueOf(IdjAccentLight)
        assertTrue("dark accent hue $darkHue is not teal", darkHue in 160f..185f)
        assertTrue("light accent hue $lightHue is not teal", lightHue in 160f..185f)
        assertTrue("dark/light accent hues diverged: $darkHue vs $lightHue", abs(darkHue - lightHue) < 12f)
    }

    @Test
    fun darkThemeUsesUnifiedTealAccentToken() {
        assertEquals(IdjAccentDark, IdjDarkColors.accent)
    }

    @Test
    fun lightBackgroundIsNeutralGreyNotWarm() {
        // Mixed-scheme remainder: the light page ground was warm grey
        // (0xFFF6F5F1, r noticeably above b). The neutral token keeps all
        // channels within 2/255 of each other so poster washes, not the
        // page colour, supply the warmth.
        val bg = IdjLightColors.bg
        val r = (bg.red * 255f).roundToInt()
        val g = (bg.green * 255f).roundToInt()
        val b = (bg.blue * 255f).roundToInt()
        assertTrue("light bg r=$r g=$g b=$b is not neutral", abs(r - b) <= 2 && abs(r - g) <= 2)
    }

    @Test
    fun dockVeilIsNearSolidSoShelfTitlesDoNotShowThrough() {
        assertTrue("dark dock veil ${dockVeilFor(true)} too transparent", dockVeilFor(true) >= 0.80f)
        assertTrue("light dock veil ${dockVeilFor(false)} too transparent", dockVeilFor(false) >= 0.80f)
    }
}
