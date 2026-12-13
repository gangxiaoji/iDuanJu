package app.iduanju.ui.player

import app.iduanju.core.hongguo.HGDashInfo
import app.iduanju.core.hongguo.HGDashTrack
import app.iduanju.core.hongguo.HGStream
import app.iduanju.core.hongguo.HGStreamKind
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EpisodeCacheDashRoutingTest {
    private val videoTrack = HGDashTrack(
        id = 1,
        url = "https://video.example.net/video.m4s",
        mimeType = "video/mp4",
        codecs = "avc1.640028",
        bandwidth = 4_000_000,
        width = 1920,
        height = 1080,
        initializationRange = "0-999",
        indexRange = "1000-1999",
    )
    private val audioTrack = HGDashTrack(
        id = 2,
        url = "https://audio.example.net/audio.m4s",
        mimeType = "audio/mp4",
        codecs = "mp4a.40.2",
        bandwidth = 128_000,
        initializationRange = "0-499",
        indexRange = "500-999",
    )
    private val structuredDash = HGStream(
        streamId = "dash",
        quality = "1080P",
        url = videoTrack.url,
        kind = HGStreamKind.dash,
        dash = HGDashInfo(duration = 60.0, minBufferTime = 1.5, video = videoTrack, audio = audioTrack),
    )

    @Test fun structuredDualTrackDashUsesTheSamePipelineForMultiplePluginIdsAndResolutions() {
        for (pluginId in listOf("com.cue.bilibili", "com.example.provider", "org.community.source")) {
            for (height in listOf(720, 1080, 1440)) {
                val stream = structuredDash.copy(dash = structuredDash.dash!!.copy(video = videoTrack.copy(height = height)))
                val vid = "plugin:$pluginId:series:episode"
                assertTrue("$pluginId $height p must use the structured DASH renderer", EpisodeCache.usesStructuredDashPipeline(vid, stream))
                assertTrue("$pluginId $height p must keep per-hop HTTPS DASH networking", EpisodeCache.usesStrictDashNetwork(vid, stream))
            }
        }
    }

    @Test fun ordinaryAndUnstructuredStreamsStayOnTheirExistingRoutes() {
        assertFalse(
            "non-plugin streams do not enter the plugin dual-track pipeline",
            EpisodeCache.usesStructuredDashPipeline("tvbox:channel:episode", structuredDash),
        )
        assertFalse(
            "ordinary plugin streams remain on their existing media route",
            EpisodeCache.usesStructuredDashPipeline(
                "plugin:com.example.provider:series:episode",
                structuredDash.copy(kind = HGStreamKind.mp4Clear),
            ),
        )
        assertFalse(
            "a DASH label without a validated video/audio pair is not enough",
            EpisodeCache.usesStructuredDashPipeline(
                "plugin:com.example.provider:series:episode",
                structuredDash.copy(dash = null),
            ),
        )
        assertFalse(
            "TVBox streams do not enter the plugin DASH pipeline",
            EpisodeCache.usesStrictDashNetwork("tvbox:channel:episode", structuredDash),
        )
    }
}
