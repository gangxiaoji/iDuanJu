package app.iduanju.ui.category

import app.iduanju.ui.search.SEARCH_HOT_LIMIT
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import kotlin.random.Random

class CategoryWheelTest {
    @Test
    fun pickAvoidsLastWhenPossible() {
        repeat(50) { assertTrue(wheelPickIndex(8, 3, Random(3)) != 3) }
        assertEquals(0, wheelPickIndex(1, 0, Random(1)))
        assertEquals(-1, wheelPickIndex(0, -1, Random(1)))
    }

    @Test
    fun stepCountLandsOnTarget() {
        for (target in 0..7) {
            val steps = wheelStepCount(8, 2, target)
            assertTrue(steps >= 18)
            assertEquals(target, (2 + steps) % 8)
        }
        assertEquals(0, wheelStepCount(0, 0, 0))
    }

    @Test
    fun rankLabelsAreTwoDigitUpTo24() {
        assertEquals("01", rankTwoDigitLabel(1))
        assertEquals("09", rankTwoDigitLabel(9))
        assertEquals("24", rankTwoDigitLabel(24))
        assertNull(rankTwoDigitLabel(25))
        assertNull(rankTwoDigitLabel(0))
    }

    @Test
    fun spinRotationLandsOnTarget() {
        for (size in listOf(2, 6, 8, 24)) {
            for (target in 0 until size) {
                assertEquals(target, wheelIndexForRotation(wheelRotationForIndex(target, size), size))
                val from = 1 % size
                val total = wheelSpinTotalDegrees(size, from, target)
                assertTrue(total >= 720f)
                assertEquals(target, wheelIndexForRotation(wheelRotationForIndex(from, size) + total, size))
            }
        }
        assertEquals(720f, wheelSpinTotalDegrees(1, 0, 0), 0.001f)
        assertEquals(720f, wheelSpinTotalDegrees(0, 0, 0), 0.001f)
    }

    @Test
    fun settleTotalLandsExactlyFromAnyAngle() {
        // The wait-spin can be cancelled at any fractional angle; the settle
        // travel must still park the target tick exactly at the top, after
        // at least one extra full turn, from every starting angle.
        for (size in listOf(1, 2, 6, 24)) {
            for (current in listOf(0f, 37.3f, 180f, 359.9f, 723.4f, -50f, 1440f + 12.5f)) {
                for (target in 0 until size) {
                    val total = wheelSettleTotalDegrees(current, target, size, extraLoops = 1)
                    assertTrue("total $total", total >= 360f && total < 720f)
                    val landed = current + total
                    assertEquals(target, wheelIndexForRotation(landed, size))
                    val base = wheelRotationForIndex(target, size)
                    val diff = ((landed - base) % 360f + 360f) % 360f
                    assertTrue("diff $diff from $current target $target size $size", diff < 0.01f || diff > 359.99f)
                }
            }
        }
        assertEquals(360f, wheelSettleTotalDegrees(0f, 0, 0, extraLoops = 1), 0.001f)
    }

    @Test
    fun pointerTipCentredOnTopTickOuterEnd() {
        // Static pointer and rotating ticks share one spec: the tip sits on
        // the disc's vertical centre line, at the outer end of the tick
        // that parks at the top (angle -90 degrees from the disc centre).
        for (side in listOf(352f, 333f, 176f)) {
            val disc = Size(side, side)
            val tip = wheelPointerTip(disc)
            val radius = side / 2f
            assertEquals(radius, tip.x, 0.001f)
            assertEquals(radius - radius * WHEEL_TICK_OUTER_FRACTION, tip.y, 0.001f)
            assertEquals(WHEEL_TICK_OUTER_FRACTION, WHEEL_POINTER_TIP_FRACTION, 0f)
            // The tip lies at the outer end of the top tick segment:
            // y grows downward, so the outer end (smaller y) bounds the
            // segment from above and the film-tick inner end from below.
            val outerY = radius - radius * WHEEL_TICK_OUTER_FRACTION
            val innerY = radius - radius * WHEEL_FILM_TICK_INNER_FRACTION
            assertTrue(tip.y in outerY..innerY)
        }
    }

