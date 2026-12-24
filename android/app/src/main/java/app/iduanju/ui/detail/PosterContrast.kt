package app.iduanju.ui.detail

import kotlin.math.pow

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
    private const val LIGHT_ZONE_MIN_LUMINANCE = 0.82f
    private const val DARK_TEXT_SAMPLE_MIN_LUMINANCE = 0.28f
    // Extension wash below the poster (boss 2026-12-25 follow-up on 1.0.89):
    // the sampled hue carried downward must stay visibly tinted instead of
    // washing out to the near-white page ground, so it is normalised into a
    // mid luminance band (never the extreme zone luminance used for text).
    private const val LIGHT_EXTENSION_MIN_LUMINANCE = 0.50f
    private const val LIGHT_EXTENSION_MAX_LUMINANCE = 0.68f
    private const val DARK_EXTENSION_MIN_LUMINANCE = 0.16f
    private const val DARK_EXTENSION_MAX_LUMINANCE = 0.30f
    private const val EXTENSION_SOFT_MIX = 0.55f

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

    /** Sample the bottom band (24x10 grid from 70% height) through [pixelAt]
     * and average it. Returns null for empty bitmaps or when any pixel read
     * fails, so callers fall back to the default page-colour palette instead
     * of crashing the detail page. */
    fun sampleBottomAverage(width: Int, height: Int, pixelAt: (Int, Int) -> Int): Int? {
        if (width <= 0 || height <= 0) return null
        return try {
            val cols = 24
            val rows = 10
            val y0 = (height * 0.70f).toInt().coerceIn(0, height - 1)
            val pixels = ArrayList<Int>(cols * rows)
            for (r in 0 until rows) {
                val y = (y0 + (height - 1 - y0) * r / (rows - 1)).coerceIn(0, height - 1)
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
        val zone = if (darkText) {
            adjustLuminance(sampled, WHITE) { it >= LIGHT_ZONE_MIN_LUMINANCE }
        } else {
            adjustLuminance(sampled, BLACK) { it <= DARK_ZONE_MAX_LUMINANCE }
        }
        val title = if (darkText) INK else WHITE
        val chipValue = if (darkText) {
            if (contrastRatio(pageTextArgb, zone) >= 7f) pageTextArgb else INK
        } else {
            WHITE
        }
        val extension = if (darkText) {
            adjustToLuminanceRange(sampled, LIGHT_EXTENSION_MIN_LUMINANCE, LIGHT_EXTENSION_MAX_LUMINANCE)
        } else {
            adjustToLuminanceRange(sampled, DARK_EXTENSION_MIN_LUMINANCE, DARK_EXTENSION_MAX_LUMINANCE)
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

    /** Gradient stop fractions for the immersive poster melt with the dynamic
     * zone: 9 stops, strictly increasing, ending at the page ground.
     * Layout: top shade, clear art, zone ramp inside the poster foot, solid
     * zone at the nominal poster bottom, then the sampled-theme extension
     * wash held below the poster (strong, then soft) before melting into the
     * page ground across the blend — the area under the poster keeps the
     * poster hue instead of snapping to near-white. */
    fun posterZoneStops(posterHeight: Float, blendHeight: Float): List<Float> {
        val total = (posterHeight + blendHeight).coerceAtLeast(1f)
        return listOf(
            0f,
            0.20f,
            posterHeight * 0.62f / total,
            posterHeight * 0.82f / total,
            posterHeight / total,
            (posterHeight + blendHeight * 0.32f) / total,
            (posterHeight + blendHeight * 0.58f) / total,
            (posterHeight + blendHeight * 0.82f) / total,
            1f,
        )
    }
}
