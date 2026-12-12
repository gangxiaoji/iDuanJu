package app.iduanju.ui.player

import app.iduanju.core.hongguo.HGDashInfo
import app.iduanju.core.hongguo.HGDashTrack
import app.iduanju.core.hongguo.HGStream
import app.iduanju.core.hongguo.HGStreamKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class DecoderCapsTest {
    @Test fun mapsParameterizedVideoAndAudioCodecIdentifiersToMimeFamilies() {
        assertEquals("video/avc", DecoderCaps.mime("avc1.640028"))
        assertEquals("video/hevc", DecoderCaps.mime("hev1.1.6.L120.90"))
        assertEquals("audio/mp4a-latm", DecoderCaps.mime("mp4a.40.2"))
        assertEquals("video/av01", DecoderCaps.mime("av01.0.08M.08"))
    }

    @Test fun checksBothDashTracksAndParsesDecimalAndFractionalFrameRates() {
        var fps = 0.0
        val decimalDash = dashStream("avc1.640028", "29.970")
        assertTrue(DecoderCaps.canPlay(
            decimalDash,
            videoSupported = { mime, width, height, rate ->
                fps = rate
                mime == "video/avc" && width == 1920 && height == 1080
            },
            audioSupported = { it == "audio/mp4a-latm" },
        ))
        assertEquals(29.970, fps, 0.000001)

        val fractionalDash = dashStream("hev1.1.6.L120.90", "30000/1001")
        assertTrue(DecoderCaps.canPlay(
            fractionalDash,
            videoSupported = { mime, _, _, rate ->
                fps = rate
                mime == "video/hevc"
            },
            audioSupported = { it == "audio/mp4a-latm" },
        ))
        assertEquals(30_000.0 / 1_001.0, fps, 0.000001)
        assertFalse(DecoderCaps.canPlay(fractionalDash, { _, _, _, _ -> true }, { false }))
    }

    @Test fun choosesMp4FallbackWhenTheDeviceCannotDecodeTheDashVideoTrack() {
        val dash = dashStream("hev1.1.6.L120.90", "29.970", quality = "1080P DASH")
        val mp4 = HGStream(
            streamId = "mp4", quality = "720P MP4", url = "https://cdn.example.net/fallback.mp4",
            width = 1280, height = 720, codec = "avc1.640028", kind = HGStreamKind.mp4Clear,
        )
        val selected = DecoderCaps.pick(listOf(dash, mp4), "1080P DASH") { stream ->
            DecoderCaps.canPlay(
                stream,
                videoSupported = { mime, _, _, _ -> mime == "video/avc" },
                audioSupported = { true },
            )
        }
        assertSame(mp4, selected)
    }

    private fun dashStream(codec: String, frameRate: String, quality: String = "1080P DASH"): HGStream {
        val video = HGDashTrack(
            id = 101, url = "https://video.example.net/v.m4s", mimeType = "video/mp4", codecs = codec,
            bandwidth = 3_500_000, width = 1920, height = 1080, frameRate = frameRate,
            initializationRange = "0-799", indexRange = "800-1599",
        )
        val audio = HGDashTrack(
            id = 201, url = "https://audio.example.net/a.m4s", mimeType = "audio/mp4", codecs = "mp4a.40.2",
            bandwidth = 128_000, initializationRange = "0-199", indexRange = "200-399",
        )
        return HGStream(
            streamId = "dash", quality = quality, url = video.url, width = video.width ?: 0, height = video.height ?: 0,
            codec = codec, kind = HGStreamKind.dash, dash = HGDashInfo(7_200.0, 2.0, video, audio),
        )
    }
}