    @Test
    fun indexForRotationWraps() {
        assertEquals(0, wheelIndexForRotation(0f, 6))
        assertEquals(5, wheelIndexForRotation(60f, 6))
        assertEquals(0, wheelIndexForRotation(360f, 6))
        assertEquals(3, wheelIndexForRotation(180f, 6))
        assertEquals(-1, wheelIndexForRotation(0f, 0))
        assertEquals(0f, wheelRotationForIndex(0, 6), 0.001f)
        assertEquals(300f, wheelRotationForIndex(1, 6), 0.001f)
    }

    @Test
    fun searchHotLimitIs20() {
        assertEquals(20, SEARCH_HOT_LIMIT)
    }

    @Test
    fun nearestRotationSnapsToTick() {
        assertEquals(240f, wheelNearestRotation(235f, 6), 0.001f)
        assertEquals(240f, wheelNearestRotation(260f, 6), 0.001f)
        assertEquals(300f, wheelNearestRotation(275f, 6), 0.001f)
        assertEquals(360f, wheelNearestRotation(350f, 6), 0.001f)
        assertEquals(-60f, wheelNearestRotation(-40f, 6), 0.001f)
        for (size in listOf(2, 6, 24)) {
            for (rot in listOf(-500f, -13f, 0f, 44f, 179f, 721f)) {
                val snapped = wheelNearestRotation(rot, size)
                assertEquals(snapped, wheelNearestRotation(snapped, size), 0.001f)
            }
        }
        assertEquals(30f, wheelNearestRotation(30f, 0), 0.001f)
    }

    @Test
    fun dragRotationMovesWithFinger() {
        // Full-width drag = one loop; leftward (negative) drag advances.
        assertEquals(360f, wheelDragRotation(0f, 200f, 200f), 0.001f)
        assertEquals(-90f, wheelDragRotation(0f, -50f, 200f), 0.001f)
        assertEquals(10f, wheelDragRotation(10f, 0f, 0f), 0.001f)
        // A leftward swipe crossing one step lands on the next index.
        val step = 360f / 24
        val rot = wheelDragRotation(0f, -step * 200f / 360f, 200f)
        assertEquals(1, wheelIndexForRotation(wheelNearestRotation(rot, 24), 24))
    }

    @Test
    fun initialPickIsRandomNotAlwaysFirst() {
        val picks = (1..40).map { wheelPickIndex(24, -1, Random(it * 7919)) }
        assertTrue(picks.any { it != 0 })
    }

    @Test
    fun shuffledBatchKeepsFilmsButChangesOrder() {
        val pool = (1..8).map { "film-$it" }
        val batch = wheelShuffledBatch(pool.map { id ->
            app.iduanju.core.hongguo.HGSeries(seriesId = id, title = id)
        }, Random(42))
        assertEquals(pool.toSet(), batch.map { it.seriesId }.toSet())
        assertTrue(batch.map { it.seriesId } != pool)
        assertEquals(1, wheelShuffledBatch(pool.take(1).map { id ->
            app.iduanju.core.hongguo.HGSeries(seriesId = id, title = id)
        }).size)
    }

    @Test
    fun preferredPluginComesFromLastHomeKey() {
        val ids = listOf("com.gangxiaoji.wabihongguo", "com.example.duoduo")
        assertEquals(
            "com.gangxiaoji.wabihongguo",
            discoverPreferredPluginId("plugin:com.gangxiaoji.wabihongguo", ids),
        )
        assertEquals(null, discoverPreferredPluginId("plugin:missing", ids))
        assertEquals(null, discoverPreferredPluginId("folder:abc", ids))
        assertEquals(null, discoverPreferredPluginId(null, ids))
        assertEquals(null, discoverPreferredPluginId("", ids))
    }

