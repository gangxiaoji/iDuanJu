package app.iduanju.ui.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Online mid-episode stall (trickle feed): bufferedPosition creeps forward
 * forever while the playhead never moves. The old buffered-only watchdog
 * reset its 15s timer on every creep and never recovered; the tracker must
 * still fire on the playhead-stuck clock, and must not fire while the user
 * paused or just seeked.
 */
class StallProgressTrackerTest {

    private fun tick(
        t: StallProgressTracker,
        buffered: Long,
        pos: Long,
        ready: Boolean = true,
        seekHold: Boolean = false,
    ) = t.tick(bufferedMs = buffered, positionMs = pos, playWhenReady = ready, seekHoldActive = seekHold)

    @Test fun bufferedStallTriggersAfter15SecondsWithoutProgress() {
        val t = StallProgressTracker()
        assertFalse(tick(t, buffered = 10_000, pos = 5_000)) // seed
        repeat(14) { assertFalse(tick(t, buffered = 10_000, pos = 5_000)) }
        assertTrue(tick(t, buffered = 10_000, pos = 5_000))
    }

    @Test fun trickleBufferedProgressStillTriggersWhenPlayheadStuckFor30Seconds() {
        val t = StallProgressTracker()
        assertFalse(tick(t, buffered = 0, pos = 60_000)) // seed
        for (i in 1..29) {
            assertFalse("tick $i must not fire yet", tick(t, buffered = i * 2_000L, pos = 60_000))
        }
        assertTrue(tick(t, buffered = 60_000, pos = 60_000))
    }

    @Test fun playheadAdvanceResetsBothClocks() {
        val t = StallProgressTracker()
        assertFalse(tick(t, buffered = 10_000, pos = 0)) // seed
        repeat(14) { assertFalse(tick(t, buffered = 10_000, pos = 0)) }
        // Playhead finally moves: both clocks restart from here.
        assertFalse(tick(t, buffered = 10_000, pos = 20_000))
        repeat(14) { assertFalse(tick(t, buffered = 10_000, pos = 20_000)) }
        assertTrue(tick(t, buffered = 10_000, pos = 20_000))
    }

    @Test fun pausedTicksNeverTriggerAndRestartCountingOnResume() {
        val t = StallProgressTracker()
        assertFalse(tick(t, buffered = 10_000, pos = 5_000))
        repeat(40) { assertFalse(tick(t, buffered = 10_000, pos = 5_000, ready = false)) }
        repeat(14) { assertFalse(tick(t, buffered = 10_000, pos = 5_000)) }
        assertTrue(tick(t, buffered = 10_000, pos = 5_000))
    }

    @Test fun seekHoldTicksNeverTrigger() {
        val t = StallProgressTracker()
        assertFalse(tick(t, buffered = 10_000, pos = 5_000))
        repeat(40) { assertFalse(tick(t, buffered = 10_000, pos = 5_000, seekHold = true)) }
    }

    @Test fun steadyPlaybackNeverTriggers() {
        val t = StallProgressTracker()
        for (i in 0..60) {
            assertFalse(tick(t, buffered = i * 2_000L, pos = i * 2_000L))
        }
    }
}
