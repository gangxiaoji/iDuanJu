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
}