    @Test
    fun angleDeltaClockwiseIsPositiveAndWraps() {
        val c = Offset(100f, 100f)
        // Top -> right is a clockwise quarter turn in screen coords.
        assertEquals(90f, wheelAngleDeltaDegrees(Offset(100f, 20f), Offset(180f, 100f), c), 0.01f)
        // Right -> top is counter-clockwise.
        assertEquals(-90f, wheelAngleDeltaDegrees(Offset(180f, 100f), Offset(100f, 20f), c), 0.01f)
        // Crossing the wrap: 350deg -> 10deg is +20 clockwise.
        val p350 = Offset(100f + 80f * kotlin.math.cos(Math.toRadians(350.0)).toFloat(), 100f + 80f * kotlin.math.sin(Math.toRadians(350.0)).toFloat())
        val p10 = Offset(100f + 80f * kotlin.math.cos(Math.toRadians(10.0)).toFloat(), 100f + 80f * kotlin.math.sin(Math.toRadians(10.0)).toFloat())
        assertEquals(20f, wheelAngleDeltaDegrees(p350, p10, c), 0.01f)
        // Near-centre jitter contributes nothing.
        assertEquals(0f, wheelAngleDeltaDegrees(Offset(102f, 100f), Offset(100f, 102f), c), 0.01f)
    }

    @Test
    fun clockwiseFingerTurnRotatesDiscClockwise() {
        // A clockwise finger turn of one step (size 24) from index 0 brings
        // the previous film's tick to the top pointer.
        val step = 360f / 24
        val rot = wheelDragRotationForAngle(0f, step)
        assertEquals(step, rot, 0.001f)
        assertEquals(23, wheelIndexForRotation(wheelNearestRotation(rot, 24), 24))
        // Counter-clockwise one step brings the next film to the top.
        val rotCc = wheelDragRotationForAngle(0f, -step)
        assertEquals(1, wheelIndexForRotation(wheelNearestRotation(rotCc, 24), 24))
    }

    @Test
    fun tickCountIsPoolMultipleSoParkedTickAligns() {
        for (size in 1..24) {
            val count = wheelTickCount(size)
            assertEquals(0, count % size)
            assertTrue(count >= 36)
        }
        assertEquals(36, wheelTickCount(0))
    }

    @Test
    fun coverFallsBackToFirstUsablePoolCover() {
        val blank = app.iduanju.core.hongguo.HGSeries(seriesId = "b", title = "blank", cover = "")
        val first = app.iduanju.core.hongguo.HGSeries(seriesId = "a", title = "first", cover = "http://x/a.jpg")
        val second = app.iduanju.core.hongguo.HGSeries(seriesId = "c", title = "second", cover = "http://x/c.jpg")
        val pool = listOf(first, blank, second)
        assertEquals("a", wheelCoverSeries(pool, blank).seriesId)
        assertEquals("c", wheelCoverSeries(pool, second).seriesId)
        assertEquals("b", wheelCoverSeries(listOf(blank), blank).seriesId)
    }

    @Test
    fun readyCoverIndicesOnlyLoadedCovers() {
        fun film(id: String, cover: String) =
            app.iduanju.core.hongguo.HGSeries(seriesId = id, title = id, cover = cover)
        val pool = listOf(film("a", "cov-a"), film("b", "cov-b"), film("c", "cov-c"), film("d", "cov-d"))
        val ready = setOf("cov-b", "cov-d")
        assertEquals(listOf(1, 3), wheelReadyCoverIndices(pool, ready))
        // The initial pick is restricted to confirmed-loaded covers.
        repeat(50) { assertTrue(wheelPickIndexFrom(listOf(1, 3), Random(it)) in listOf(1, 3)) }
        assertEquals(-1, wheelPickIndexFrom(emptyList()))
        assertEquals(emptyList<Int>(), wheelReadyCoverIndices(pool, emptySet()))
    }

    @Test
    fun coverReadyUsesDisplayFallbackCover() {
        fun film(id: String, cover: String) =
            app.iduanju.core.hongguo.HGSeries(seriesId = id, title = id, cover = cover)
        val blank = film("b", "")
        val first = film("a", "cov-a")
        val second = film("c", "cov-c")
        val pool = listOf(first, blank, second)
        // Blank item displays the first usable cover: ready iff that one loaded.
        assertTrue(wheelCoverReady(pool, blank, setOf("cov-a")))
        assertTrue(!wheelCoverReady(pool, blank, setOf("cov-c")))
        assertTrue(wheelCoverReady(pool, second, setOf("cov-c")))
        assertTrue(!wheelCoverReady(pool, second, setOf("cov-a")))
        assertEquals("cov-a", wheelDisplayCover(pool, blank))
        assertEquals(listOf(0, 1), wheelReadyCoverIndices(pool, setOf("cov-a")))
    }

