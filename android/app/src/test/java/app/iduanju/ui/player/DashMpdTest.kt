package app.iduanju.ui.player

import java.net.InetAddress
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class DashMpdTest {
    private val publicDns: (String) -> Array<InetAddress> = { arrayOf(InetAddress.getByName("8.8.8.8")) }
    private val strictDns = DashMpdDnsPolicy.StrictBilibili1080p

    @Test fun rendersBothTracksAtTwoHourAndTwentyFourHourBoundaries() {
        for (duration in listOf(7_200.0, 86_400.0)) {
            val mpd = DashMpd.render(info(duration), strictDns, publicDns)
            assertTrue(mpd.contains("<AdaptationSet contentType=\"video\""))
            assertTrue(mpd.contains("<AdaptationSet contentType=\"audio\""))
            assertTrue(mpd.contains("mediaPresentationDuration=\"PT${if (duration == 86_400.0) "86400" else "7200"}S\""))
            assertTrue(mpd.contains("frameRate=\"30000/1001\""))
        }
    }

    @Test fun rejectsDurationAboveSharedTwentyFourHourLimit() {
        assertThrows(IllegalArgumentException::class.java) { DashMpd.render(info(86_400.001), strictDns, publicDns) }
    }

    @Test fun onlyHttps443WithoutCredentialsAndAllPublicDnsAnswersAreAccepted() {
        assertTrue(DashMpd.isPublicHttps("https://cdn.example.net/video.m4s", strictDns, publicDns))
        assertFalse(DashMpd.isPublicHttps("http://cdn.example.net/video.m4s", strictDns, publicDns))
        assertFalse(DashMpd.isPublicHttps("https://cdn.example.net:444/video.m4s", strictDns, publicDns))
        assertFalse(DashMpd.isPublicHttps("https://user:pass@cdn.example.net/video.m4s", strictDns, publicDns))
        assertFalse(DashMpd.isPublicHttps("https://8.8.8.8/video.m4s", strictDns, publicDns))
        assertFalse(DashMpd.isPublicHttps("https://mixed.example.net/video.m4s", strictDns) {
            arrayOf(InetAddress.getByName("8.8.8.8"), InetAddress.getByName("192.168.1.7"))
        })
        assertFalse(DashMpd.isPublicHttps("https://empty.example.net/video.m4s", strictDns) { emptyArray() })
    }

    @Test fun rejectsSpecialUseIpv6AndSelectsOnlyAnIndependentlySafeBackup() {
        assertFalse(DashMpd.isPublicHttps("https://v6.example.net/video.m4s", strictDns) {
            arrayOf(InetAddress.getByName("2001:db8::1"))
        })
        val resolve: (String) -> Array<InetAddress> = { host ->
            if (host == "private.example.net") arrayOf(InetAddress.getByName("10.0.0.4"))
            else arrayOf(InetAddress.getByName("8.8.8.8"))
        }
        val mpd = DashMpd.render(info(7_200.0).copy(audio = info(7_200.0).audio.copy(
            url = "https://private.example.net/audio.m4s",
            backupUrls = listOf("https://backup.example.net/audio.m4s"),
        )), strictDns, resolve)
        assertTrue(mpd.contains("https://backup.example.net/audio.m4s"))
        assertFalse(mpd.contains("https://private.example.net/audio.m4s"))
    }

    @Test fun legacyPolicyPreservesFakeIpAndDnsFailureSemanticsWithoutAllowingOldPrivateRanges() {
        val fakeIpAnswers = arrayOf(InetAddress.getByName("198.18.0.5"), InetAddress.getByName("fc00::5"))
        assertTrue(DashMpd.isPublicHttps("https://fakeip.example.net/video.m4s", DashMpdDnsPolicy.Legacy) { fakeIpAnswers })
        assertTrue(DashMpd.isPublicHttps("https://empty.example.net/video.m4s", DashMpdDnsPolicy.Legacy) { emptyArray() })
        assertTrue(DashMpd.isPublicHttps("https://failed.example.net/video.m4s", DashMpdDnsPolicy.Legacy) { throw java.net.UnknownHostException() })
        assertFalse(DashMpd.isPublicHttps("https://mixed-private.example.net/video.m4s", DashMpdDnsPolicy.Legacy) {
            arrayOf(InetAddress.getByName("8.8.8.8"), InetAddress.getByName("192.168.1.7"))
        })
    }

    @Test fun escapesXmlAndRejectsMalformedFrameRatesOrTrackIds() {
        val valid = info(7_200.0)
        val url = valid.video.copy(url = "https://cdn.example.net/v.m4s?token=a&part=b")
        assertTrue(DashMpd.render(valid.copy(video = url), strictDns, publicDns).contains("token=a&amp;part=b"))
        assertThrows(IllegalArgumentException::class.java) {
            DashMpd.render(valid.copy(video = valid.video.copy(frameRate = "241")), strictDns, publicDns)
        }
        assertThrows(IllegalArgumentException::class.java) {
            DashMpd.render(valid.copy(video = valid.video.copy(id = "x\"><!DOCTYPE")), strictDns, publicDns)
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
