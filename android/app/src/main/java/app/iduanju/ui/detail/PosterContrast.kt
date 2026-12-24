package app.iduanju.ui.detail

import kotlin.math.pow
import kotlin.math.roundToInt

/** Poster-foot dynamic palette (boss, 2026-12-25): derive the melt into the
 * page ground and the title/meta/stats text colours from the poster's own
 * bottom-band colour instead of a fixed white/black scrim. The sampled
 * colour is normalised to a zone colour pushed to a luminance extreme
 * (very dark -> white text, very light -> dark ink) by blending toward
 * black/white while keeping the poster hue, so zone -> page-ground stays
 * continuous in both themes and every chosen text colour clears contrast
 * against the zone it sits on. Pure ARGB logic, unit-tested. */
data class PosterTextPalette(
    val zoneArgb: Int,
    val titleArgb: Int,
    val metaArgb: Int,
    val chipBackgroundArgb: Int,
    val chipLabelArgb: Int,
    val chipValueArgb: Int,
    val chipRatingArgb: Int,
    val extensionArgb: Int,
    val extensionSoftArgb: Int,
    val darkTextOnZone: Boolean,
    val sampledArgb: Int?,
)

object PosterContrast {

    val INK: Int = 0xFF16181D.toInt()
    val WHITE: Int = 0xFFFFFFFF.toInt()
    private val BLACK: Int = 0xFF000000.toInt()

    private const val DARK_ZONE_MAX_LUMINANCE = 0.10f
    private const val DARK_TEXT_SAMPLE_MIN_LUMINANCE = 0.28f
    // Extension wash below the poster (boss 2026-12-25 follow-up on 1.0.89,
    // strengthened on 1.0.90 phone recheck "still the same"): a light-pink
    // poster sampled at its own white bottom fade normalises to near-white,
    // so the extension now starts from a saturation-boosted sample and sits
    // in a clearly tinted luminance band, and the soft step only mixes 18%
    // toward the page ground. It must read as poster colour on the phone,
    // not as another shade of white.
    private const val LIGHT_EXTENSION_MIN_LUMINANCE = 0.38f
    private const val LIGHT_EXTENSION_MAX_LUMINANCE = 0.52f
    private const val DARK_EXTENSION_MIN_LUMINANCE = 0.10f
    private const val DARK_EXTENSION_MAX_LUMINANCE = 0.20f
    private const val EXTENSION_SOFT_MIX = 0.18f
    // Zone under the title/meta in light theme: tinted but still light enough
    // for ink text (contrast >10), instead of the old >=0.82 near-white zone.
    private const val LIGHT_ZONE_MIN_LUMINANCE_BAND = 0.60f
    private const val LIGHT_ZONE_MAX_LUMINANCE_BAND = 0.72f
    private const val THEME_MIN_SATURATION = 0.38f