    @Test
    fun poolKeyAndWarmOrderAndInitializeOnce() {
        assertEquals("pid|", wheelPoolKey("pid", emptyList()))
        assertEquals("pid|a,b", wheelPoolKey("pid", listOf("b", "a")))
        assertEquals(listOf("cur", "x", "y"), wheelWarmCandidateIds("cur", listOf("x", "cur", "y")))
        assertEquals(listOf("x", "y"), wheelWarmCandidateIds(null, listOf("x", "y")))
        assertTrue(wheelShouldInitialize(null, "k"))
        assertTrue(wheelShouldInitialize("old", "k"))
        assertEquals(false, wheelShouldInitialize("k", "k"))
    }

    @Test
    fun freshBatchExcludesPreviousBatchWhenCatalogueIsLarge() {
        fun film(i: Int) = app.iduanju.core.hongguo.HGSeries(seriesId = "film-$i", title = "Film $i", cover = "cov-$i")
        val candidates = (1..100).map(::film)
        val previous = (1..24).map { "film-$it" }.toSet()
        repeat(20) { seed ->
            val batch = selectWheelBatch(candidates, previous, 24, Random(seed * 31 + 7))
            assertEquals(24, batch.size)
            assertTrue(batch.none { it.seriesId in previous })
            assertEquals(24, batch.map { it.seriesId }.toSet().size)
        }
        // Later-ranked films are reachable across batches.
        val seenLater = (1..40).flatMap { seed ->
            selectWheelBatch(candidates, previous, 24, Random(seed * 977)).map { it.seriesId.removePrefix("film-").toInt() }
        }.toSet()
        assertTrue(seenLater.any { it > 24 })
        assertTrue(seenLater.size > 40)
    }

    @Test
    fun freshBatchFillsFromPreviousOnlyWhenFreshRunOut() {
        fun film(i: Int) = app.iduanju.core.hongguo.HGSeries(seriesId = "film-$i", title = "Film $i")
        val candidates = (1..10).map(::film)
        val previous = (1..8).map { "film-$it" }.toSet()
        val batch = selectWheelBatch(candidates, previous, 24, Random(5))
        assertEquals(10, batch.size)
        assertTrue(batch.map { it.seriesId }.containsAll(listOf("film-9", "film-10")))
        assertEquals(emptyList<app.iduanju.core.hongguo.HGSeries>(), selectWheelBatch(emptyList(), previous, 24, Random(5)))
        assertEquals(emptyList<app.iduanju.core.hongguo.HGSeries>(), selectWheelBatch(candidates, previous, 0, Random(5)))
    }

    @Test
    fun randomOffsetsArePageAlignedAndCoverDeepRanges() {
        repeat(30) { seed ->
            val offsets = wheelRandomOffsets(1000, 24, 5, Random(seed * 131 + 1))
            assertTrue(offsets.isNotEmpty())
            assertTrue(offsets.all { it in 0 until 1000 && it % 24 == 0 })
            assertEquals(offsets.size, offsets.toSet().size)
        }
        assertEquals(listOf(0), wheelRandomOffsets(10, 24, 5, Random(1)))
        assertEquals(emptyList<Int>(), wheelRandomOffsets(0, 24, 5, Random(1)))
        // Deep offsets actually occur over many draws.
        val deep = (1..60).flatMap { wheelRandomOffsets(2400, 24, 5, Random(it * 17)) }
        assertTrue(deep.any { it >= 1000 })
    }

    @Test
    fun revealGateNeedsBothSidesSettled() {
        assertTrue(wheelRevealReady(wheelReady = true, wheelSettled = false, gridReady = true))
        assertTrue(!wheelRevealReady(wheelReady = true, wheelSettled = false, gridReady = false))
        assertTrue(!wheelRevealReady(wheelReady = false, wheelSettled = false, gridReady = true))
        assertTrue(wheelRevealReady(wheelReady = false, wheelSettled = true, gridReady = true))
        assertTrue(!wheelRevealReady(wheelReady = false, wheelSettled = true, gridReady = false))
        assertTrue(wheelGridReady(hasItems = true, loadFinished = false))
        assertTrue(wheelGridReady(hasItems = false, loadFinished = true))
        assertTrue(!wheelGridReady(hasItems = false, loadFinished = false))
    }
}

