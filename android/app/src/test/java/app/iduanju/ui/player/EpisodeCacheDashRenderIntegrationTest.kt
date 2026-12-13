package app.iduanju.ui.player

import app.iduanju.core.hongguo.HGDashInfo
import app.iduanju.core.hongguo.HGDashTrack
import app.iduanju.core.hongguo.HGStream
import app.iduanju.core.hongguo.HGStreamKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EpisodeCacheDashRenderIntegrationTest {
    @Rule @JvmField val temporaryFolder = TemporaryFolder()

    @Test fun bilibili1080pRendersWithoutAnyDestinationAddressPreflight() {
        val result = EpisodeCache.openDash(
            "plugin:com.cue.bilibili:series:episode",
            stream(1080),
            temporaryFolder.newFolder("bili-1080"),
        )

        assertTrue(result.strictDash)
        assertTrue("1080p MPD is generated despite Fake-IP DNS answers", java.io.File(result.uri).isFile)
        val mpd = java.io.File(result.uri).readText()
        assertTrue("video representation is retained", mpd.contains("https://video.fakeip.example/video.m4s"))
        assertTrue("audio representation is retained", mpd.contains("https://audio.fakeip.example/audio.m4s"))
    }

    @Test fun strictDashRendererAcceptsPrivateIpv4AndIpv6Destinations() {
        val source = stream(1080)
        val dash = requireNotNull(source.dash)
        val privateVideo = dash.video.copy(url = "https://192.168.1.44/video.m4s")
        val privateAudio = dash.audio.copy(url = "https://[fd00::44]/audio.m4s")
        val result = EpisodeCache.openDash(
            "plugin:com.cue.bilibili:series:private-addresses",
            source.copy(url = privateVideo.url, dash = dash.copy(video = privateVideo, audio = privateAudio)),
            temporaryFolder.newFolder("private-addresses"),
        )

        assertTrue(result.strictDash)
        val mpd = java.io.File(result.uri).readText()
        assertTrue(mpd.contains("https://192.168.1.44/video.m4s"))
        assertTrue(mpd.contains("https://[fd00::44]/audio.m4s"))
    }

    @Test fun bilibili720pAnd1440pRenderDualTrackMpdsWithPerHopHttpsPolicy() {
        for (height in listOf(720, 1440)) {
            val result = EpisodeCache.openDash(
                "plugin:com.cue.bilibili:series:episode-$height",
                stream(height),
                temporaryFolder.newFolder("bili-$height"),
            )

            assertTrue("Bilibili $height p must use the same strict DASH network pipeline", result.strictDash)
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

    @Test fun genericPluginStructuredDashRendersBothTracksWithPerHopHttpsPolicy() {
        val result = EpisodeCache.openDash(
            "plugin:com.example.provider:series:episode",
            stream(1080),
            temporaryFolder.newFolder("ordinary-source"),
        )

        assertTrue(result.strictDash)
        assertTrue(java.io.File(result.uri).isFile)
        val mpd = java.io.File(result.uri).readText()
        assertTrue(mpd.contains("<AdaptationSet contentType=\"video\""))
        assertTrue(mpd.contains("<AdaptationSet contentType=\"audio\""))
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
