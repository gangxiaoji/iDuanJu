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
    fun freshLoadPlaysImmediatelyInForegroundOrWithBackgroundPlay() {
        // Background-play auto-advance: the next episode must start even when
        // the screen is covered, or it sits prepared-but-paused forever.
        assertTrue(AutoplayIntent.shouldPlayNow(inForeground = true, backgroundPlay = false))
        assertTrue(AutoplayIntent.shouldPlayNow(inForeground = false, backgroundPlay = true))
        assertTrue(AutoplayIntent.shouldPlayNow(inForeground = true, backgroundPlay = true))
        assertFalse(AutoplayIntent.shouldPlayNow(inForeground = false, backgroundPlay = false))
    }

    @Test
    fun notReadyOrNotForegroundKeepsWaiting() {
        assertFalse(AutoplayIntent.shouldPlayOnResume(intent = true, mediaReady = false, inForeground = true))
        assertFalse(AutoplayIntent.shouldPlayOnResume(intent = true, mediaReady = true, inForeground = false))
        assertFalse(AutoplayIntent.shouldPlayOnResume(intent = false, mediaReady = false, inForeground = false))
    }
}
