package app.iduanju.ui.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerPipAutoEnterTest {

    @Test
    fun autoEnterOnlyWhenSwitchOnAndPlaying() {
        assertTrue(shouldAutoEnterPip(autoPipEnabled = true, isPlaying = true))
    }

    @Test
    fun switchOffNeverAutoEntersEvenWhilePlaying() {
        assertFalse(shouldAutoEnterPip(autoPipEnabled = false, isPlaying = true))
    }

    @Test
    fun pausedPlayerDoesNotAutoEnter() {
        assertFalse(shouldAutoEnterPip(autoPipEnabled = true, isPlaying = false))
        assertFalse(shouldAutoEnterPip(autoPipEnabled = false, isPlaying = false))
    }
}
