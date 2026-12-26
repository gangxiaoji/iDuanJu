package app.iduanju.ui.theme

import androidx.compose.ui.graphics.Color
import app.iduanju.ui.components.GlassStylePref
import app.iduanju.ui.components.dockVeilFor
import app.iduanju.ui.components.glassDockFallbackAlphaFor
import app.iduanju.ui.components.glassFallbackAlphaFor
import app.iduanju.ui.components.glassVeilFloorFor
import app.iduanju.ui.components.glassVeilTintAlphaFor
import app.iduanju.ui.components.glassSheetOverlayAlphaFor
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

    // 通透度 slider (GlassStylePref.strength) must actually move the dock veil:
    // pre-fix the 0.94/0.95 dock veil was a flat floor that pinned every term to a
    // constant, so dragging changed nothing. Anchored at the designed default 0.72:
    // the value there is exactly the pre-fix constant, 0 is denser, 1 is clearer but
    // still above a readable floor.
    @Test
    fun dockVeilTintMovesWithStrengthAndKeepsReadableFloorAtMax() {
        for (dark in listOf(true, false)) {
            val veil = dockVeilFor(dark)
            val atMin = glassVeilTintAlphaFor(dark, 0f, veil)
            val atDefault = glassVeilTintAlphaFor(dark, 0.72f, veil)
            val atMax = glassVeilTintAlphaFor(dark, 1f, veil)
            assertEquals("tint at default must keep the 1.1.9 look", veil * 0.72f, atDefault, 0.001f)
            assertTrue("tint min $atMin must be denser than default $atDefault", atMin > atDefault)
            assertTrue("tint max $atMax must be clearer than default $atDefault", atMax < atDefault)
            assertTrue("tint range ${atMin - atMax} too small to see", atMin - atMax >= 0.18f)
            assertTrue("tint at max $atMax below readable floor", atMax >= 0.50f)
            var prev = Float.MAX_VALUE
            for (step in 0..20) {
                val v = glassVeilTintAlphaFor(dark, step / 20f, veil)
                assertTrue("tint must be monotonic non-increasing", v <= prev + 0.0001f)
                prev = v
            }
        }
    }

    @Test
    fun zeroVeilTintKeepsLegacyCurveAndFloorKeepsLegacyMinimum() {
        // Surfaces without a dock veil keep the original 0.44*(1-s) / 0.40*(1-s) curve.
        assertEquals(0.44f, glassVeilTintAlphaFor(true, 0f, 0f), 0.001f)
        assertEquals(0.44f * 0.28f, glassVeilTintAlphaFor(true, 0.72f, 0f), 0.001f)
        assertEquals(0f, glassVeilTintAlphaFor(true, 1f, 0f), 0.001f)
        assertEquals(0.28f, glassVeilFloorFor(0f, 0f), 0.001f)
        assertEquals(0.28f, glassVeilFloorFor(1f, 0f), 0.001f)
    }

    @Test
    fun veilFloorAndFallbackAlphasMoveWithStrength() {
        for (dark in listOf(true, false)) {
            val veil = dockVeilFor(dark)
            assertEquals(veil * 0.72f, glassVeilFloorFor(1f, veil), 0.001f)
            assertTrue("floor range too small", glassVeilFloorFor(0f, veil) - glassVeilFloorFor(1f, veil) >= 0.20f)
            assertEquals(maxOf(if (dark) 0.62f else 0.74f, veil), glassFallbackAlphaFor(dark, 0.72f, veil), 0.001f)
            assertTrue("fallback alpha at max must stay readable", glassFallbackAlphaFor(dark, 1f, veil) >= 0.65f)
            assertTrue("fallback range too small",
                glassFallbackAlphaFor(dark, 0f, veil) - glassFallbackAlphaFor(dark, 1f, veil) >= 0.20f)
            val dockDefault = if (dark) 0.902f else 0.949f
            assertEquals(dockDefault, glassDockFallbackAlphaFor(dark, 0.72f), 0.001f)
            assertTrue("dock fallback range too small",
                glassDockFallbackAlphaFor(dark, 0f) - glassDockFallbackAlphaFor(dark, 1f) >= 0.20f)
            assertTrue("dock fallback at max below readable floor", glassDockFallbackAlphaFor(dark, 1f) >= 0.62f)
        }
        // Strength is clamped on write, so a stray value can never invert the mapping.
        assertEquals(glassVeilTintAlphaFor(true, 0f, dockVeilFor(true)),
            glassVeilTintAlphaFor(true, -0.5f, dockVeilFor(true)), 0.001f)
        assertEquals(glassVeilTintAlphaFor(true, 1f, dockVeilFor(true)),
            glassVeilTintAlphaFor(true, 1.5f, dockVeilFor(true)), 0.001f)
    }

    @Test
    fun glassStrengthStateUpdatesAndClampsForLiveSliderDrags() {
        val original = GlassStylePref.strength
        try {
            GlassStylePref.updateStrength(0.35f)
            assertEquals(0.35f, GlassStylePref.strength, 0.001f)
            GlassStylePref.updateStrength(1.4f)
            assertEquals(1f, GlassStylePref.strength, 0.001f)
            GlassStylePref.updateStrength(-0.2f)
            assertEquals(0f, GlassStylePref.strength, 0.001f)
        } finally {
            GlassStylePref.updateStrength(original)
        }
    }

    @Test
    fun sheetOverlayAlphaSharesAnchoredTransparencyMapping() {
        // LIQUID + window blur: anchored at the previous default fill (0.786 at 0.72),
        // denser at 0, clearer at 1 but floored so sheet text stays readable.
        assertEquals(0.93f, glassSheetOverlayAlphaFor(0f, liquid = true, blur = true), 0.001f)
        assertEquals(0.786f, glassSheetOverlayAlphaFor(0.72f, liquid = true, blur = true), 0.001f)
        assertEquals(0.64f, glassSheetOverlayAlphaFor(1f, liquid = true, blur = true), 0.001f)
        assertTrue("sheet blur range too small",
            glassSheetOverlayAlphaFor(0f, true, true) - glassSheetOverlayAlphaFor(1f, true, true) >= 0.25f)
        assertTrue("sheet blur floor below readable veil",
            glassSheetOverlayAlphaFor(1f, true, true) >= 0.60f)
        var prev = Float.MAX_VALUE
        for (step in 0..20) {
            val v = glassSheetOverlayAlphaFor(step / 20f, liquid = true, blur = true)
            assertTrue("sheet blur alpha must be monotonic non-increasing at $step", v <= prev + 0.0001f)
            prev = v
        }
        // LIQUID without window blur: sharp page behind, so a higher floor.
        assertEquals(0.985f, glassSheetOverlayAlphaFor(0f, liquid = true, blur = false), 0.001f)
        assertEquals(0.94f, glassSheetOverlayAlphaFor(0.72f, liquid = true, blur = false), 0.001f)
        assertEquals(0.84f, glassSheetOverlayAlphaFor(1f, liquid = true, blur = false), 0.001f)
        assertTrue("sheet no-blur floor below readable veil",
            glassSheetOverlayAlphaFor(1f, true, false) >= 0.80f)
        // FROSTED ignores strength entirely (slider is hidden in that mode).
        assertEquals(0.92f, glassSheetOverlayAlphaFor(0f, liquid = false, blur = true), 0.001f)
        assertEquals(0.92f, glassSheetOverlayAlphaFor(1f, liquid = false, blur = true), 0.001f)
        assertEquals(0.985f, glassSheetOverlayAlphaFor(0.5f, liquid = false, blur = false), 0.001f)
        // Out-of-range strengths clamp to the ends.
        assertEquals(glassSheetOverlayAlphaFor(0f, true, true),
            glassSheetOverlayAlphaFor(-0.5f, true, true), 0.001f)
        assertEquals(glassSheetOverlayAlphaFor(1f, true, true),
            glassSheetOverlayAlphaFor(1.5f, true, true), 0.001f)
    }
}
