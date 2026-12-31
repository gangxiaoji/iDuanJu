package app.iduanju.ui.category

import app.iduanju.ui.search.SEARCH_HOT_LIMIT
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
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
    fun stepsForDrawLandOnTargetWithAtLeastTwoLoops() {
        for (size in listOf(2, 6, 8, 24)) {
            for (target in 0 until size) {
                val steps = wheelStepsForDraw(size, 1 % size, target)
                assertTrue(steps >= maxOf(24, size * 2))
                assertEquals(target, (1 % size + steps) % size)
            }
        }
        assertEquals(0, wheelStepsForDraw(1, 0, 0))
        assertEquals(0, wheelStepsForDraw(0, 0, 0))
    }

    @Test
    fun drawDurationGrowsWithStepsAndIsBounded() {
        assertEquals(1500, wheelDrawDurationMs(0))
        assertTrue(wheelDrawDurationMs(48) > wheelDrawDurationMs(24))
        assertEquals(3600, wheelDrawDurationMs(1000))
    }

    @Test
    fun baseIndexAndPoolIndexWrapAround() {
        assertEquals(3, wheelPoolIndexAt(wheelBaseIndex(6, 3), 6))
        assertEquals(0, wheelPoolIndexAt(wheelBaseIndex(6, 0), 6))
        assertEquals(5, wheelPoolIndexAt(-1, 6))
        assertEquals(0, wheelPoolIndexAt(12, 6))
        assertEquals(-1, wheelPoolIndexAt(3, 0))
        assertEquals(0, wheelBaseIndex(0, 0))
    }

    @Test
    fun searchHotLimitIs24() {
        assertEquals(24, SEARCH_HOT_LIMIT)
    }
}
