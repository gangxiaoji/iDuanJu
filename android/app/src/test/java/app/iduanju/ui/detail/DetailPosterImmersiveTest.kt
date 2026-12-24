package app.iduanju.ui.detail

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Poster immersive melt: extended art dissolves into the page ground with one long
 * gradient — no hard bottom edge, in light or dark (stops are theme-independent
 * fractions ending at the page ground colour). */
class DetailPosterImmersiveTest {

    @Test
    fun blendStopsAreMonotonicAndEndAtPageGround() {
        for (posterH in listOf(427f, 480f, 640f, 900f)) {
            val stops = posterBlendStops(posterH, posterBlendHeight.value)
            assertEquals(7, stops.size)
            assertEquals(0f, stops.first(), 0.0001f)
            assertEquals(1f, stops.last(), 0.0001f)
            assertTrue(
                "stops must strictly increase for posterH=$posterH: $stops",
                stops.zipWithNext().all { (a, b) -> b > a },
            )
        }
    }

    @Test
    fun meltZoneStraddlesNominalPosterBottom() {
        val posterH = 480f
        val total = posterH + posterBlendHeight.value
        val posterBottom = posterH / total
        val stops = posterBlendStops(posterH, posterBlendHeight.value)
        // Title shade lands inside the art, melt-to-ground stops land below it.
        assertTrue(stops[3] < posterBottom)
        assertTrue(stops[4] > posterBottom)
        assertTrue(stops[5] > stops[4])
        // Blend zone is a long melt, not a short hard fade. 1.0.91 lengthened
        // it so the sampled theme extension visibly covers the stats row area
        // below the poster instead of melting away inside a short strip.
        assertTrue(posterBlendHeight >= 160.dp)
    }
}
