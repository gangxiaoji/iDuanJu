package app.iduanju.ui.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerAutoplayIntentTest {

    @Test
    fun freshLoadPlaysWhenForegroundAndReady() {
        assertTrue(AutoplayIntent.shouldPlayOnResume(intent = true, mediaReady = true, inForeground = true))
    }

    @Test
    fun manualPauseIntentIsNeverResurrectedOnResume() {
        // The user paused (or background/music/sleep cleared the intent): returning to the
        // screen must not restart playback even though the media is ready and in foreground.
        assertFalse(AutoplayIntent.shouldPlayOnResume(intent = false, mediaReady = true, inForeground = true))
    }

    @Test
    fun notReadyOrNotForegroundKeepsWaiting() {
        assertFalse(AutoplayIntent.shouldPlayOnResume(intent = true, mediaReady = false, inForeground = true))
        assertFalse(AutoplayIntent.shouldPlayOnResume(intent = true, mediaReady = true, inForeground = false))
        assertFalse(AutoplayIntent.shouldPlayOnResume(intent = false, mediaReady = false, inForeground = false))
    }
}
