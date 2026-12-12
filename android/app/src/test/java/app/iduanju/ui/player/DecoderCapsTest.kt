package app.iduanju.ui.player

import app.iduanju.core.hongguo.HGStream
import app.iduanju.core.hongguo.HGStreamKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class DecoderCapsTest {
    @Test fun codecRecognitionMatchesV1022ForOrdinarySources() {
        assertEquals("video/avc", DecoderCaps.mime("avc1"))
        assertEquals("video/avc", DecoderCaps.mime("h264"))
        assertEquals("video/hevc", DecoderCaps.mime("hev1"))
        assertNull("parameterized RFC 6381 identifiers were not recognized in v1.0.22", DecoderCaps.mime("avc1.640028"))
        assertNull("parameterized HEVC identifiers were not recognized in v1.0.22", DecoderCaps.mime("hev1.1.6.L120.90"))
        assertNull(DecoderCaps.mime("av01.0.08M.08"))
        assertNull(DecoderCaps.mime("mp4a.40.2"))
    }

    @Test fun ordinaryStreamSelectionKeepsPreferredQualityWithV1022CodecBehavior() {
        val streams = listOf(
            ordinaryStream("1080P", "avc1.640028", 1920, 1080),
            ordinaryStream("720P", "hev1.1.6.L120.90", 1280, 720),
        )
        assertSame("preferred quality remains first choice as in v1.0.22", streams[1], DecoderCaps.pick(streams, "720P"))
        assertSame("default choice remains the provider's first stream", streams[0], DecoderCaps.pick(streams))
    }

    @Test fun bilibiliDashQualityIsNotDowngradedByTheNewCapabilityProbe() {
        val streams = listOf(
            ordinaryStream("1080P DASH", "avc1.640028", 1920, 1080).copy(kind = HGStreamKind.dash),
            ordinaryStream("720P DASH", "avc1.640028", 1280, 720).copy(kind = HGStreamKind.dash),
        )
        assertSame("codec capability filtering must not override the selected DASH quality", streams[1], DecoderCaps.pick(streams, "720P DASH"))
    }

    private fun ordinaryStream(quality: String, codec: String, width: Int, height: Int) = HGStream(
        streamId = quality, quality = quality, url = "https://media.example.net/$quality.mp4",
        width = width, height = height, codec = codec, kind = HGStreamKind.mp4Clear,
    )
}
