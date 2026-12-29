package app.iduanju.ui.player

import app.iduanju.core.hongguo.HGEpisode
import app.iduanju.data.VideoDownloadState
import app.iduanju.data.VideoDownloadTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Offline playback of completed downloads (1.1.24): a downloaded episode must hit
 * the local file even when its quality label no longer matches the series
 * preference, must survive the failure-recovery forget(), and must be findable
 * by (series, episode) when an entry rebuilt the vid differently.
 */
class OfflineDownloadPlaybackTest {

    private fun tempDir(): File = Files.createTempDirectory("offline-dl-test").toFile()

    private fun task(
        id: String, sid: String, vid: String, ep: Int, kind: String,
        state: VideoDownloadState = VideoDownloadState.COMPLETED, relPath: String = "$vid.bin",
    ) = VideoDownloadTask(
        id = id, sid = sid, vid = vid, ep = ep, epTitle = "第 $ep 集",
        page = null, media = null, title = "测试剧", cover = "", quality = "720P",
        codec = "avc1", kind = kind, state = state, relPath = relPath,
    )

    @Test fun downloadedHitIgnoresPreferredQualityMismatch() {
        val dir = tempDir()
        try {
            val vid = "offline-mismatch-mp4"
            val file = File(dir, "v.mp4").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            val p = Playable(file.absolutePath, "720P", "avc1", false, kind = MediaKind.Progressive)
            EpisodeCache.registerLocalDownload(vid, p)
            try {
                // Preference moved on after the download (or the download took a fallback
                // stream): the downloaded file still hits.
                assertEquals(p, EpisodeCache.quickHit(vid, "1080P"))
                assertEquals(p, EpisodeCache.quickHit(vid, "720P"))
                assertEquals(p, EpisodeCache.quickHit(vid, null))
                assertTrue(EpisodeCache.isDownloaded(vid, p))
            } finally {
                EpisodeCache.unregisterDownload(vid)
            }
        } finally { dir.deleteRecursively() }
    }

    @Test fun remoteCacheStillRespectsPreferredQuality() {
        val vid = "offline-mismatch-remote"
        val p = Playable("https://example.net/v.mp4", "720P", "avc1", false)
        EpisodeCache.remember(vid, p)
        try {
            assertNull(EpisodeCache.quickHit(vid, "1080P"))
            assertEquals(p, EpisodeCache.quickHit(vid, "720P"))
            assertFalse(EpisodeCache.isDownloaded(vid, p))
        } finally {
            EpisodeCache.unregisterDownload(vid)
        }
    }

    @Test fun forgetKeepsCompletedDownloadPlayable() {
        val dir = tempDir()
        try {
            val vid = "offline-forget-hls"
            val index = File(dir, "index.m3u8").apply { writeText("#EXTM3U\n") }
            val p = Playable(index.absolutePath, "720P", "avc1", false, hls = true, kind = MediaKind.Hls)
            EpisodeCache.registerLocalDownload(vid, p)
            try {
                EpisodeCache.forget(HGEpisode(ep = 1, vid = vid))
                assertEquals(p, EpisodeCache.peekDownloaded(vid))
                assertEquals(p, EpisodeCache.peek(vid))
                assertEquals(p, EpisodeCache.quickHit(vid, "1080P"))
            } finally {
                EpisodeCache.unregisterDownload(vid)
            }
        } finally { dir.deleteRecursively() }
    }

    @Test fun downloadedDashSurvivesForgetAndManifestAge() {
        val dir = tempDir()
        try {
            val vid = "offline-forget-dash"
            val mpd = File(dir, "index.mpd").apply { writeText("<MPD/>") }
            // Older than the transient cache MPD lifetime: a downloaded manifest never expires.
            mpd.setLastModified(System.currentTimeMillis() - 3 * 3600_000L)
            val p = Playable(mpd.absolutePath, "720P", "avc1", false, kind = MediaKind.Dash)
            EpisodeCache.registerLocalDownload(vid, p)
            try {
                EpisodeCache.forget(HGEpisode(ep = 1, vid = vid))
                assertEquals(p, EpisodeCache.peek(vid))
                assertTrue("downloaded manifest must not be deleted as stale cache", mpd.exists())
            } finally {
                EpisodeCache.unregisterDownload(vid)
            }
        } finally { dir.deleteRecursively() }
    }

