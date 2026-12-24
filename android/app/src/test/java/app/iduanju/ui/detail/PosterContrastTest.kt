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
    fun backgroundStopsAreMonotonicAndMeltEndsAtGround() {
        for (posterH in listOf(300f, 480f, 640f, 900f)) {
            val stops = PosterContrast.posterBackgroundStops(posterH, 56f)
            assertEquals(8, stops.size)
            assertEquals(0f, stops.first(), 0.0001f)
            assertEquals(1f, stops.last(), 0.0001f)
            assertTrue(
                "stops must strictly increase for posterH=$posterH: $stops",
                stops.zipWithNext().all { (a, b) -> b > a },
            )
            // Zone is solid at the nominal poster bottom; below it the strong
            // extension lands 10 units under the poster and the soft step at
            // 75% of the compact stats area, then the ground at the hero bottom.
            val total = posterH + 56f
            assertTrue(stops[4] == posterH / total)
            assertTrue(stops[5] == (posterH + 10f) / total)
            assertTrue(stops[6] == (posterH + 42f) / total)
            assertTrue(stops[5] > posterH / total && stops[6] > stops[5] && stops[7] == 1f)
        }
        assertEquals(rgb(10, 20, 30), PosterContrast.mix(rgb(10, 20, 30), rgb(200, 210, 220), 0f))
        assertEquals(rgb(200, 210, 220), PosterContrast.mix(rgb(10, 20, 30), rgb(200, 210, 220), 1f))
    }

    @Test
    fun backgroundAtStatsRowCarriesPosterThemeNotNearWhite() {
        // 1.0.92 boss recheck: the wash must actually land on the background
        // under the title/stats content (poster bottom -> hero bottom), not
        // stop inside the poster blend. Read the exact colour at the stats
        // row centre (10dp top padding + half the 28dp chip = 24 units below
        // the poster bottom) through the same stops the UI draws.
        val posterH = 480f
        val area = 56f
        val total = posterH + area
        val stops = PosterContrast.posterBackgroundStops(posterH, area)
        val statsCenter = (posterH + 24f) / total
        val bg = rgb(0xF6, 0xF5, 0xF1)
        val groundLum = PosterContrast.luminance(bg)
        fun washColors(p: PosterTextPalette): List<Int> = listOf(
            bg, bg, p.zoneArgb, p.zoneArgb, p.zoneArgb,
            p.extensionArgb, p.extensionSoftArgb, bg,
        )
        // Light-pink poster in the light theme (the 《心野》 phone case).
        val pink = PosterContrast.paletteFor(
            sampledArgb = rgb(0xF0, 0xCB, 0xD0),
            darkTheme = false,
            pageBgArgb = bg,
            pageTextArgb = rgb(0x1A, 0x1C, 0x20),
            warmArgb = rgb(0xD5, 0x85, 0x14),
        )
        val pinkWash = PosterContrast.colorAt(stops, washColors(pink), statsCenter)
        val pinkLum = PosterContrast.luminance(pinkWash)
        assertTrue("pink wash at stats row tinted: $pinkLum", pinkLum <= groundLum - 0.28f)
        assertTrue("pink wash is not the page ground", pinkWash != bg)
        val pr = (pinkWash shr 16) and 0xFF
        val pg = (pinkWash shr 8) and 0xFF
        val pb = pinkWash and 0xFF
        assertTrue("pink wash keeps hue: $pr,$pg,$pb", pr > pg && pg >= pb)
        assertTrue("pink wash separation visible: r-g=${pr - pg}", pr - pg >= 15)
        assertTrue(
            "stats ink readable on pink wash",
            PosterContrast.contrastRatio(pink.chipValueArgb, pinkWash) >= 4.5f,
        )
        assertEquals(pink.extensionArgb, PosterContrast.colorAt(stops, washColors(pink), stops[5]))
        assertEquals(bg, PosterContrast.colorAt(stops, washColors(pink), 2f))
        // Dark poster in the light theme: wash under the stats row must carry
        // the dark sampled hue instead of the white ground, white ink on it.
        val dark = PosterContrast.paletteFor(
            sampledArgb = rgb(0x20, 0x24, 0x2E),
            darkTheme = false,
            pageBgArgb = bg,
            pageTextArgb = rgb(0x1A, 0x1C, 0x20),
            warmArgb = rgb(0xD5, 0x85, 0x14),
        )
        val darkWash = PosterContrast.colorAt(stops, washColors(dark), statsCenter)
        assertTrue("dark wash at stats row tinted: ${PosterContrast.luminance(darkWash)}", PosterContrast.luminance(darkWash) <= 0.25f)
        assertTrue("dark wash is not the page ground", darkWash != bg)
        assertTrue(
            "white stats ink readable on dark wash",
            PosterContrast.contrastRatio(PosterContrast.WHITE, darkWash) >= 4.5f,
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
