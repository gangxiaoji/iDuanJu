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

    @Test fun everyBilibiliStructuredDashUsesTheDualTrackPipeline() {
        assertTrue(
            EpisodeCache.usesBilibiliDashPipeline(
                "plugin:com.cue.bilibili:series:episode",
                structuredDash,
            ),
        )
        assertTrue("Bilibili 1080p must use strict DASH networking", EpisodeCache.usesStrictBilibiliDashNetwork(
            "plugin:com.cue.bilibili:series:episode",
            structuredDash,
        ))
        assertTrue(
            "Bilibili 720p must not fall through to a video-only MP4 route",
            EpisodeCache.usesBilibiliDashPipeline(
                "plugin:com.cue.bilibili:series:episode",
                structuredDash.copy(dash = structuredDash.dash!!.copy(video = videoTrack.copy(height = 720))),
            ),
        )
        assertFalse(
            "Bilibili 720p must preserve the v1.0.22 network policy",
            EpisodeCache.usesStrictBilibiliDashNetwork(
                "plugin:com.cue.bilibili:series:episode",
                structuredDash.copy(dash = structuredDash.dash!!.copy(video = videoTrack.copy(height = 720))),
            ),
        )
        assertTrue(
            "Bilibili 1440p must use the structured dual-track route",
            EpisodeCache.usesBilibiliDashPipeline(
                "plugin:com.cue.bilibili:series:episode",
                structuredDash.copy(dash = structuredDash.dash!!.copy(video = videoTrack.copy(height = 1440))),
            ),
        )
        assertFalse(
            "Bilibili 1440p must preserve the v1.0.22 network policy",
            EpisodeCache.usesStrictBilibiliDashNetwork(
                "plugin:com.cue.bilibili:series:episode",
                structuredDash.copy(dash = structuredDash.dash!!.copy(video = videoTrack.copy(height = 1440))),
            ),
        )
        assertFalse(
            "structured DASH from ordinary plugins keeps the v1.0.22 player route",
            EpisodeCache.usesBilibiliDashPipeline(
                "plugin:com.example.provider:series:episode",
                structuredDash,
            ),
        )
        assertFalse(
            "unstructured streams from the Bilibili plugin are not treated as DASH",
            EpisodeCache.usesBilibiliDashPipeline(
                "plugin:com.cue.bilibili:series:episode",
                structuredDash.copy(dash = null),
            ),
        )
        assertFalse(
            "TVBox streams do not enter the Bilibili-only route",
            EpisodeCache.usesBilibiliDashPipeline("tvbox:channel:episode", structuredDash),
        )
    }
}
