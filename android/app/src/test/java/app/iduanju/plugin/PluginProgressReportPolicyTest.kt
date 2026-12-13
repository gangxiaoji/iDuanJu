package app.iduanju.plugin

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginProgressReportPolicyTest {
    private fun playerEligible(
        isLive: Boolean = false,
        queued: Boolean = false,
        mediaReady: Boolean = true,
        playerReady: Boolean = true,
        isPlaying: Boolean = true,
        positionMs: Long = 5_000L,
        accumulatedMs: Long = 1_000L,
        force: Boolean = false,
    ) = PluginProgressReportPolicy.shouldReportFromPlayer(
        pluginId = PluginProgressReportPolicy.BILIBILI_PLUGIN_ID,
        seriesId = "BV1234567890",
        episodeId = "24680",
        isLive = isLive,
        queued = queued,
        mediaReady = mediaReady,
        playerReady = playerReady,
        isPlaying = isPlaying,
        positionMs = positionMs,
        accumulatedMs = accumulatedMs,
        force = force,
    )

    @Test fun onlyBilibiliUgcWithNumericCidIsEligible() {
        assertTrue(PluginProgressReportPolicy.isUgcIdentity("BV1234567890", "24680"))
        assertTrue(PluginProgressReportPolicy.isUgcIdentity("av12345", "24680"))
        assertFalse(PluginProgressReportPolicy.isUgcIdentity("ss99001", "24680"))
        assertFalse(PluginProgressReportPolicy.isUgcIdentity("BV1234567890", "episode-1"))
        assertFalse(PluginProgressReportPolicy.shouldReportFromPlayer(
            pluginId = "com.example.other",
            seriesId = "BV1234567890",
            episodeId = "24680",
            isLive = false,
            queued = false,
            mediaReady = true,
            playerReady = true,
            isPlaying = true,
            positionMs = 5_000L,
            accumulatedMs = 1_000L,
            force = false,
        ))
    }

    @Test fun ordinaryReportNeedsReadyMediaAndActivePlayback() {
        assertTrue(playerEligible())
        assertFalse("READY alone must not report", playerEligible(isPlaying = false))
        assertFalse("preloaded media must not report", playerEligible(mediaReady = false))
        assertFalse("not-ready player must not report", playerEligible(playerReady = false))
        assertFalse("queued content is not a playable UGC session", playerEligible(queued = true))
        assertFalse("live streams are not UGC archives", playerEligible(isLive = true))
        assertFalse("position must be positive", playerEligible(positionMs = 0L))
        assertFalse("at least one second of actual playback is required", playerEligible(accumulatedMs = 999L))
    }

    @Test fun forceOnlyFlushesAfterAtLeastOneSecondActuallyPlayed() {
        assertFalse("force does not waive the actual-play threshold", playerEligible(isPlaying = false, accumulatedMs = 999L, force = true))
        assertTrue("force may flush a previously watched second after pause/exit", playerEligible(isPlaying = false, accumulatedMs = 1_000L, force = true))
    }

    @Test fun requestRequiresLoginExplicitCapabilityValidUgcAndRealAccumulation() {
        fun eligible(
            pluginId: String = PluginProgressReportPolicy.BILIBILI_PLUGIN_ID,
            loggedIn: Boolean = true,
            capability: Boolean = true,
            seriesId: String = "BV1234567890",
            episodeId: String = "24680",
            positionMs: Long = 5_000L,
            accumulatedMs: Long = 1_000L,
        ) = PluginProgressReportPolicy.isEligibleRequest(
            pluginId, loggedIn, capability, seriesId, episodeId, 1, positionMs, accumulatedMs,
        )

        assertTrue(eligible())
        assertFalse(eligible(loggedIn = false))
        assertFalse(eligible(capability = false))
        assertFalse(eligible(pluginId = "com.example.other"))
        assertFalse(eligible(seriesId = "ss99001"))
        assertFalse(eligible(episodeId = "ep-1"))
        assertFalse(eligible(positionMs = 0L))
        assertFalse(eligible(accumulatedMs = 999L))
    }

    @Test fun reportThrottleRemainsThirtySecondsAndForceBypassesIt() {
        assertTrue(PluginProgressReportPolicy.isThrottled(30_999L, 1_000L, force = false))
        assertFalse(PluginProgressReportPolicy.isThrottled(31_000L, 1_000L, force = false))
        assertFalse(PluginProgressReportPolicy.isThrottled(2_000L, 1_000L, force = true))
        assertFalse(PluginProgressReportPolicy.isThrottled(30_000L, 0L, force = false))
    }
}
