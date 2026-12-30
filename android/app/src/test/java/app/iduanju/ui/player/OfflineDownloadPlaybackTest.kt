package app.iduanju.ui.player

import app.iduanju.core.hongguo.HGEpisode
import app.iduanju.core.hongguo.HGSeriesDetail
import app.iduanju.core.plugin.PluginMedia
import app.iduanju.ui.components.posterImageModel
import app.iduanju.data.VideoDownloadState
import app.iduanju.data.VideoDownloadTask
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.Proxy
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger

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
    // --- Later-segment integrity (owner 07:52: front plays, seeking later stalls) ---

    private fun engineClient(): OkHttpClient = OkHttpClient.Builder().proxy(Proxy.NO_PROXY).build()

    private fun engineServer(dispatcher: Dispatcher): MockWebServer =
        MockWebServer().apply { this.dispatcher = dispatcher; start() }

    @Test fun masterDownloadGetsEverySegmentIncludingTheLast() {
        val variantPlaylist = buildString {
            append("#EXTM3U\n#EXT-X-VERSION:6\n#EXT-X-TARGETDURATION:10\n")
            for (i in 1..6) append("#EXTINF:10,\nseg$i.ts\n")
            append("#EXT-X-ENDLIST\n")
        }
        val master = """
            #EXTM3U
            #EXT-X-VERSION:6
            #EXT-X-STREAM-INF:BANDWIDTH=5000000,RESOLUTION=1920x1080,CODECS="avc1.640028,mp4a.40.2"
            1080/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=1280x720,CODECS="avc1.64001f,mp4a.40.2"
            720/index.m3u8
        """.trimIndent() + "\n"
        val srv = engineServer(object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path == "/master.m3u8" -> MockResponse().setResponseCode(200).setBody(master)
                    path == "/720/index.m3u8" -> MockResponse().setResponseCode(200).setBody(variantPlaylist)
                    path.startsWith("/720/seg") -> MockResponse().setResponseCode(200)
                        .setBody("segment-" + path.removePrefix("/720/seg").removeSuffix(".ts"))
                    else -> MockResponse().setResponseCode(404)
                }
            }
        })
        val dir = tempDir()
        try {
            val out = File(dir, "ep.hls").apply { mkdirs() }
            runBlocking {
                downloadHlsResolved(engineClient(), master, srv.url("/master.m3u8").toString(), emptyMap(), null, out, "720P")
            }
            for (i in 0..5) {
                assertEquals("segment-${i + 1}", File(out, "seg_%04d.ts".format(i)).readText())
            }
            val local = File(out, "index.m3u8").readText()
            assertTrue(local.contains("seg_0005.ts"))
            assertTrue(local.contains("#EXT-X-ENDLIST"))
            assertFalse("no remote URLs left", local.contains("http"))
        } finally { srv.shutdown(); dir.deleteRecursively() }
    }

    @Test fun rotatedKeysEachDownloadAndRewriteToTheirOwnFile() {
        val playlist = """
            #EXTM3U
            #EXT-X-VERSION:6
            #EXT-X-TARGETDURATION:10
            #EXT-X-KEY:METHOD=AES-128,URI="k1.bin"
            #EXTINF:10,
            s0.ts
            #EXTINF:10,
            s1.ts
            #EXT-X-KEY:METHOD=AES-128,URI="k2.bin"
            #EXTINF:10,
            s2.ts
            #EXTINF:10,
            s3.ts
            #EXT-X-ENDLIST
        """.trimIndent() + "\n"
        val srv = engineServer(object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path.orEmpty()) {
                "/k1.bin" -> MockResponse().setResponseCode(200).setBody("key-one-01234567")
                "/k2.bin" -> MockResponse().setResponseCode(200).setBody("key-two-01234567")
                "/s0.ts" -> MockResponse().setResponseCode(200).setBody("seg-0")
                "/s1.ts" -> MockResponse().setResponseCode(200).setBody("seg-1")
                "/s2.ts" -> MockResponse().setResponseCode(200).setBody("seg-2")
                "/s3.ts" -> MockResponse().setResponseCode(200).setBody("seg-3")
                else -> MockResponse().setResponseCode(404)
            }
        })
        val dir = tempDir()
        try {
            val out = File(dir, "ep.hls").apply { mkdirs() }
            runBlocking {
                downloadHlsPlaylist(engineClient(), playlist, srv.url("/index.m3u8").toString(), emptyMap(), null, out)
            }
            assertEquals("key-one-01234567", File(out, "key.bin").readText())
            assertEquals("key-two-01234567", File(out, "key_1.bin").readText())
            for (i in 0..3) {
                assertEquals("seg-$i", File(out, "seg_%04d.ts".format(i)).readText())
            }
            val lines = File(out, "index.m3u8").readText().lines()
            val firstKey = lines.indexOfFirst { it.contains("URI=\"key.bin\"") }
            val secondKey = lines.indexOfFirst { it.contains("URI=\"key_1.bin\"") }
            val seg1Line = lines.indexOfFirst { it.contains("seg_0001.ts") }
            val seg2Line = lines.indexOfFirst { it.contains("seg_0002.ts") }
            assertTrue(firstKey in 0 until seg1Line)
            assertTrue(seg1Line < secondKey && secondKey < seg2Line)
        } finally { srv.shutdown(); dir.deleteRecursively() }
    }

    @Test fun changedInitSegmentsEachDownloadAndRewriteToTheirOwnFile() {
        val playlist = """
            #EXTM3U
            #EXT-X-VERSION:6
            #EXT-X-TARGETDURATION:10
            #EXT-X-MAP:URI="init1.mp4"
            #EXTINF:10,
            s0.m4s
            #EXTINF:10,
            s1.m4s
            #EXT-X-DISCONTINUITY
            #EXT-X-MAP:URI="init2.mp4"
            #EXTINF:10,
            s2.m4s
            #EXTINF:10,
            s3.m4s
            #EXT-X-ENDLIST
        """.trimIndent() + "\n"
        val srv = engineServer(object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path.orEmpty()) {
                "/init1.mp4" -> MockResponse().setResponseCode(200).setBody("init-one")
                "/init2.mp4" -> MockResponse().setResponseCode(200).setBody("init-two")
                "/s0.m4s" -> MockResponse().setResponseCode(200).setBody("seg-0")
                "/s1.m4s" -> MockResponse().setResponseCode(200).setBody("seg-1")
                "/s2.m4s" -> MockResponse().setResponseCode(200).setBody("seg-2")
                "/s3.m4s" -> MockResponse().setResponseCode(200).setBody("seg-3")
                else -> MockResponse().setResponseCode(404)
            }
        })
        val dir = tempDir()
        try {
            val out = File(dir, "ep.hls").apply { mkdirs() }
            runBlocking {
                downloadHlsPlaylist(engineClient(), playlist, srv.url("/index.m3u8").toString(), emptyMap(), null, out)
            }
            assertEquals("init-one", File(out, "init.mp4").readText())
            assertEquals("init-two", File(out, "init_1.mp4").readText())
            for (i in 0..3) {
                assertEquals("seg-$i", File(out, "seg_%04d.m4s".format(i)).readText())
            }
            val lines = File(out, "index.m3u8").readText().lines()
            val firstMap = lines.indexOfFirst { it.contains("URI=\"init.mp4\"") }
            val secondMap = lines.indexOfFirst { it.contains("URI=\"init_1.mp4\"") }
            val seg1Line = lines.indexOfFirst { it.contains("seg_0001.m4s") }
            val seg2Line = lines.indexOfFirst { it.contains("seg_0002.m4s") }
            assertTrue(firstMap in 0 until seg1Line)
            assertTrue(seg1Line < secondMap && secondMap < seg2Line)
        } finally { srv.shutdown(); dir.deleteRecursively() }
    }


    @Test fun completedDetailBuildsFromPlayableTasksOnlySortedAndDeduped() {
        val sid = "coldstart-sid"
        val ep2 = task("t2", sid, "vid-2", 2, "hls").copy(cover = "file:///data/cover2.jpg", page = "pg2", media = "md2")
        val ep1 = task("t1", sid, "vid-1", 1, "hls")
        val ep1again = task("t1b", sid, "vid-1b", 1, "dash")
        val downloading = task("t3", sid, "vid-3", 3, "hls", state = VideoDownloadState.DOWNLOADING)
        val otherSeries = task("t4", "other-sid", "vid-9", 9, "hls")
        val missing = task("t5", sid, "vid-5", 5, "mp4Clear")
        val detail = VideoDownloads.buildCompletedDetail(
            sid, listOf(ep2, ep1, ep1again, downloading, otherSeries, missing),
        ) { it.id != "t5" }
        assertNotNull(detail)
        detail!!
        assertEquals(sid, detail.seriesId)
        assertEquals("测试剧", detail.title)
        assertEquals("file:///data/cover2.jpg", detail.cover)
        assertEquals(2, detail.totalEps)
        assertEquals(listOf(1, 2), detail.episodes.map { it.ep })
        assertEquals("vid-1", detail.episodes[0].vid)
        assertEquals("vid-2", detail.episodes[1].vid)
        assertEquals("pg2", detail.episodes[1].page)
        assertEquals("md2", detail.episodes[1].media)
    }

    @Test fun completedDetailPrefersLocalFileCoverOverRemoteUrl() {
        // Pre-1.1.26 tasks store only the remote cover url; once the local
        // .cover.jpg exists (backfill), the offline detail must use the file.
        val sid = "coldstart-cover"
        val ep1 = task("c1", sid, "vid-c1", 1, "hls").copy(cover = "https://img.example/1.jpg")
        val ep2 = task("c2", sid, "vid-c2", 2, "hls").copy(cover = "https://img.example/2.jpg")
        val detail = VideoDownloads.buildCompletedDetail(
            sid, listOf(ep2, ep1),
            playable = { true },
            coverOf = { if (it.id == "c1") "file:///data/dl/vid-c1.cover.jpg" else it.cover },
        )
        assertNotNull(detail)
        assertEquals("file:///data/dl/vid-c1.cover.jpg", detail!!.cover)
        // Default resolver keeps the stored remote cover (no local file yet).
        val remote = VideoDownloads.buildCompletedDetail(sid, listOf(ep2, ep1), playable = { true })
        assertEquals("https://img.example/2.jpg", remote!!.cover)
    }

    @Test fun completedDetailNullWhenNothingPlayable() {
        val sid = "coldstart-empty"
        val done = task("x1", sid, "vid-x", 1, "hls")
        assertNull(VideoDownloads.buildCompletedDetail(sid, listOf(done)) { false })
        assertNull(VideoDownloads.buildCompletedDetail(sid, emptyList()) { true })
        assertNull(VideoDownloads.buildCompletedDetail("nope", listOf(done)) { true })
    }

    @Test fun persistCoverDownloadsBytesAndReturnsFileUri() {
        val srv = engineServer(object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (request.path.orEmpty().startsWith("/cover")) MockResponse().setResponseCode(200).setBody("jpeg-bytes")
                else MockResponse().setResponseCode(404)
        })
        val dir = tempDir()
        try {
            val out = File(dir, "v.mp4.cover.jpg")
            val uri = runBlocking { VideoDownloads.persistCoverTo(engineClient(), srv.url("/cover.jpg").toString(), emptyMap(), out) }
            assertEquals("file://" + out.absolutePath, uri)
            assertEquals("jpeg-bytes", out.readText())
        } finally { srv.shutdown(); dir.deleteRecursively() }
    }

    @Test fun persistCoverKeepsRemoteWhenFetchFailsOrNothingRemote() {
        val srv = engineServer(object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = MockResponse().setResponseCode(404)
        })
        val dir = tempDir()
        try {
            val out = File(dir, "v.mp4.cover.jpg")
            val client = engineClient()
            assertNull(runBlocking { VideoDownloads.persistCoverTo(client, srv.url("/cover.jpg").toString(), emptyMap(), out) })
            assertFalse(out.exists())
            assertNull(runBlocking { VideoDownloads.persistCoverTo(client, "", emptyMap(), out) })
            assertNull(runBlocking { VideoDownloads.persistCoverTo(client, "file:///data/x.jpg", emptyMap(), out) })
            assertFalse(out.exists())
        } finally { srv.shutdown(); dir.deleteRecursively() }
    }
    // --- Cover retry / immediate local start (owner 12:07 killed-process offline cold start) ---

    @Test fun startDetailPlanPrefersDownloadedLocalInEveryNetworkState() {
        val local = HGSeriesDetail("s1", "下载剧")
        val warmed = HGSeriesDetail("s1", "在线详情")
        // Offline cold start: nothing warmed, downloaded detail exists -> Local, no online wait.
        assertEquals(StartDetailPlan.Local, startDetailPlan(warmed = null, local = local))
        // Warmed online detail must not skip the downloaded hit either.
        assertEquals(StartDetailPlan.Local, startDetailPlan(warmed = warmed, local = local))
        // Nothing downloaded: warmed wins, else fetch online.
        assertEquals(StartDetailPlan.Warmed, startDetailPlan(warmed = warmed, local = null))
        assertEquals(StartDetailPlan.Online, startDetailPlan(warmed = null, local = null))
    }

    @Test fun coverFetchHeadersAddsMissingUaAndRefererOnly() {
        val bare = VideoDownloads.coverFetchHeaders(emptyMap(), "https://img.example.com/path/cover.jpg?x=1")
        assertTrue(bare["User-Agent"].orEmpty().contains("Android"))
        assertEquals("https://img.example.com/", bare["Referer"])

        // Caller/plugin headers win (case-insensitive); nothing is overwritten.
        val kept = VideoDownloads.coverFetchHeaders(
            mapOf("user-agent" to "PluginUA/1.0", "REFERER" to "https://site.example/page"),
            "https://img.example.com/cover.jpg",
        )
        assertEquals("PluginUA/1.0", kept["user-agent"])
        assertEquals("https://site.example/page", kept["REFERER"])
        assertEquals(2, kept.size)

        // Non-http covers get no Referer fallback.
        val local = VideoDownloads.coverFetchHeaders(emptyMap(), "file:///data/cover.jpg")
        assertTrue(local.keys.none { it.equals("Referer", ignoreCase = true) })
    }

    @Test fun persistCoverSendsBrowserHeadersWhenCallerHasNone() {
        var seenUa: String? = null
        var seenReferer: String? = null
        val srv = engineServer(object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                seenUa = request.getHeader("User-Agent")
                seenReferer = request.getHeader("Referer")
                return MockResponse().setResponseCode(200).setBody("jpeg-bytes")
            }
        })
        val dir = tempDir()
        try {
            val out = File(dir, "v.mp4.cover.jpg")
            val uri = runBlocking {
                VideoDownloads.persistCoverTo(engineClient(), srv.url("/cover.jpg").toString(), emptyMap(), out)
            }
            assertEquals("file://" + out.absolutePath, uri)
            assertTrue(seenUa.orEmpty().contains("Android"))
            assertEquals(srv.url("/").toString(), seenReferer)
        } finally { srv.shutdown(); dir.deleteRecursively() }
    }

    // --- idjimg cover persistence (owner 12:30: Mengying direct covers survive offline,
    // Xieyu Center workers-proxy covers do not; the host only persisted http(s)) ---

    @Test fun coverTargetUnwrapsIdjimgAndCoverHeadersWin() {
        val inner = "https://img.example.com/pic/cover.jpg?w=320"
        val ref = PluginMedia.ref(
            "com.test.xieyu", inner,
            mapOf("Referer" to "https://base.example/", "User-Agent" to "CoverUA/1.0"),
        )
        val target = VideoDownloads.coverTarget(
            ref,
            mapOf("referer" to "https://stream.example/", "User-Agent" to "StreamUA", "Authorization" to "Bearer stream"),
        )
        assertNotNull(target)
        assertEquals(inner, target!!.url)
        assertEquals("com.test.xieyu", target.pluginId)
        assertNull(target.transform)
        // Cover (ref) headers win case-insensitively; caller-only headers survive.
        assertEquals("https://base.example/", target.headers["Referer"])
        assertEquals("CoverUA/1.0", target.headers["User-Agent"])
        assertFalse(target.headers.containsKey("referer"))
        assertEquals("Bearer stream", target.headers["Authorization"])

        val direct = VideoDownloads.coverTarget("https://img.example.com/c.jpg", mapOf("Referer" to "https://site.example/"))
        assertNotNull(direct)
        assertEquals("https://img.example.com/c.jpg", direct!!.url)
        assertNull(direct.pluginId)
        assertEquals("https://site.example/", direct.headers["Referer"])
    }

    @Test fun coverTargetRejectsInvalidOrCredentialedCovers() {
        assertNull(VideoDownloads.coverTarget("", emptyMap()))
        assertNull(VideoDownloads.coverTarget("file:///data/x.jpg", emptyMap()))
        assertNull(VideoDownloads.coverTarget("ftp://img.example.com/c.jpg", emptyMap()))
        assertNull(VideoDownloads.coverTarget("idjimg://com.test/%not-base64", emptyMap()))
        assertNull(VideoDownloads.coverTarget("https://user:pass@img.example.com/c.jpg", emptyMap()))
        assertNull(VideoDownloads.coverTarget("https://user@img.example.com/c.jpg", emptyMap()))
    }

    @Test fun persistIdjimgCoverSendsCoverHeadersAndWritesBytes() {
        var seenUa: String? = null
        var seenReferer: String? = null
        val srv = engineServer(object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                seenUa = request.getHeader("User-Agent")
                seenReferer = request.getHeader("Referer")
                return if (request.path.orEmpty().startsWith("/img")) {
                    MockResponse().setResponseCode(200).setBody("jpeg-bytes")
                } else MockResponse().setResponseCode(404)
            }
        })
        val dir = tempDir()
        try {
            val inner = srv.url("/img?w=320&u=https%3A%2F%2Finner.example%2Fc.jpg").toString()
            val ref = PluginMedia.ref(
                "com.test.xieyu", inner,
                mapOf("Referer" to "https://base.example/", "User-Agent" to "CoverUA/1.0"),
            )
            val out = File(dir, "v.mp4.cover.jpg")
            val uri = runBlocking {
                VideoDownloads.persistCoverTo(
                    engineClient(), ref,
                    mapOf("User-Agent" to "StreamUA", "Referer" to "https://stream.example/"),
                    out,
                )
            }
            assertEquals("file://" + out.absolutePath, uri)
            assertEquals("jpeg-bytes", out.readText())
            assertEquals("CoverUA/1.0", seenUa)
            assertEquals("https://base.example/", seenReferer)
        } finally { srv.shutdown(); dir.deleteRecursively() }
    }

    @Test fun persistIdjimgCoverSkipsWhenPluginNotAllowed() {
        val hits = AtomicInteger(0)
        val srv = engineServer(object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                hits.incrementAndGet()
                return MockResponse().setResponseCode(200).setBody("jpeg-bytes")
            }
        })
        val dir = tempDir()
        try {
            val ref = PluginMedia.ref("com.test.xieyu", srv.url("/img").toString(), mapOf("Referer" to "https://base.example/"))
            val out = File(dir, "v.mp4.cover.jpg")
            val uri = runBlocking {
                VideoDownloads.persistCoverTo(engineClient(), ref, emptyMap(), out, pluginAllowed = { false })
            }
            assertNull(uri)
            assertEquals(0, hits.get())
            assertFalse(out.exists())
        } finally { srv.shutdown(); dir.deleteRecursively() }
    }

    @Test fun persistCoverRefusesHtmlChallengePage() {
        val srv = engineServer(object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                MockResponse().setResponseCode(200).setHeader("Content-Type", "text/html").setBody("<!doctype html><title>verify</title>")
        })
        val dir = tempDir()
        try {
            val out = File(dir, "v.mp4.cover.jpg")
            val uri = runBlocking {
                VideoDownloads.persistCoverTo(engineClient(), srv.url("/cover.jpg").toString(), emptyMap(), out)
            }
            assertNull(uri)
            assertFalse(out.exists())
        } finally { srv.shutdown(); dir.deleteRecursively() }
    }

    @Test fun coverNeedsBackfillAcceptsHttpAndIdjimgOnly() {
        assertTrue(VideoDownloads.coverNeedsBackfill("https://img.example.com/c.jpg"))
        assertTrue(VideoDownloads.coverNeedsBackfill("http://img.example.com/c.jpg"))
        assertTrue(VideoDownloads.coverNeedsBackfill(PluginMedia.ref("com.test.xieyu", "https://img.example.com/c.jpg")))
        assertFalse(VideoDownloads.coverNeedsBackfill("file:///data/x.cover.jpg"))
        assertFalse(VideoDownloads.coverNeedsBackfill(""))
        assertFalse(VideoDownloads.coverNeedsBackfill("ftp://img.example.com/c.jpg"))
    }

    @Test fun localCoverTaskPicksCompletedMatchingWithExistingFile() {
        val sid = "plugin:com.test.xieyu:series1"
        val downloading = task("d1", sid, "vid-d", 1, "mp4Clear", state = VideoDownloadState.DOWNLOADING)
        val other = task("o1", "plugin:com.test.xieyu:other", "vid-o", 1, "mp4Clear")
        val missing = task("c1", sid, "vid-c1", 1, "mp4Clear")
        val present = task("c2", sid, "vid-c2", 2, "mp4Clear")
        val tasks = listOf(downloading, other, missing, present)
        assertEquals(present, VideoDownloads.localCoverTask(tasks, sid) { it.id == "c2" })
        assertNull(VideoDownloads.localCoverTask(tasks, sid) { false })
        assertNull(VideoDownloads.localCoverTask(tasks, "plugin:com.test.xieyu:absent") { true })
        // A merely-downloading task never qualifies even if a stray file exists.
        assertNull(VideoDownloads.localCoverTask(listOf(downloading), sid) { true })
    }

    // --- Series-level cover persistence (owner 15:23 on 1.1.36: history covers of
    // never-downloaded items, and pre-fix downloads, still blank offline) ---

    @Test fun seriesCoverFileNameIsStablePerSeriesAndDistinctAcrossThem() {
        val a1 = VideoDownloads.seriesCoverFileName("plugin:com.idj.mengying:MjcwNzY2")
        val a2 = VideoDownloads.seriesCoverFileName("plugin:com.idj.mengying:MjcwNzY2")
        val b = VideoDownloads.seriesCoverFileName("plugin:com.idj.ext.xieyuzx:NzkwNTE0")
        assertEquals(a1, a2)
        assertFalse(a1 == b)
        assertTrue(a1.endsWith(".cover.jpg"))
        assertFalse(a1.contains("plugin:"))
    }

    @Test fun shouldPersistSeriesCoverOnlyForRemoteMissingNotInFlight() {
        val ref = PluginMedia.ref("com.test.xieyu", "https://img.example.com/c.jpg")
        assertTrue(VideoDownloads.shouldPersistSeriesCover("https://img.example.com/c.jpg", hasLocal = false, inFlight = false))
        assertTrue(VideoDownloads.shouldPersistSeriesCover(ref, hasLocal = false, inFlight = false))
        assertFalse(VideoDownloads.shouldPersistSeriesCover(ref, hasLocal = true, inFlight = false))
        assertFalse(VideoDownloads.shouldPersistSeriesCover(ref, hasLocal = false, inFlight = true))
        assertFalse(VideoDownloads.shouldPersistSeriesCover("file:///data/x.cover.jpg", hasLocal = false, inFlight = false))
        assertFalse(VideoDownloads.shouldPersistSeriesCover("", hasLocal = false, inFlight = false))
    }

    @Test fun historyCoversNeedingPersistDedupesSkipsLocalAndHonorsLimit() {
        val ref = PluginMedia.ref("com.test.xieyu", "https://img.example.com/c.jpg")
        val rows = listOf(
            "s1" to "https://img.example.com/1.jpg",
            "s1" to "https://img.example.com/1-dup.jpg",
            "s2" to ref,
            "s3" to "https://img.example.com/3.jpg", // local already present
            "s4" to "file:///data/already-local.jpg",
            "s5" to "https://img.example.com/5.jpg",
        )
        val picked = VideoDownloads.historyCoversNeedingPersist(rows, hasLocal = { it == "s3" }, limit = 2)
        assertEquals(listOf("s1" to "https://img.example.com/1.jpg", "s2" to ref), picked)
        val all = VideoDownloads.historyCoversNeedingPersist(rows, hasLocal = { it == "s3" })
        assertEquals(listOf("s1", "s2", "s5"), all.map { it.first })
    }

    @Test fun persistSeriesCoverFileStoresIdjimgAndServesItWithoutRefetch() {
        val srv = engineServer(object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (request.path.orEmpty().startsWith("/cover")) MockResponse().setResponseCode(200).setBody("jpeg-bytes")
                else MockResponse().setResponseCode(404)
        })
        val dir = tempDir()
        try {
            val sid = "plugin:com.idj.ext.xieyuzx:NzkwNTE0"
            val ref = PluginMedia.ref("com.idj.ext.xieyuzx", srv.url("/cover.jpg?w=320").toString())
            val uri = runBlocking {
                VideoDownloads.persistSeriesCoverFile(dir, sid, ref, emptyMap(), engineClient()) { true }
            }
            assertNotNull(uri)
            val stored = File(dir, VideoDownloads.seriesCoverFileName(sid))
            assertTrue(stored.isFile)
            assertEquals("jpeg-bytes", stored.readText())
            assertEquals("file://" + stored.absolutePath, uri)
            // Offline afterwards: the stored file is served without any fetch.
            srv.shutdown()
            val again = runBlocking {
                VideoDownloads.persistSeriesCoverFile(dir, sid, "https://127.0.0.1:1/unreachable.jpg", emptyMap(), engineClient()) { true }
            }
            assertEquals(uri, again)
            // A different series owns a different file.
            assertFalse(VideoDownloads.seriesCoverFileName("plugin:com.idj.mengying:MjcwNzY2") == stored.name)
        } finally {
            runCatching { srv.shutdown() }
            dir.deleteRecursively()
        }
    }

    @Test fun posterImageModelConvertsLocalFileUriToFile() {
        val model = posterImageModel("file:///data/user/0/app/downloads/v.cover.jpg")
        assertTrue(model is File)
        assertEquals("/data/user/0/app/downloads/v.cover.jpg", (model as File).path)
        // Remote covers pass through unchanged for Coil.
        assertEquals("https://img.example.com/cover.jpg", posterImageModel("https://img.example.com/cover.jpg"))
        assertEquals("", posterImageModel(""))
    }

}
