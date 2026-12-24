package app.iduanju.ui.detail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Boss 2026-12-25: poster-foot text (title, episode line, rating/heat/favourite
 * stats) must stay readable on dark and light posters in both themes by deriving
 * the melt zone and text colours from the sampled poster colour. */
class PosterContrastTest {

    private fun rgb(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    private fun assertReadable(p: PosterTextPalette) {
        assertTrue("title contrast", PosterContrast.contrastRatio(p.titleArgb, p.zoneArgb) >= 4.5f)
        assertTrue("meta contrast", PosterContrast.contrastRatio(p.metaArgb, p.zoneArgb) >= 4.5f)
        assertTrue("chip label contrast", PosterContrast.contrastRatio(p.chipLabelArgb, p.chipBackgroundArgb) >= 4.5f)
        assertTrue("chip value contrast", PosterContrast.contrastRatio(p.chipValueArgb, p.chipBackgroundArgb) >= 4.5f)
        assertTrue("chip rating contrast", PosterContrast.contrastRatio(p.chipRatingArgb, p.chipBackgroundArgb) >= 4.5f)
    }

    @Test
    fun darkPosterInLightThemeGetsWhiteTextOnDarkenedZone() {
        val p = PosterContrast.paletteFor(
            sampledArgb = rgb(0x20, 0x24, 0x2E),
            darkTheme = false,
            pageBgArgb = rgb(0xF7, 0xF4, 0xEE),
            pageTextArgb = rgb(0x1A, 0x1C, 0x20),
            warmArgb = rgb(0xD5, 0x85, 0x14),
        )
        assertFalse(p.darkTextOnZone)
        assertEquals(PosterContrast.WHITE, p.titleArgb)
        assertTrue(PosterContrast.luminance(p.zoneArgb) <= 0.10f)
        assertReadable(p)
    }

    @Test
    fun lightPosterInLightThemeGetsDarkTextOnLightenedZone() {
        val p = PosterContrast.paletteFor(
            sampledArgb = rgb(0xF2, 0xE7, 0xD3),
            darkTheme = false,
            pageBgArgb = rgb(0xF7, 0xF4, 0xEE),
            pageTextArgb = rgb(0x1A, 0x1C, 0x20),
            warmArgb = rgb(0xD5, 0x85, 0x14),
        )
        assertTrue(p.darkTextOnZone)
        assertEquals(PosterContrast.INK, p.titleArgb)
        // 1.0.91: the light-theme zone is a visible tint band (0.60-0.72), not
        // the old >=0.82 near-white that made the whole foot look unchanged.
        val zoneLum = PosterContrast.luminance(p.zoneArgb)
        assertTrue("zone lum in tint band: $zoneLum", zoneLum >= 0.60f && zoneLum <= 0.72f)
        assertReadable(p)
    }

    @Test
    fun lightPosterInDarkThemeStillGetsWhiteTextOnDarkenedZone() {
        val p = PosterContrast.paletteFor(
            sampledArgb = rgb(0xF2, 0xE7, 0xD3),
            darkTheme = true,
            pageBgArgb = rgb(0x0E, 0x10, 0x12),
            pageTextArgb = rgb(0xF2, 0xF3, 0xF5),
            warmArgb = rgb(0xF2, 0xB5, 0x5C),
        )
        assertFalse(p.darkTextOnZone)
        assertEquals(PosterContrast.WHITE, p.titleArgb)
        assertTrue(PosterContrast.luminance(p.zoneArgb) <= 0.10f)
        assertReadable(p)
        // Hue survives darkening: warm sample stays r > g > b.
        val r = (p.zoneArgb shr 16) and 0xFF
        val g = (p.zoneArgb shr 8) and 0xFF
        val b = p.zoneArgb and 0xFF
        assertTrue("warm hue kept: $r,$g,$b", r > g && g > b)
    }

    @Test
    fun saturatedMidtonePostersStayReadableInBothThemes() {
        for (sample in listOf(rgb(0x7A, 0x4A, 0x21), rgb(0x5B, 0x7A, 0x3A), rgb(0x3A, 0x5A, 0x7A))) {
            for (darkTheme in listOf(false, true)) {
                val p = PosterContrast.paletteFor(
                    sampledArgb = sample,
                    darkTheme = darkTheme,
                    pageBgArgb = if (darkTheme) rgb(0x0E, 0x10, 0x12) else rgb(0xF7, 0xF4, 0xEE),
                    pageTextArgb = if (darkTheme) rgb(0xF2, 0xF3, 0xF5) else rgb(0x1A, 0x1C, 0x20),
                    warmArgb = rgb(0xF2, 0xB5, 0x5C),
                )
                assertReadable(p)
            }
        }
    }

    @Test
    fun missingSampleFallsBackToPageColours() {
        val bg = rgb(0xF7, 0xF4, 0xEE)
        val text = rgb(0x1A, 0x1C, 0x20)
        val p = PosterContrast.paletteFor(null, false, bg, text, rgb(0xD5, 0x85, 0x14))
        assertEquals(bg, p.zoneArgb)
        assertEquals(text, p.titleArgb)
        assertEquals(null, p.sampledArgb)
        assertEquals(bg, p.extensionArgb)
        assertEquals(bg, p.extensionSoftArgb)
    }

    @Test
    fun wholePageWashIsSoftTintedAndMeltsTowardGround() {
        // Boss correction after 1.0.92, strengthened after the 1.0.89-1.0.91
        // "still white" rechecks: the sampled immersive colour must stay
        // clearly visible behind the whole detail page and melt smoothly
        // into the page ground toward the bottom -- never a solid block
        // with a hard lower edge, and never so weak it reads as plain white.
        val bg = rgb(0xF5, 0xF5, 0xF6)
        val ground = PosterContrast.luminance(bg)
        fun channel(argb: Int, shift: Int) = (argb shr shift) and 0xFF
        fun maxDiff(a: Int, b: Int) = maxOf(
            kotlin.math.abs(channel(a, 16) - channel(b, 16)),
            kotlin.math.abs(channel(a, 8) - channel(b, 8)),
            kotlin.math.abs(channel(a, 0) - channel(b, 0)),
        )
        val pink = PosterContrast.paletteFor(
            sampledArgb = rgb(0xF0, 0xCB, 0xD0),
            darkTheme = false,
            pageBgArgb = bg,
            pageTextArgb = rgb(0x1A, 0x1C, 0x20),
            warmArgb = rgb(0xD5, 0x85, 0x14),
        )
        val stops = PosterContrast.wholePageWashStops(pink.extensionArgb, bg)
        assertEquals(listOf(0f, 0.22f, 0.42f, 0.62f, 0.80f, 0.92f, 1f), stops.map { it.first })
        assertEquals(bg, stops.last().second)
        // Smooth melt: luminance strictly approaches the ground, no step edge.
        val lums = stops.map { PosterContrast.luminance(it.second) }
        assertTrue("wash melts toward ground: $lums", lums.zipWithNext().all { (a, b) -> b > a })
        // Top is clearly immersive colour, not a whisper of tint.
        val top = stops.first().second
        assertTrue("wash top clearly tinted vs ground: diff=${maxDiff(top, bg)}", maxDiff(top, bg) >= 30)
        assertTrue("wash keeps pink hue r>g", channel(top, 16) > channel(top, 8))
        // Bottom-quarter stop still visibly tinted, yet the synopsis ink
        // (light secondary 0x64666E) stays readable on it.
        val low = stops[4].second
        // washColorAt interpolates the same stops (hero melt ends on it).
        assertEquals(stops.first().second, PosterContrast.washColorAt(pink.extensionArgb, bg, 0f))
        assertEquals(bg, PosterContrast.washColorAt(pink.extensionArgb, bg, 1f))
        assertEquals(bg, PosterContrast.washColorAt(pink.extensionArgb, bg, 1.4f))
        assertTrue("wash low stop still tinted: diff=${maxDiff(low, bg)}", maxDiff(low, bg) >= 10)
        assertTrue(
            "secondary ink readable on low wash",
            PosterContrast.contrastRatio(rgb(0x64, 0x66, 0x6E), low) >= 4.5f,
        )
        // Primary ink stays strong on every wash stop in the light theme.
        assertTrue(
            "primary ink readable on all wash stops",
            stops.all { PosterContrast.contrastRatio(rgb(0x16, 0x18, 0x1D), it.second) >= 7f },
        )
        // Dark poster in the light theme: the wash top still carries strong hue.
        val dark = PosterContrast.paletteFor(
            sampledArgb = rgb(0x20, 0x24, 0x2E),
            darkTheme = false,
            pageBgArgb = bg,
            pageTextArgb = rgb(0x1A, 0x1C, 0x20),
            warmArgb = rgb(0xD5, 0x85, 0x14),
        )
        val dtop = PosterContrast.wholePageWashStops(dark.extensionArgb, bg).first().second
        assertTrue("dark wash top clearly tinted: diff=${maxDiff(dtop, bg)}", maxDiff(dtop, bg) >= 30)
        assertTrue("dark wash tinted below ground", PosterContrast.luminance(dtop) < ground)
        // mix endpoints stay exact.
        assertEquals(rgb(10, 20, 30), PosterContrast.mix(rgb(10, 20, 30), rgb(200, 210, 220), 0f))
        assertEquals(rgb(200, 210, 220), PosterContrast.mix(rgb(10, 20, 30), rgb(200, 210, 220), 1f))
    }

    @Test
    fun meltTailMixesCarryThemeAndMeltTowardGround() {
        // The restored immersive melt draws its lower stops as muted mixes
        // of the sampled extension toward the page ground (35% then 70%):
        // tinted just below the poster, weakening smoothly, ending exactly
        // at the ground -- the 1.0.92 rectangle and 1.0.91 white band both
        // came from breaking this chain.
        val bg = rgb(0xF5, 0xF5, 0xF6)
        val ground = PosterContrast.luminance(bg)
        val pink = PosterContrast.paletteFor(
            sampledArgb = rgb(0xF0, 0xCB, 0xD0),
            darkTheme = false,
            pageBgArgb = bg,
            pageTextArgb = rgb(0x1A, 0x1C, 0x20),
            warmArgb = rgb(0xD5, 0x85, 0x14),
        )
        val tail35 = PosterContrast.mix(pink.extensionArgb, bg, 0.35f)
        val tail70 = PosterContrast.mix(pink.extensionArgb, bg, 0.70f)
        assertTrue("tail35 tinted: ${PosterContrast.luminance(tail35)}", PosterContrast.luminance(tail35) < ground)
        assertTrue(
            "tail weakens toward ground",
            PosterContrast.luminance(tail35) < PosterContrast.luminance(tail70) && PosterContrast.luminance(tail70) < ground,
        )
        val r = (tail35 shr 16) and 0xFF
        val g = (tail35 shr 8) and 0xFF
        assertTrue("tail keeps pink hue: r=$r g=$g", r > g && r - g >= 8)
        assertTrue("tail is not the plain ground", tail35 != bg && tail70 != bg)
        // Dark poster in the light theme: tail carries the dark hue, white
        // stats ink stays readable on it.
        val dark = PosterContrast.paletteFor(
            sampledArgb = rgb(0x20, 0x24, 0x2E),
            darkTheme = false,
            pageBgArgb = bg,
            pageTextArgb = rgb(0x1A, 0x1C, 0x20),
            warmArgb = rgb(0xD5, 0x85, 0x14),
        )
        val dtail = PosterContrast.mix(dark.extensionArgb, bg, 0.35f)
        assertTrue("dark tail tinted below ground", PosterContrast.luminance(dtail) < ground)
        assertTrue("dark tail is not the plain ground", dtail != bg)
        // Stats ink sits on the chip's own solid zone background
        // (chipBackgroundArgb = zone, drawn at 0.92 alpha over the tail),
        // not directly on the gradient tail -- assert the rendered pair.
        assertTrue(
            "white stats ink readable on dark chip background",
            PosterContrast.contrastRatio(dark.chipLabelArgb, dark.chipBackgroundArgb) >= 4.5f &&
                PosterContrast.contrastRatio(PosterContrast.WHITE, dark.chipBackgroundArgb) >= 4.5f,
        )
        // Dark theme: mixes sit strictly between the extension and the dark
        // ground, so the tail melts down into the page instead of blocking.
        val darkBg = rgb(0x0E, 0x10, 0x12)
        val themed = PosterContrast.paletteFor(
            sampledArgb = rgb(0xF2, 0xE7, 0xD3),
            darkTheme = true,
            pageBgArgb = darkBg,
            pageTextArgb = rgb(0xF2, 0xF3, 0xF5),
            warmArgb = rgb(0xF2, 0xB5, 0x5C),
        )
        val ttail = PosterContrast.mix(themed.extensionArgb, darkBg, 0.35f)
        assertTrue(
            "dark-theme tail between extension and ground",
            PosterContrast.luminance(ttail) < PosterContrast.luminance(themed.extensionArgb) &&
                PosterContrast.luminance(ttail) > PosterContrast.luminance(darkBg),
        )
    }

    @Test
    fun averageBottomIgnoresTransparentPixels() {
        val avg = PosterContrast.averageBottom(listOf(rgb(100, 0, 0), rgb(0, 100, 0), 0x00112233))
        assertEquals(rgb(50, 50, 0), avg)
        assertEquals(null, PosterContrast.averageBottom(listOf(0x00112233, 0x7F112233)))
    }

    @Test
    fun hardwareBitmapConfigNeedsSoftwareCopy() {
        // Real-device crash (1.0.88, nubia NX712J): Coil returned a HARDWARE
        // bitmap and getPixel() threw. HARDWARE must take the copy path;
        // ordinary software configs must not.
        assertTrue(PosterContrast.needsSoftwareCopy("HARDWARE"))
        assertFalse(PosterContrast.needsSoftwareCopy("ARGB_8888"))
        assertFalse(PosterContrast.needsSoftwareCopy("RGB_565"))
        assertFalse(PosterContrast.needsSoftwareCopy(null))
    }

    @Test
    fun samplingFallsBackToNullWhenPixelReadThrows() {
        // Any pixel-read failure (e.g. HARDWARE getPixel) must degrade to the
        // default palette via a null sample, never propagate and crash.
        val sampled = PosterContrast.sampleBottomAverage(24, 100) { _, _ ->
            throw IllegalStateException("unable to getPixel(), pixel access is not supported on Config#HARDWARE bitmaps")
        }
        assertEquals(null, sampled)
    }

    @Test
    fun samplingReturnsNullForEmptyBitmapAndAveragesBottomBand() {
        assertEquals(null, PosterContrast.sampleBottomAverage(0, 100) { _, _ -> rgb(1, 2, 3) })
        assertEquals(null, PosterContrast.sampleBottomAverage(24, 0) { _, _ -> rgb(1, 2, 3) })
        assertEquals(
            rgb(100, 0, 0),
            PosterContrast.sampleBottomAverage(24, 100) { _, _ -> rgb(100, 0, 0) },
        )
        assertEquals(
            null,
            PosterContrast.sampleBottomAverage(24, 100) { _, _ -> 0x00112233 },
        )
    }

    @Test
    fun lightPinkPosterExtensionCarriesThemeTintBelowPoster() {
        // Boss 1.0.89 phone feedback: text readable, but below a pale-pink poster
        // everything stayed near-white. The extension must keep the sampled hue
        // in a mid luminance band instead of washing out to the page ground.
        val bg = rgb(0xF7, 0xF4, 0xEE)
        val p = PosterContrast.paletteFor(
            sampledArgb = rgb(0xF0, 0xCB, 0xD0),
            darkTheme = false,
            pageBgArgb = bg,
            pageTextArgb = rgb(0x1A, 0x1C, 0x20),
            warmArgb = rgb(0xD5, 0x85, 0x14),
        )
        assertTrue(p.darkTextOnZone)
        val lum = PosterContrast.luminance(p.extensionArgb)
        // 1.0.91 strengthened band: still visibly pink on a real phone, where
        // the old 0.50-0.68 band plus a near-white sample read as plain white.
        assertTrue("extension lum in tint band: $lum", lum >= 0.38f && lum <= 0.52f)
        assertTrue("extension much darker than page ground", lum < PosterContrast.luminance(bg) - 0.30f)
        val r = (p.extensionArgb shr 16) and 0xFF
        val g = (p.extensionArgb shr 8) and 0xFF
        assertTrue("pink hue kept: r=$r g=$g", r > g)
        assertTrue("pink separation visible: r-g=${r - g}", r - g >= 20)
        assertTrue("extension differs from near-white zone", p.extensionArgb != p.zoneArgb)
        assertTrue(
            "stats text readable on extension",
            PosterContrast.contrastRatio(p.chipValueArgb, p.extensionArgb) >= 4.5f,
        )
        // Soft step sits between the extension and the page ground.
        val softLum = PosterContrast.luminance(p.extensionSoftArgb)
        assertTrue("soft between extension and ground: $softLum", softLum > lum && softLum < PosterContrast.luminance(bg))
        assertReadable(p)
    }

    @Test
    fun darkPosterExtensionInLightThemeIsTintedWashNotWhite() {
        val bg = rgb(0xF7, 0xF4, 0xEE)
        val p = PosterContrast.paletteFor(
            sampledArgb = rgb(0x20, 0x24, 0x2E),
            darkTheme = false,
            pageBgArgb = bg,
            pageTextArgb = rgb(0x1A, 0x1C, 0x20),
            warmArgb = rgb(0xD5, 0x85, 0x14),
        )
        assertFalse(p.darkTextOnZone)
        val lum = PosterContrast.luminance(p.extensionArgb)
        assertTrue("extension lum in dark tint band: $lum", lum >= 0.10f && lum <= 0.20f)
        assertTrue("extension is not the white ground", p.extensionArgb != bg)
        val softLum = PosterContrast.luminance(p.extensionSoftArgb)
        assertTrue("soft lightens toward ground: $softLum", softLum > lum && softLum < PosterContrast.luminance(bg))
        assertReadable(p)
    }

    @Test
    fun darkThemeExtensionKeepsSampledHue() {
        val p = PosterContrast.paletteFor(
            sampledArgb = rgb(0xF2, 0xE7, 0xD3),
            darkTheme = true,
            pageBgArgb = rgb(0x0E, 0x10, 0x12),
            pageTextArgb = rgb(0xF2, 0xF3, 0xF5),
            warmArgb = rgb(0xF2, 0xB5, 0x5C),
        )
        val lum = PosterContrast.luminance(p.extensionArgb)
        assertTrue("extension lum in dark-theme band: $lum", lum >= 0.10f && lum <= 0.20f)
        val r = (p.extensionArgb shr 16) and 0xFF
        val g = (p.extensionArgb shr 8) and 0xFF
        val b = p.extensionArgb and 0xFF
        assertTrue("warm hue kept: $r,$g,$b", r > g && g > b)
        assertReadable(p)
    }

    @Test
    fun samplingAvoidsPosterBottomWhiteFade() {
        // 1.0.90 root cause: sampling 70%-100% height lands on the poster's own
        // baked-in white bottom fade. A poster that is pink above 80% height
        // and white below must sample pink, never the white strip.
        val pink = rgb(240, 203, 208)
        val sampled = PosterContrast.sampleBottomAverage(24, 100) { _, y ->
            if (y < 80) pink else rgb(250, 250, 250)
        }
        assertEquals(pink, sampled)
    }

    @Test
    fun lightPinkZoneAndExtensionAreVisiblyTintedNotNearWhite() {
        // The exact phone case (pale-pink poster, light theme): both the zone
        // under the title and the extension under the stats row must sit well
        // below the page ground luminance, with pink channel separation.
        val bg = rgb(0xF6, 0xF5, 0xF1)
        val p = PosterContrast.paletteFor(
            sampledArgb = rgb(0xF0, 0xCB, 0xD0),
            darkTheme = false,
            pageBgArgb = bg,
            pageTextArgb = rgb(0x1A, 0x1C, 0x20),
            warmArgb = rgb(0xD5, 0x85, 0x14),
        )
        val ground = PosterContrast.luminance(bg)
        assertTrue("zone tinted: ${PosterContrast.luminance(p.zoneArgb)}", PosterContrast.luminance(p.zoneArgb) <= ground - 0.18f)
        assertTrue("extension tinted: ${PosterContrast.luminance(p.extensionArgb)}", PosterContrast.luminance(p.extensionArgb) <= ground - 0.35f)
        val zr = (p.zoneArgb shr 16) and 0xFF
        val zg = (p.zoneArgb shr 8) and 0xFF
        assertTrue("zone keeps pink hue: r=$zr g=$zg", zr > zg)
        assertReadable(p)
    }

    @Test
    fun boostSaturationKeepsHueAndLeavesGreysAlone() {
        val grey = rgb(128, 128, 130)
        assertEquals(grey, PosterContrast.boostSaturation(grey, 0.38f))
        val boosted = PosterContrast.boostSaturation(rgb(200, 190, 195), 0.38f)
        val r = (boosted shr 16) and 0xFF
        val g = (boosted shr 8) and 0xFF
        val b = boosted and 0xFF
        assertTrue("boosted pink separation grows: r=$r g=$g b=$b", r - g > 10 && r >= b)
        val darkBoosted = PosterContrast.boostSaturation(rgb(0x20, 0x24, 0x2E), 0.38f)
        val dr = (darkBoosted shr 16) and 0xFF
        val dg = (darkBoosted shr 8) and 0xFF
        val db = darkBoosted and 0xFF
        assertTrue("dark blue hue kept: $dr,$dg,$db", db > dg && dg >= dr)
    }

    @Test
    fun ensureContrastKeepsReadableColourUnchanged() {
        assertEquals(PosterContrast.WHITE, PosterContrast.ensureContrast(PosterContrast.WHITE, rgb(0, 0, 0), 4.5f))
        val fixed = PosterContrast.ensureContrast(rgb(0xD5, 0x85, 0x14), rgb(0xF7, 0xF4, 0xEE), 4.5f)
        assertTrue(PosterContrast.contrastRatio(fixed, rgb(0xF7, 0xF4, 0xEE)) >= 4.5f)
    }
}