    @Test fun peekDownloadedEvictsMissingFile() {
        val dir = tempDir()
        try {
            val vid = "offline-missing-mp4"
            val file = File(dir, "gone.mp4").apply { writeBytes(byteArrayOf(1)) }
            val p = Playable(file.absolutePath, null, "", false, kind = MediaKind.Progressive)
            EpisodeCache.registerLocalDownload(vid, p)
            file.delete()
            assertNull(EpisodeCache.peekDownloaded(vid))
            assertFalse(EpisodeCache.isDownloaded(vid, p))
        } finally { dir.deleteRecursively() }
    }

    @Test fun playableForCoversEveryDownloadKind() {
        val dir = tempDir()
        try {
            val hlsDir = File(dir, "a.hls").apply { mkdirs() }
            File(hlsDir, "index.m3u8").writeText("#EXTM3U\n")
            val hls = VideoDownloads.playableFor(task("t1", "s1", "v1", 1, "hls", relPath = "a.hls"), hlsDir)
            assertNotNull(hls)
            assertTrue(hls!!.hls)
            assertEquals(File(hlsDir, "index.m3u8").absolutePath, hls.uri)

            val dashDir = File(dir, "a.dash").apply { mkdirs() }
            File(dashDir, "index.mpd").writeText("<MPD/>")
            val dash = VideoDownloads.playableFor(task("t2", "s1", "v2", 2, "dash", relPath = "a.dash"), dashDir)
            assertEquals(MediaKind.Dash, dash?.kind)

            val mp4 = File(dir, "a.mp4").apply { writeBytes(byteArrayOf(1, 2)) }
            val clear = VideoDownloads.playableFor(task("t3", "s1", "v3", 3, "mp4Clear", relPath = "a.mp4"), mp4)
            assertEquals(mp4.absolutePath, clear?.uri)
            assertFalse(clear!!.encrypted)

            val cenc = VideoDownloads.playableFor(task("t4", "s1", "v4", 4, "mp4Cenc", relPath = "a.mp4"), mp4)
            assertTrue(cenc!!.encrypted)

            // Missing files never register.
            assertNull(VideoDownloads.playableFor(task("t5", "s1", "v5", 5, "hls"), File(dir, "nope")))
            assertNull(VideoDownloads.playableFor(task("t6", "s1", "v6", 6, "mp4Clear"), File(dir, "nope.mp4")))
        } finally { dir.deleteRecursively() }
    }

    @Test fun pickCompletedTaskPrefersExactVidWithinSeriesEpisode() {
        val tasks = listOf(
            task("a", "s1", "other-vid", 3, "hls"),
            task("b", "s1", "wanted-vid", 3, "hls"),
            task("c", "s1", "wanted-vid", 3, "hls", state = VideoDownloadState.DOWNLOADING),
            task("d", "s2", "wanted-vid", 3, "hls"),
            task("e", "s1", "wanted-vid", 4, "hls"),
        )
        assertEquals("b", VideoDownloads.pickCompletedTask(tasks, "s1", 3, "wanted-vid")?.id)
        // A rebuilt vid from another entry still finds the episode's download.
        assertEquals("a", VideoDownloads.pickCompletedTask(tasks, "s1", 3, "rebuilt-vid")?.id)
        assertNull(VideoDownloads.pickCompletedTask(tasks, "s1", 99, "wanted-vid"))
        assertNull(VideoDownloads.pickCompletedTask(tasks, "s9", 3, "wanted-vid"))
    }
}
