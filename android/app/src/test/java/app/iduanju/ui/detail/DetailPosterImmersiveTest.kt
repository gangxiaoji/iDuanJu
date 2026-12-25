package app.iduanju.ui.detail

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Immersive poster melt (restored after 1.0.92 rejection): the art extends
 * past its nominal 3:4 box and dissolves into the page ground in one
 * continuous gradient -- the accepted 1.0.86 geometry. No colour rectangle
 * under the stats row (1.0.92), no layout-height spacer pushing the synopsis
 * down into a blank gap (1.0.91's 176dp band). */
class DetailPosterImmersiveTest {

    @Test
    fun meltStopsAreMonotonicAndEndAtGround() {
        for (posterH in listOf(300f, 480f, 640f, 900f)) {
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
    fun heroHeightIsNominalPosterPlusBlendOnly() {
        val posterH = 480.dp
        assertEquals(72.dp, posterBlendHeight)
        assertEquals(posterH + posterBlendHeight, posterHeroHeight(posterH))
        // The 1.0.91 failure was a 176dp layout band; the melt must stay a
        // compact 72dp tail so rating-to-synopsis spacing stays tight (the 96dp
        // tail left a pale middle band below the stats row, 10:22 screenshot).
        assertTrue(posterHeroHeight(posterH) - posterH < 176.dp)
        assertTrue(posterHeroHeight(posterH) - posterH <= 72.dp)
    }

    @Test
    fun meltTailStraddlesNominalPosterBottom() {
        // Zone ramp lands inside the art foot, the muted tail lands below the
        // nominal poster bottom, and the gradient ends at the page ground --
        // one continuous melt, never a rectangle with a hard bottom edge.
        for (posterH in listOf(300f, 480f, 640f, 900f)) {
            val total = posterH + posterBlendHeight.value
            val posterBottom = posterH / total
            val stops = posterBlendStops(posterH, posterBlendHeight.value)
            assertTrue("zone inside art foot: $stops", stops[3] < posterBottom)
            assertTrue("tail below poster bottom: $stops", stops[4] > posterBottom)
            assertTrue("tail well above ground end: $stops", stops[5] < 1f && stops[5] > stops[4])
        }
    }
}
