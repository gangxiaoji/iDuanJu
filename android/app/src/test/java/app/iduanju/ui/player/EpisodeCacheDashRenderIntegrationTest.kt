package app.iduanju.ui.player

import app.iduanju.core.hongguo.HGDashInfo
import app.iduanju.core.hongguo.HGDashTrack
import app.iduanju.core.hongguo.HGStream
import app.iduanju.core.hongguo.HGStreamKind
import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EpisodeCacheDashRenderIntegrationTest {
    @Rule @JvmField val temporaryFolder = TemporaryFolder()

    private val fakeIpDns: (String) -> Array<InetAddress> = {
        arrayOf(InetAddress.getByName("198.18.0.5"), InetAddress.getByName("fc00::5"))
    }

    @Test fun bilibili1080pStillRejectsFakeIpAtTheOpenDashRenderBoundary() {
        val error = assertThrows(IllegalArgumentException::class.java) {
            EpisodeCache.openDash(
                "plugin:com.cue.bilibili:series:episode",
                stream(1080),
                temporaryFolder.newFolder("bili-1080"),
                fakeIpDns,
            )
        }

        assertTrue(error.message.orEmpty().contains("no safe DASH CDN address"))
        assertTrue(temporaryFolder.root.walkTopDown().none { it.isFile })
    }

    @Test fun bilibili720pAnd1440pRenderDualTrackMpdsWithLegacyFakeIpPolicy() {
        for (height in listOf(720, 1440)) {
            val result = EpisodeCache.openDash(
                "plugin:com.cue.bilibili:series:episode-$height",
                stream(height),
                temporaryFolder.newFolder("bili-$height"),
                fakeIpDns,
            )

            assertFalse("Bilibili $height p must not enable strict DNS", result.strictDash)
            assertTrue("Bilibili $height p must generate a local MPD", result.kind == MediaKind.Dash && java.io.File(result.uri).isFile)
            val mpd = java.io.File(result.uri).readText()
            assertTrue("video representation is retained", mpd.contains("https://video.fakeip.example/video.m4s"))
            assertTrue("audio representation is retained", mpd.contains("https://audio.fakeip.example/audio.m4s"))
        }
    }

    @Test fun preparedDashStreamKeepsCandidateIndexThroughPlayableAndDiagnostics() {
        // Host rejected original candidate 0, so only candidate 1 remains in the compacted stream list.
        val selected = stream(720, resolveId = 77L, candidateIndex = 1)
        val candidates = listOf(selected)
        val index = EpisodeCache.candidateIndexOf(candidates, selected)
        assertEquals(1, index)
        val playable = EpisodeCache.openDash(
            "plugin:com.cue.bilibili:series:prepared",
            selected,
            temporaryFolder.newFolder("prepared-index"),
            fakeIpDns,
            candidateIndex = 0, // The canonical original index on HGStream must override this compact position.
        )

        assertEquals(1, playable.dashStreamIndex)
        assertEquals(77L, playable.dashResolveId)
        val candidate = PlayerDashDiagnostics.candidate(
            playable.dashStreamIndex ?: -1,
            playable.dashVideoRepresentationId ?: 0,
            playable.dashAudioRepresentationId ?: 0,
            playable.dashVideoWidth ?: 0,
            playable.dashVideoHeight ?: 0,
        )
        val diagnostic = PlayerDashDiagnostics.event("first_frame", candidate, null, null, resolveId = playable.dashResolveId)
        assertTrue(diagnostic.contains("stream_index=1"))
        assertTrue(diagnostic.contains("resolve_id=77"))
    }

    @Test fun ordinaryStructuredSourceUsesLegacyFakeIpPolicyAtTheRendererBoundary() {
        val result = EpisodeCache.openDash(
            "plugin:com.example.provider:series:episode",
            stream(1080),
            temporaryFolder.newFolder("ordinary-source"),
            fakeIpDns,
        )

        assertFalse(result.strictDash)
        assertTrue(java.io.File(result.uri).isFile)
        assertTrue(java.io.File(result.uri).readText().contains("<AdaptationSet contentType=\"audio\""))
    }

    private fun stream(height: Int, resolveId: Long? = null, candidateIndex: Int? = null): HGStream {
        val video = HGDashTrack(
            id = 1,
            url = "https://video.fakeip.example/video.m4s",
            mimeType = "video/mp4",
            codecs = "avc1.640028",
            bandwidth = 4_000_000,
            width = 1920,
            height = height,
            initializationRange = "0-999",
            indexRange = "1000-1999",
        )
        val audio = HGDashTrack(
            id = 2,
            url = "https://audio.fakeip.example/audio.m4s",
            mimeType = "audio/mp4",
            codecs = "mp4a.40.2",
            bandwidth = 128_000,
            initializationRange = "0-499",
            indexRange = "500-999",
        )
        return HGStream(
            streamId = "dash-$height",
            quality = "${height}P",
            url = video.url,
            kind = HGStreamKind.dash,
            dashResolveId = resolveId,
            dashCandidateIndex = candidateIndex,
            dash = HGDashInfo(duration = 60.0, minBufferTime = 1.5, video = video, audio = audio),
        )
    }
}
