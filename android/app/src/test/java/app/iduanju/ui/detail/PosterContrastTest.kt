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
        assertTrue(PosterContrast.luminance(p.zoneArgb) >= 0.82f)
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
    fun zoneStopsAreMonotonicAndMeltEndsAtGround() {
        for (posterH in listOf(300f, 480f, 640f, 900f)) {
            val stops = PosterContrast.posterZoneStops(posterH, 128f)
            assertEquals(9, stops.size)
            assertEquals(0f, stops.first(), 0.0001f)
            assertEquals(1f, stops.last(), 0.0001f)
            assertTrue(
                "stops must strictly increase for posterH=$posterH: $stops",
                stops.zipWithNext().all { (a, b) -> b > a },
            )
            // Zone is solid at the nominal poster bottom; below it the extension
            // wash holds (stops 5-6) before melting into the ground (stop 8).
            val total = posterH + 128f
            assertTrue(stops[4] == posterH / total)
            assertTrue(stops[5] > posterH / total && stops[7] < 1f)
        }
        assertEquals(rgb(10, 20, 30), PosterContrast.mix(rgb(10, 20, 30), rgb(200, 210, 220), 0f))
        assertEquals(rgb(200, 210, 220), PosterContrast.mix(rgb(10, 20, 30), rgb(200, 210, 220), 1f))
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
        assertTrue("extension lum in tint band: $lum", lum >= 0.50f && lum <= 0.68f)
        assertTrue("extension much darker than page ground", lum < PosterContrast.luminance(bg))
        val r = (p.extensionArgb shr 16) and 0xFF
        val g = (p.extensionArgb shr 8) and 0xFF
        assertTrue("pink hue kept: r=$r g=$g", r > g)
        assertTrue("extension differs from near-white zone", p.extensionArgb != p.zoneArgb)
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
        assertTrue("extension lum in dark tint band: $lum", lum >= 0.16f && lum <= 0.30f)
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
        assertTrue("extension lum in dark-theme band: $lum", lum >= 0.16f && lum <= 0.30f)
        val r = (p.extensionArgb shr 16) and 0xFF
        val g = (p.extensionArgb shr 8) and 0xFF
        val b = p.extensionArgb and 0xFF
        assertTrue("warm hue kept: $r,$g,$b", r > g && g > b)
        assertReadable(p)
    }

    @Test
    fun ensureContrastKeepsReadableColourUnchanged() {
        assertEquals(PosterContrast.WHITE, PosterContrast.ensureContrast(PosterContrast.WHITE, rgb(0, 0, 0), 4.5f))
        val fixed = PosterContrast.ensureContrast(rgb(0xD5, 0x85, 0x14), rgb(0xF7, 0xF4, 0xEE), 4.5f)
        assertTrue(PosterContrast.contrastRatio(fixed, rgb(0xF7, 0xF4, 0xEE)) >= 4.5f)
    }
}
