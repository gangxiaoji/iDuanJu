package app.iduanju.ui.player

import app.iduanju.core.plugin.PluginVideo
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerDashDiagnosticsTest {
    @Test fun mpd822RepresentationRemainsDistinctFromActualRenderer844pBadge() {
        val mpd = DashMpd.render(
            DashMpdInfo(
                durationSeconds = 60.0,
                minBufferTimeSeconds = 1.5,
                video = DashMpdTrack(
                    id = "101", url = "https://video.example.net/segment?token=secret", backupUrls = emptyList(),
                    mimeType = "video/mp4", codecs = "hev1.1.6.L120.90", bandwidth = 4_000_000,
                    width = 1920, height = 822, initializationRange = "0-99", indexRange = "100-199",
                ),
                audio = DashMpdTrack(
                    id = "201", url = "https://audio.example.net/segment?token=secret", backupUrls = emptyList(),
                    mimeType = "audio/mp4", codecs = "mp4a.40.2", bandwidth = 128_000,
                    initializationRange = "0-49", indexRange = "50-99",
                ),
            ),
        )
        assertTrue(mpd.contains("<Representation id=\"101\""))
        assertTrue(mpd.contains("height=\"822\""))
        assertTrue(mpd.contains("<Representation id=\"201\""))

        val rawCid = "123456789"
        val encodedEpisodeId = PluginVideo.epVid("com.cue.bilibili", "series-safe", rawCid)
        assertTrue(PlayerDashDiagnostics.isBilibiliEpisode(encodedEpisodeId))
        val displayedBadge = TechTags.resolutionFor(1920, 844, "1080P", preferMeasuredResolution = true)
        val ordinaryBadge = TechTags.resolutionFor(1920, 844, "1080P")
        assertTrue("Bilibili structured DASH must present the measured short edge", displayedBadge == "844P")
        assertTrue("ordinary sources preserve their source quality label", ordinaryBadge == "1080P")

        // Event intentionally receives no VID/CID input: correlation uses only transient resolve ID + stream index.
        val log = PlayerDashDiagnostics.event(
            event = "first_frame",
            candidate = PlayerDashDiagnostics.candidate(2, 101, 201, 1920, 822),
            actualVideo = PlayerDashDiagnostics.ActualFormat("900", "video/mp4", "hev1.1.6.L120.90", 1920, 844),
            actualAudio = PlayerDashDiagnostics.ActualFormat("901", "audio/mp4", "mp4a.40.2", channelCount = 2, sampleRate = 48_000),
            frameOrigin = "rendered_first_frame",
            displayedBadge = displayedBadge,
            resolveId = 77L,
        )

        assertTrue(log.contains("resolve_id=77"))
        assertTrue(log.contains("stream_index=2"))
        assertTrue(log.contains("candidate_video_rep=101"))
        assertTrue(log.contains("candidate_audio_rep=201"))
        assertTrue(log.contains("candidate_video=1920x822"))
        assertTrue(log.contains("candidate_badge=822P"))
        assertTrue(log.contains("actual_video_id=900"))
        assertTrue(log.contains("actual_video=1920x844"))
        assertTrue(log.contains("actual_video_badge=844P"))
        assertTrue(log.contains("displayed_badge=844P"))
        assertTrue(log.contains("actual_audio_id=901"))
        assertTrue(log.contains("actual_audio_channels=2"))
        assertTrue(log.contains("actual_audio_sample_rate=48000"))
        assertTrue(log.contains("frame_origin=rendered_first_frame"))
        assertFalse(log.contains(rawCid))
        assertFalse(log.contains(encodedEpisodeId))
        assertFalse(log.contains("example.net"))
        assertFalse(log.contains("secret"))
    }

    @Test fun pluginExactDimensionsShowActualWidthTimesHeight() {
        assertTrue(TechTags.resolutionFor(1920, 800, "1080P", exactDimensions = true) == "1920x800")
        assertTrue(TechTags.resolutionFor(1920, 1080, "1080P", exactDimensions = true) == "1920x1080")
        assertTrue(TechTags.resolutionFor(0, 0, "1080P", exactDimensions = true) == "1080P")
        assertTrue(TechTags.resolutionFor(1920, 800, "1080P") == "1080P")
    }

    @Test fun untrustedActualFormatIdentifiersAndMimeAreNotEchoed() {
        val log = PlayerDashDiagnostics.event(
            event = "track_selection",
            candidate = PlayerDashDiagnostics.candidate(0, 1, 2, 1920, 1080),
            actualVideo = PlayerDashDiagnostics.ActualFormat("https://host/private?token=abc", "video/mp4?token=abc", "bad/value", 1920, 844),
            actualAudio = null,
        )
        assertTrue(log.contains("actual_video_id=unknown"))
        assertTrue(log.contains("actual_video_format=unknown"))
        assertFalse(log.contains("https://"))
        assertFalse(log.contains("token"))
        assertFalse(log.contains("bad/value"))
    }
}
