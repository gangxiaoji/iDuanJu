package app.iduanju.ui.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class DashMpdTest {
    @Test fun rendersBothTracksAtTwoHourAndTwentyFourHourBoundaries() {
        for (duration in listOf(7_200.0, 86_400.0)) {
            val mpd = DashMpd.render(info(duration))
            assertTrue(mpd.contains("<AdaptationSet contentType=\"video\""))
            assertTrue(mpd.contains("<AdaptationSet contentType=\"audio\""))
            assertTrue(mpd.contains("mediaPresentationDuration=\"PT${if (duration == 86_400.0) "86400" else "7200"}S\""))
            assertTrue(mpd.contains("frameRate=\"30000/1001\""))
        }
    }

    @Test fun rejectsDurationAboveSharedTwentyFourHourLimit() {
        assertThrows(IllegalArgumentException::class.java) { DashMpd.render(info(86_400.001)) }
    }

    @Test fun durationAndBufferUseTheSharedMinimumPrecision() {
        assertTrue(DashMpd.render(info(0.001)).contains("mediaPresentationDuration=\"PT0.001S\""))
        assertTrue(DashMpd.render(info(1.0).copy(minBufferTimeSeconds = 0.001)).contains("minBufferTime=\"PT0.001S\""))
        assertThrows(IllegalArgumentException::class.java) { DashMpd.render(info(0.0005)) }
        assertThrows(IllegalArgumentException::class.java) {
            DashMpd.render(info(1.0).copy(minBufferTimeSeconds = 0.0005))
        }
    }

    @Test fun acceptsDestinationAddressClassesAndUnresolvedLookingHosts() {
        for (url in listOf(
            "https://cdn.example.net/video.m4s", "https://8.8.8.8/video.m4s", "https://192.168.1.9/video.m4s",
            "https://[fd00::9]/video.m4s", "https://printer.local/video.m4s", "https://unresolved.example.invalid/video.m4s",
        )) {
            assertTrue("destination class or DNS outcome must not affect URL eligibility: $url", DashMpd.isValidHttpsUrl(url))
        }
    }

    @Test fun onlyHttps443WithoutCredentialsOrFragmentsAreRequired() {
        assertFalse(DashMpd.isValidHttpsUrl("http://cdn.example.net/video.m4s"))
        assertFalse(DashMpd.isValidHttpsUrl("https://cdn.example.net:444/video.m4s"))
        assertFalse(DashMpd.isValidHttpsUrl("https://user:pass@cdn.example.net/video.m4s"))
        assertFalse(DashMpd.isValidHttpsUrl("https://@cdn.example.net/video.m4s"))
        assertFalse(DashMpd.isValidHttpsUrl("https://:@cdn.example.net/video.m4s"))
        assertFalse(DashMpd.isValidHttpsUrl("https://cdn.example.net/video.m4s#fragment"))
        assertFalse(DashMpd.isValidHttpsUrl("https:///video.m4s"))
    }

    @Test fun renderUsesFirstStructurallyValidCandidateWithoutAddressClassification() {
        val base = info(7_200.0)
        val value = base.copy(audio = base.audio.copy(
            url = "https://192.168.0.8/audio.m4s",
            backupUrls = listOf("https://backup.example.net/audio.m4s"),
        ))
        val mpd = DashMpd.render(value)
        assertTrue(mpd.contains("https://192.168.0.8/audio.m4s"))
        assertFalse(mpd.contains("https://backup.example.net/audio.m4s"))
    }

    @Test fun escapesXmlAndRejectsMalformedFrameRatesOrTrackIds() {
        val valid = info(7_200.0)
        val url = valid.video.copy(url = "https://cdn.example.net/v.m4s?token=a&part=b")
        assertTrue(DashMpd.render(valid.copy(video = url)).contains("token=a&amp;part=b"))
        assertThrows(IllegalArgumentException::class.java) {
            DashMpd.render(valid.copy(video = valid.video.copy(frameRate = "241")))
        }
        assertThrows(IllegalArgumentException::class.java) {
            DashMpd.render(valid.copy(video = valid.video.copy(id = "x\"><!DOCTYPE")))
        }
    }

    @Test fun renderLocalTracksUsesLocalFilesAndKeepsValidation() {
        val mpd = DashMpd.renderLocalTracks(
            info(60.0),
            "file:///data/user/0/app/files/downloads/ep.dash/video.mp4",
            "file:///data/user/0/app/files/downloads/ep.dash/audio.m4a",
        )
        assertTrue(mpd.contains("file:///data/user/0/app/files/downloads/ep.dash/video.mp4"))
        assertTrue(mpd.contains("file:///data/user/0/app/files/downloads/ep.dash/audio.m4a"))
        assertFalse(mpd.contains("video.example.net"))
        assertTrue(DashMpd.isLocalBaseUrl("video.mp4"))
        assertFalse(DashMpd.isLocalBaseUrl("https://cdn.example.net/video.m4s"))
        assertFalse(DashMpd.isLocalBaseUrl("../video.mp4"))
        assertThrows(IllegalArgumentException::class.java) {
            DashMpd.renderLocalTracks(info(60.0), "https://cdn.example.net/video.m4s", "audio.m4a")
        }
        assertThrows(IllegalArgumentException::class.java) {
            DashMpd.renderLocalTracks(info(86_400.001), "video.mp4", "audio.m4a")
        }
    }

    private fun info(duration: Double) = DashMpdInfo(
        durationSeconds = duration,
        minBufferTimeSeconds = 2.0,
        video = DashMpdTrack(
            id = "101", url = "https://video.example.net/1080.m4s", backupUrls = emptyList(),
            mimeType = "video/mp4", codecs = "hev1.1.6.L120.90", bandwidth = 3_500_000,
            width = 1920, height = 1080, frameRate = "30000/1001",
            initializationRange = "0-799", indexRange = "800-1599",
        ),
        audio = DashMpdTrack(
            id = "201", url = "https://audio.example.net/1080.m4s", backupUrls = emptyList(),
            mimeType = "audio/mp4", codecs = "mp4a.40.2", bandwidth = 128_000,
            initializationRange = "0-199", indexRange = "200-399",
        ),
    )
}