    private fun srgbToLinear(c: Float): Float =
        if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)

    fun luminance(argb: Int): Float {
        val r = srgbToLinear(((argb shr 16) and 0xFF) / 255f)
        val g = srgbToLinear(((argb shr 8) and 0xFF) / 255f)
        val b = srgbToLinear((argb and 0xFF) / 255f)
        return 0.2126f * r + 0.7152f * g + 0.0722f * b
    }

    fun contrastRatio(a: Int, b: Int): Float {
        val hi = maxOf(luminance(a), luminance(b))
        val lo = minOf(luminance(a), luminance(b))
        return (hi + 0.05f) / (lo + 0.05f)
    }

    fun blendToward(color: Int, toward: Int, amount: Float): Int {
        val t = amount.coerceIn(0f, 1f)
        fun ch(shift: Int): Int {
            val from = (color shr shift) and 0xFF
            val to = (toward shr shift) and 0xFF
            return (from + (to - from) * t).toInt().coerceIn(0, 255)
        }
        val alpha = (color ushr 24) and 0xFF
        return (alpha shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    fun mix(a: Int, b: Int, fraction: Float): Int = blendToward(a, b, fraction)

    /** Whole-page detail wash stops (fraction -> ARGB): the sampled immersive
     * colour stays clearly present behind the upper page, then melts smoothly
     * into the page ground toward the bottom -- visible tint without the
     * abrupt rectangle edge 1.0.92 drew, and strong enough at the bottom
     * quarter to still read as poster colour (the 1.0.89-1.0.91 "still
     * white" failure was mixes at 62%/85% over a near-white zone). Fractions
     * are mix strengths toward the ground: 35% at the top, 60% mid-page,
     * 85% near the bottom, exact ground at the end. */
    /** Absolute content length (dp) over which the whole-page wash melts
     * from poster colour into the page ground. The wash is anchored to the
     * scrolling content (not the viewport), so the synopsis/buttons/tags/
     * episode rows keep a continuous, slowly weakening tint with no seam
     * wherever the scroll position happens to be. */
    const val WASH_LENGTH_DP: Float = 1800f

    private val WASH_MIXES: List<Pair<Float, Float>> = listOf(
        0f to 0.25f,
        0.22f to 0.40f,
        0.42f to 0.55f,
        0.62f to 0.68f,
        0.80f to 0.80f,
        0.92f to 0.90f,
        1f to 1f,
    )

    fun wholePageWashStops(extensionArgb: Int, pageBgArgb: Int): List<Pair<Float, Int>> =
        WASH_MIXES.map { (fraction, mixAmount) -> fraction to mix(extensionArgb, pageBgArgb, mixAmount) }

    /** Exact wash colour at [fraction] of the wash length, interpolated
     * between stops. The poster-hero melt ends on this colour at the hero
     * box bottom, so hero and body below share one continuous gradient. */
    fun washColorAt(extensionArgb: Int, pageBgArgb: Int, fraction: Float): Int {
        val f = fraction.coerceIn(0f, 1f)
        val stops = wholePageWashStops(extensionArgb, pageBgArgb)
        for (i in 0 until stops.lastIndex) {
            val (f0, c0) = stops[i]
            val (f1, c1) = stops[i + 1]
            if (f in f0..f1) {
                val t = if (f1 > f0) ((f - f0) / (f1 - f0)).coerceIn(0f, 1f) else 0f
                return mix(c0, c1, t)
            }
        }
        return pageBgArgb
    }

    /** Keep [fg] if it already clears [minRatio] vs [bg]; else blend it toward
     * white (when lighter than bg) or black (darker) in 5% steps until it does. */
    fun ensureContrast(fg: Int, bg: Int, minRatio: Float): Int {
        if (contrastRatio(fg, bg) >= minRatio) return fg
        val toward = if (luminance(fg) >= luminance(bg)) WHITE else BLACK
        var best = fg
        var bestRatio = contrastRatio(fg, bg)
        var step = 0.05f
        while (step <= 0.95f) {
            val candidate = blendToward(fg, toward, step)
            val ratio = contrastRatio(candidate, bg)
            if (ratio > bestRatio) {
                best = candidate
                bestRatio = ratio
            }
            if (ratio >= minRatio) return candidate
            step += 0.05f
        }
        return best
    }

    /** Average opaque ARGB pixels; null when none are usable. */
    fun averageBottom(pixels: List<Int>): Int? {
        var rSum = 0L
        var gSum = 0L
        var bSum = 0L
        var n = 0L
        for (p in pixels) {
            if (((p ushr 24) and 0xFF) < 128) continue
            rSum += (p shr 16) and 0xFF
            gSum += (p shr 8) and 0xFF
            bSum += p and 0xFF
            n++
        }
        if (n == 0L) return null
        val r = (rSum / n).toInt()
        val g = (gSum / n).toInt()
        val b = (bSum / n).toInt()
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    /** True when [configName] denotes a HARDWARE bitmap, whose pixels cannot
     * be read with getPixel() (throws IllegalStateException on devices such as
     * nubia NX712J); such bitmaps must be copied to a software bitmap first. */
    fun needsSoftwareCopy(configName: String?): Boolean = configName == "HARDWARE"

    /** Sample the mid-lower band (24x10 grid from 52% to 76% height) through
     * [pixelAt] and average it. The band deliberately stops above the bottom
     * quarter: most posters bake their own fade-to-white (or the title art)
     * into the bottom edge, and sampling that strip (the old 70%-100% band)
     * yields near-white for light posters no matter how the colour is later
     * normalised — that is why 1.0.90 still looked unchanged on the phone.
     * Returns null for empty bitmaps or when any pixel read fails, so callers
     * fall back to the default page-colour palette instead of crashing. */
    fun sampleBottomAverage(width: Int, height: Int, pixelAt: (Int, Int) -> Int): Int? {
        if (width <= 0 || height <= 0) return null
        return try {
            val cols = 24
            val rows = 10
            val y0 = (height * 0.52f).toInt().coerceIn(0, height - 1)
            val y1 = (height * 0.76f).toInt().coerceIn(y0, height - 1)
            val pixels = ArrayList<Int>(cols * rows)
            for (r in 0 until rows) {
                val y = (y0 + (y1 - y0) * r / (rows - 1)).coerceIn(0, height - 1)
                for (col in 0 until cols) {
                    val x = (width * (col + 0.5f) / cols).toInt().coerceIn(0, width - 1)
                    pixels += pixelAt(x, y)
                }
            }
            averageBottom(pixels)
        } catch (e: Exception) {
            null
        }
    }

    /** Raise HSL saturation to at least [minSaturation] (capped at 0.65),
     * keeping hue and lightness, so a pale sampled tint stays recognisably
     * coloured when normalised. Near-grey samples (channel spread < 8) are
     * left alone instead of inventing a hue. */
    fun boostSaturation(color: Int, minSaturation: Float): Int {
        val r = ((color shr 16) and 0xFF) / 255f
        val g = ((color shr 8) and 0xFF) / 255f
        val b = (color and 0xFF) / 255f
        val maxC = maxOf(r, g, b)
        val minC = minOf(r, g, b)
        val d = maxC - minC
        if (d * 255f < 8f) return color
        val l = (maxC + minC) / 2f
        val s0 = d / (1f - kotlin.math.abs(2f * l - 1f))
        if (s0 >= minSaturation) return color
        val s = minSaturation.coerceAtMost(0.65f)
        val hd = when (maxC) {
            r -> ((g - b) / d) % 6f
            g -> ((b - r) / d) + 2f
            else -> ((r - g) / d) + 4f
        }
        val hDeg = (hd * 60f + 360f) % 360f
        val c = (1f - kotlin.math.abs(2f * l - 1f)) * s
        val x = c * (1f - kotlin.math.abs((hDeg / 60f) % 2f - 1f))
        val m = l - c / 2f
        val h60 = hDeg / 60f
        val (rr, gg, bb) = when {
            h60 < 1f -> Triple(c, x, 0f)
            h60 < 2f -> Triple(x, c, 0f)
            h60 < 3f -> Triple(0f, c, x)
            h60 < 4f -> Triple(0f, x, c)
            h60 < 5f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        fun ch(v: Float): Int = ((v + m).coerceIn(0f, 1f) * 255f).toInt().coerceIn(0, 255)
        val alpha = (color ushr 24) and 0xFF
        return (alpha shl 24) or (ch(rr) shl 16) or (ch(gg) shl 8) or ch(bb)
    }

    private fun adjustLuminance(color: Int, toward: Int, meets: (Float) -> Boolean): Int {
        if (meets(luminance(color))) return color
        var step = 0.05f
        while (step <= 1f) {
            val candidate = blendToward(color, toward, step)
            if (meets(luminance(candidate))) return candidate
            step += 0.05f
        }
        return blendToward(color, toward, 1f)
    }

    /** Bring [color] into the [min]..[max] luminance band by blending toward
     * white (too dark) or black (too light) in 5% steps, keeping the hue. */
    private fun adjustToLuminanceRange(color: Int, min: Float, max: Float): Int {
        val lum = luminance(color)
        return when {
            lum > max -> adjustLuminance(color, BLACK) { it <= max }
            lum < min -> adjustLuminance(color, WHITE) { it >= min }
            else -> color
        }
    }

    fun paletteFor(
        sampledArgb: Int?,
        darkTheme: Boolean,
        pageBgArgb: Int,
        pageTextArgb: Int,
        warmArgb: Int,
    ): PosterTextPalette {
        if (sampledArgb == null) {
            val zone = pageBgArgb
            return PosterTextPalette(
                zoneArgb = zone,
                titleArgb = pageTextArgb,
                metaArgb = pageTextArgb,
                chipBackgroundArgb = zone,
                chipLabelArgb = pageTextArgb,
                chipValueArgb = pageTextArgb,
                chipRatingArgb = ensureContrast(warmArgb, zone, 4.5f),
                extensionArgb = zone,
                extensionSoftArgb = zone,
                darkTextOnZone = luminance(zone) >= 0.5f,
                sampledArgb = null,
            )
        }
        val sampled = (sampledArgb and 0x00FFFFFF.toInt()) or (0xFF shl 24)
        val darkText = !darkTheme && luminance(sampled) >= DARK_TEXT_SAMPLE_MIN_LUMINANCE
        val themed = boostSaturation(sampled, THEME_MIN_SATURATION)
        val zone = if (darkText) {
            adjustToLuminanceRange(themed, LIGHT_ZONE_MIN_LUMINANCE_BAND, LIGHT_ZONE_MAX_LUMINANCE_BAND)
        } else {
            adjustLuminance(themed, BLACK) { it <= DARK_ZONE_MAX_LUMINANCE }
        }
        val title = if (darkText) INK else WHITE
        val chipValue = if (darkText) {
            if (contrastRatio(pageTextArgb, zone) >= 7f) pageTextArgb else INK
        } else {
            WHITE
        }
        val extension = if (darkText) {
            adjustToLuminanceRange(themed, LIGHT_EXTENSION_MIN_LUMINANCE, LIGHT_EXTENSION_MAX_LUMINANCE)
        } else {
            adjustToLuminanceRange(themed, DARK_EXTENSION_MIN_LUMINANCE, DARK_EXTENSION_MAX_LUMINANCE)
        }
        val extensionSoft = mix(extension, pageBgArgb, EXTENSION_SOFT_MIX)
        return PosterTextPalette(
            zoneArgb = zone,
            titleArgb = title,
            metaArgb = title,
            chipBackgroundArgb = zone,
            chipLabelArgb = title,
            chipValueArgb = chipValue,
            chipRatingArgb = ensureContrast(warmArgb, zone, 4.5f),
            extensionArgb = extension,
            extensionSoftArgb = extensionSoft,
            darkTextOnZone = darkText,
            sampledArgb = sampled,
        )
    }


    /** Interpolate the ARGB colour at [fraction] through paired [stops] and
     * [colors] (same length, stops ascending). Fractions outside the stop
     * range clamp to the end colours; a zero-length segment returns its end
     * colour. Dimensionless counterpart of Brush.verticalGradient, used by
     * the regression tests to read the exact colour under the stats row. */
    fun colorAt(stops: List<Float>, colors: List<Int>, fraction: Float): Int {
        val n = minOf(stops.size, colors.size)
        if (n == 0) return 0
        val f = if (fraction.isNaN()) stops.first() else fraction.coerceIn(stops.first(), stops.last())
        if (f <= stops.first()) return colors.first()
        if (f >= stops.last()) return colors[n - 1]
        for (i in 0 until n - 1) {
            val start = stops[i]
            val end = stops[i + 1]
            if (f > end) continue
            if (end <= start) return colors[i + 1]
            val t = ((f - start) / (end - start)).coerceIn(0f, 1f)
            fun channel(shift: Int): Int {
                val from = (colors[i] shr shift) and 0xFF
                val to = (colors[i + 1] shr shift) and 0xFF
                return (from + (to - from) * t).roundToInt().coerceIn(0, 255)
            }
            return (channel(24) shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
        }
        return colors[n - 1]
    }
}
