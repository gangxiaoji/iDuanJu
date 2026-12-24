package app.iduanju.ui.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerPipAutoEnterTest {

    @Test
    fun autoEnterOnlyWhenSwitchOnAndPlaying() {
        assertTrue(shouldAutoEnterPip(autoPipEnabled = true, isPlaying = true, playbackWanted = false))
    }

    @Test
    fun switchOffNeverAutoEntersEvenWhilePlaying() {
        assertFalse(shouldAutoEnterPip(autoPipEnabled = false, isPlaying = true, playbackWanted = false))
    }

    @Test
    fun bufferingWithPlaybackIntentStillAutoEnters() {
        // 继续观看续播：跳转/缓冲瞬间 isPlaying 为假，但播放意愿还在，应当自动进画中画。
        assertTrue(shouldAutoEnterPip(autoPipEnabled = true, isPlaying = false, playbackWanted = true))
    }

    @Test
    fun switchOffBlocksBufferedAutoEnter() {
        assertFalse(shouldAutoEnterPip(autoPipEnabled = false, isPlaying = false, playbackWanted = true))
    }

    @Test
    fun inlinePipOnlyNeedsPipAndInlinePlayer() {
        assertTrue(inlinePipOnly(inPip = true, inlinePlayerPresent = true))
    }

    @Test
    fun inlinePipOnlyStaysOffOutsidePipOrWithoutInlinePlayer() {
        assertFalse(inlinePipOnly(inPip = false, inlinePlayerPresent = true))
        assertFalse(inlinePipOnly(inPip = true, inlinePlayerPresent = false))
        assertFalse(inlinePipOnly(inPip = false, inlinePlayerPresent = false))
    }

    @Test
    fun pausedPlayerDoesNotAutoEnter() {
        // 手动暂停清掉播放意愿：isPlaying 与 playbackWanted 同为假时不自动进。
        assertFalse(shouldAutoEnterPip(autoPipEnabled = true, isPlaying = false, playbackWanted = false))
        assertFalse(shouldAutoEnterPip(autoPipEnabled = false, isPlaying = false, playbackWanted = false))
    }
}
