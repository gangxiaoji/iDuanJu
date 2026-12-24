package app.iduanju.ui.detail

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Poster immersive melt: the sampled-theme wash is a background-only layer
 * behind the art foot and the compact stats area — it resolves the 1.0.85
 * hard edge without ever occupying layout height, so the synopsis below the
 * stats row keeps its compact 1.0.89 spacing (1.0.91's 176dp blend Spacer
 * pushed it down and left a large blank gap). */
class DetailPosterImmersiveTest {

    @Test
    fun backgroundStopsAreMonotonicAndEndAtPageGround() {
        for (posterH in listOf(427f, 480f, 640f, 900f)) {
            val stops = PosterContrast.posterBackgroundStops(posterH, posterStatsAreaHeight.value)
            assertEquals(8, stops.size)
            assertEquals(0f, stops.first(), 0.0001f)
            assertEquals(1f, stops.last(), 0.0001f)
            assertTrue(
                "stops must strictly increase for posterH=$posterH: $stops",
                stops.zipWithNext().all { (a, b) -> b > a },
            )
        }
    }

    @Test
    fun washCoversBelowPosterWithoutOccupyingLayoutHeight() {
        val posterH = 480.dp
        // Layout: hero is exactly the nominal poster plus the compact stats
        // area only. The colour band adds no height of its own.
        assertEquals(10.dp, posterStatsTopPadding)
        assertEquals(28.dp, posterStatsRowHeight)
        assertEquals(18.dp, posterStatsBottomPadding)
        assertEquals(56.dp, posterStatsAreaHeight)
        assertEquals(posterH + posterStatsAreaHeight, posterHeroHeight(posterH))
        assertTrue(posterHeroHeight(posterH) - posterH < 176.dp)
        // The wash itself still straddles the nominal poster bottom and lands
        // below it, inside the stats area, before melting to the ground.
        val total = posterH.value + posterStatsAreaHeight.value
        val posterBottom = posterH.value / total
        val stops = PosterContrast.posterBackgroundStops(posterH.value, posterStatsAreaHeight.value)
        assertTrue(stops[3] < posterBottom)
        assertEquals(posterBottom, stops[4], 0.0001f)
        assertEquals((posterH.value + 10f) / total, stops[5], 0.0001f)
        assertEquals((posterH.value + 42f) / total, stops[6], 0.0001f)
        assertTrue(stops[5] > posterBottom && stops[6] > stops[5] && stops[6] < 1f)
    }
}
