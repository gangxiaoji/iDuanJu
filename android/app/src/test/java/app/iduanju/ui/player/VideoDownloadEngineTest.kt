package app.iduanju.ui.player

import app.iduanju.core.hongguo.HGDashInfo
import app.iduanju.core.hongguo.HGDashTrack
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.net.Proxy
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/** Engine-level proof for phase-1 downloads: direct resume/restart and whole-HLS
 *  segment+key download with a local playlist, against a local test server. */
class VideoDownloadEngineTest {

    private fun client(): OkHttpClient = OkHttpClient.Builder().proxy(Proxy.NO_PROXY).build()

    private fun tempDir(): File = Files.createTempDirectory("vdl-test").toFile()

    private fun server(dispatcher: Dispatcher): MockWebServer =
        MockWebServer().apply { this.dispatcher = dispatcher; start() }

    @Test fun directResumeUsesRange() {
        val body = "0123456789ABCDEF"
        var seenRange: String? = null
        val srv = server(object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                seenRange = request.getHeader("Range")
                val range = request.getHeader("Range")?.removePrefix("bytes=")?.removeSuffix("-")?.toIntOrNull()
                return if (range != null) {
                    MockResponse().setResponseCode(206)
                        .setHeader("Content-Range", "bytes $range-${body.lastIndex}/${body.length}")
                        .setBody(body.substring(range))
                } else MockResponse().setResponseCode(200).setBody(body)
            }
        })
        val dir = tempDir()
        try {
            val part = File(dir, "v.mp4.part")
            part.writeText(body.substring(0, 6))
            val total = runBlocking {
                downloadDirectFile(client(), srv.url("/v.mp4").toString(), emptyMap(), part)
            }
            assertEquals(16L, total)
            assertEquals(body, part.readText())
            assertEquals("bytes=6-", seenRange)
        } finally { srv.shutdown(); dir.deleteRecursively() }
    }

    @Test fun directRestartWhenServerIgnoresRange() {
        val body = "0123456789ABCDEF"
        val srv = server(object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                MockResponse().setResponseCode(200).setBody(body)
        })
        val dir = tempDir()
        try {
            val part = File(dir, "v.mp4.part")
            part.writeText("XX")
            val total = runBlocking {
                downloadDirectFile(client(), srv.url("/v.mp4").toString(), emptyMap(), part)
            }
            assertEquals(16L, total)
            assertEquals(body, part.readText())
        } finally { srv.shutdown(); dir.deleteRecursively() }
    }

    private val hlsPlaylist = """
        #EXTM3U
        #EXT-X-VERSION:3
        #EXT-X-TARGETDURATION:10
        #EXT-X-KEY:METHOD=AES-128,URI="key.bin"
        #EXTINF:10,
        seg1.ts
        #EXTINF:10,
        seg2.ts
        #EXT-X-ENDLIST
    """.trimIndent() + "\n"

    private fun hlsServer(key: String = "0123456789abcdef"): MockWebServer = server(object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
            "/key.bin" -> MockResponse().setResponseCode(200).setBody(key)
            "/seg1.ts" -> MockResponse().setResponseCode(200).setBody("segment-one")
            "/seg2.ts" -> MockResponse().setResponseCode(200).setBody("segment-two")
            else -> MockResponse().setResponseCode(404)
        }
    })

    @Test fun hlsDownloadsSegmentsKeyAndRewritesPlaylist() {
        val srv = hlsServer()
        val dir = tempDir()
        try {
            val out = File(dir, "ep.hls").apply { mkdirs() }
            var last: Triple<Int, Int, Long>? = null
            runBlocking {
                downloadHlsPlaylist(client(), hlsPlaylist, srv.url("/list.m3u8").toString(), emptyMap(), null, out) { done, total, bytes ->
                    last = Triple(done, total, bytes)
                }
            }
            assertEquals("0123456789abcdef", File(out, "key.bin").readText())
            assertEquals("segment-one", File(out, "seg_0000.ts").readText())
            assertEquals("segment-two", File(out, "seg_0001.ts").readText())
            val local = File(out, "index.m3u8").readText()
            assertTrue(local.contains("seg_0000.ts"))
            assertTrue(local.contains("seg_0001.ts"))
            assertTrue("no remote segment URLs left", !local.contains("http"))
            assertTrue(local.contains("URI=\"key.bin\""))
            assertEquals(Triple(2, 2, ("segment-one".length + "segment-two".length).toLong()), last)
        } finally { srv.shutdown(); dir.deleteRecursively() }
    }

    @Test fun hlsWithHexKeyWritesKeyFileWithoutFetching() {
        val srv = hlsServer()
        val dir = tempDir()
        try {
            val out = File(dir, "ep.hls").apply { mkdirs() }
            val key = ByteArray(16) { it.toByte() }
            val playlist = hlsPlaylist.replace("key.bin", "missing-key.bin")
            runBlocking {
                downloadHlsPlaylist(client(), playlist, srv.url("/list.m3u8").toString(), emptyMap(), key, out)
            }
            assertTrue(key.contentEquals(File(out, "key.bin").readBytes()))
        } finally { srv.shutdown(); dir.deleteRecursively() }
    }

    @Test fun hlsUnsupportedPlaylistsAreRejected() {
        // Media-level guard (phase 2): a master must be resolved to a variant
        // first, a live playlist (no end-of-stream) is refused, junk is refused.
        // Byte-range pieces and a plain media playlist are downloadable now.
        assertTrue(hlsUnsupportedReason("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\nx.m3u8\n") != null)
        assertNull(hlsUnsupportedReason("#EXTM3U\n#EXT-X-BYTERANGE:100@0\nseg.ts\n#EXT-X-ENDLIST\n"))
        assertEquals("直播内容不支持下载", hlsUnsupportedReason("#EXTM3U\n#EXTINF:10,\nseg.ts\n"))
        assertNull(hlsUnsupportedReason("#EXTM3U\n#EXT-X-PLAYLIST-TYPE:VOD\n#EXTINF:10,\nseg.ts\n"))
        assertTrue(hlsUnsupportedReason("not a playlist") != null)
        assertNull(hlsUnsupportedReason(hlsPlaylist))
    }

    @Test fun contentRangeTotalParses() {
        assertEquals(1234L, contentRangeTotal("bytes 0-99/1234"))
        assertNull(contentRangeTotal("bytes 0-99/*"))
        assertNull(contentRangeTotal(null))
    }

    @Test fun storeJsonRoundTrip() {
        val task = VideoDownloadTask(
            id = "abc123", sid = "s1", vid = "v1", ep = 3, epTitle = "第 3 集",
            page = null, media = "m9", title = "测试剧", cover = "https://img/c.jpg",
            quality = null, codec = "avc", kind = "hls", state = VideoDownloadState.PAUSED,
            downloaded = 123L, total = 0L, segmentsDone = 2, segmentsTotal = 9,
            relPath = "v1.q.avc.hls", error = "", homeFolderId = "adult1", homeFolderAdult = true,
            createdAt = 42L, updatedAt = 43L, preferQuality = "720P",
        )
        val restored = VideoDownloadTask.fromJson(task.toJson())
        assertEquals(task, restored)
    }

    // --- 1.1.6 parallel downloads -------------------------------------------
    // Boss 22:54/22:56: up to 5 episodes at once, 16 threads per episode by
    // default, both adjustable. Episode-level scheduling is proven by the
    // pure pickTasksToStart tests below; segment-level concurrency is proven
    // here against a delaying local server counting in-flight requests.

    private fun delayedHlsServer(
        segCount: Int,
        delayMs: Long,
        active: AtomicInteger,
        maxActive: AtomicInteger,
    ): MockWebServer {
        val playlistPaths = (1..segCount).map { "/seg$it.ts" }.toSet()
        return server(object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val now = active.incrementAndGet()
                maxActive.updateAndGet { m -> maxOf(m, now) }
                try {
                    Thread.sleep(delayMs)
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                } finally {
                    active.decrementAndGet()
                }
                val path = request.path.orEmpty()
                val body = if (path in playlistPaths) "segment-body-for-$path" else "?"
                return MockResponse().setResponseCode(200).setBody(body)
            }
        })
    }

    private fun hlsPlaylistOf(segCount: Int): String = buildString {
        append("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:10\n")
        repeat(segCount) { append("#EXTINF:10,\nseg${it + 1}.ts\n") }
        append("#EXT-X-ENDLIST\n")
    }

    @Test fun hlsSegmentsFetchWithBoundedParallelism() {
        val segCount = 16
        val active = AtomicInteger(0)
        val maxActive = AtomicInteger(0)
        val srv = delayedHlsServer(segCount, 120L, active, maxActive)
        val dir = tempDir()
        try {
            val out = File(dir, "ep.hls").apply { mkdirs() }
            val progress = CopyOnWriteArrayList<Triple<Int, Int, Long>>()
            runBlocking {
                downloadHlsPlaylist(
                    client(), hlsPlaylistOf(segCount), srv.url("/list.m3u8").toString(),
                    emptyMap(), null, out, segmentParallelism = 8,
                ) { done, total, bytes -> progress.add(Triple(done, total, bytes)) }
            }
            assertTrue("segments really overlapped (max=${maxActive.get()})", maxActive.get() >= 3)
            assertTrue("parallelism stayed bounded (max=${maxActive.get()})", maxActive.get() <= 8)
            for (i in 0 until segCount) {
                assertEquals("segment-body-for-/seg${i + 1}.ts", File(out, "seg_%04d.ts".format(i)).readText())
            }
            val expectedBytes = (1..segCount).sumOf { "segment-body-for-/seg$it.ts".length }.toLong()
            assertEquals(Triple(segCount, segCount, expectedBytes), progress.last())
            val local = File(out, "index.m3u8").readText()
            assertTrue(local.contains("seg_0000.ts"))
            assertTrue(local.contains("seg_0015.ts"))
        } finally { srv.shutdown(); dir.deleteRecursively() }
    }

    @Test fun hlsSegmentsWithOneThreadStaySerial() {
        val segCount = 4
        val active = AtomicInteger(0)
        val maxActive = AtomicInteger(0)
        val srv = delayedHlsServer(segCount, 50L, active, maxActive)
        val dir = tempDir()
        try {
            val out = File(dir, "ep.hls").apply { mkdirs() }
            runBlocking {
                downloadHlsPlaylist(
                    client(), hlsPlaylistOf(segCount), srv.url("/list.m3u8").toString(),
                    emptyMap(), null, out, segmentParallelism = 1,
                )
            }
            assertEquals(1, maxActive.get())
            for (i in 0 until segCount) {
                assertEquals("segment-body-for-/seg${i + 1}.ts", File(out, "seg_%04d.ts".format(i)).readText())
            }
        } finally { srv.shutdown(); dir.deleteRecursively() }
    }

    private fun dlTask(
        id: String, ep: Int, state: VideoDownloadState = VideoDownloadState.QUEUED,
    ) = VideoDownloadTask(
        id = id, sid = "s-$id", vid = "v-$id", ep = ep, epTitle = "第 $ep 集",
        page = null, media = null, title = "测试剧", cover = "", quality = null,
        codec = "h264", kind = "hls", state = state, relPath = "$id.hls",
        createdAt = ep.toLong(), updatedAt = ep.toLong(),
    )

    @Test fun pickTasksStartsUpToLimitInSnapshotOrder() {
        val tasks = (1..7).map { dlTask("t$it", it) }
        assertEquals(
            listOf("t1", "t2", "t3", "t4", "t5"),
            pickTasksToStart(tasks, emptySet(), 5).map { it.id },
        )
        assertEquals(
            listOf("t1", "t2"),
            pickTasksToStart(tasks, emptySet(), 2).map { it.id },
        )
    }

    @Test fun pickTasksStartsNothingAtOrAboveLimit() {
        val tasks = (1..7).map { dlTask("t$it", it) }
        val running = setOf("t1", "t2", "t3")
        // Cap lowered below / equal to the running count: start nothing new,
        // and (by construction) cancel nothing that is running.
        assertTrue(pickTasksToStart(tasks, running, 3).isEmpty())
        assertTrue(pickTasksToStart(tasks, running, 2).isEmpty())
        assertTrue(pickTasksToStart(tasks, running, 0).isEmpty())
    }

    @Test fun pickTasksFillsOnlyFreedSlotsAndSkipsNonQueued() {
        val tasks = listOf(
            dlTask("t1", 1, VideoDownloadState.DOWNLOADING),
            dlTask("t2", 2, VideoDownloadState.PAUSED),
            dlTask("t3", 3), dlTask("t4", 4), dlTask("t5", 5), dlTask("t6", 6), dlTask("t7", 7),
        )
        // One slot freed by raising the cap / a task finishing: exactly the
        // next queued tasks fill it, paused ones stay put.
        assertEquals(
            listOf("t3", "t4", "t5", "t6"),
            pickTasksToStart(tasks, setOf("t1"), 5).map { it.id },
        )
        assertEquals(
            listOf("t3"),
            pickTasksToStart(tasks, setOf("t1"), 2).map { it.id },
        )
    }

    // --- Phase 2: multi-bitrate HLS master + structured DASH dual-track -------
    // Boss screenshot: a master playlist failed with "一期不支持离线下载".
    // Phase 2 downloads the variant matching the player preference (with its
    // separate audio rendition when declared), slices byte-range pieces into
    // standalone files, downloads both DASH tracks whole behind a permanent
    // local MPD, and keeps refusing live playlists.

    private val masterPlaylist = """
        #EXTM3U
        #EXT-X-VERSION:6
        #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=1280x720,CODECS="avc1.64001f,mp4a.40.2"
        720/index.m3u8
        #EXT-X-STREAM-INF:BANDWIDTH=5000000,RESOLUTION=1920x1080,CODECS="avc1.640028,mp4a.40.2"
        1080/index.m3u8
        #EXT-X-STREAM-INF:BANDWIDTH=400000,RESOLUTION=854x480,CODECS="avc1.64001e,mp4a.40.2"
        480/index.m3u8
    """.trimIndent() + "\n"

    private fun mediaPlaylist(prefix: String, segments: List<String>): String = buildString {
        append("#EXTM3U\n#EXT-X-VERSION:6\n#EXT-X-TARGETDURATION:10\n")
        for (seg in segments) {
            append("#EXTINF:10,\n")
            append(prefix).append(seg).append("\n")
        }
        append("#EXT-X-ENDLIST\n")
    }

    private fun masterServer(requests: CopyOnWriteArrayList<String>): MockWebServer = server(object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse {
            val path = request.path.orEmpty()
            requests.add(path)
            return when (path) {
                "/master.m3u8" -> MockResponse().setResponseCode(200).setBody(masterPlaylist)
                "/720/index.m3u8" -> MockResponse().setResponseCode(200).setBody(mediaPlaylist("s", listOf("1.ts", "2.ts")))
                "/720/s1.ts" -> MockResponse().setResponseCode(200).setBody("low-seg-1")
                "/720/s2.ts" -> MockResponse().setResponseCode(200).setBody("low-seg-2")
                "/1080/index.m3u8" -> MockResponse().setResponseCode(200).setBody(mediaPlaylist("s", listOf("1.ts")))
                "/1080/s1.ts" -> MockResponse().setResponseCode(200).setBody("hi-seg-1")
                "/480/index.m3u8" -> MockResponse().setResponseCode(200).setBody(mediaPlaylist("s", listOf("1.ts")))
                "/480/s1.ts" -> MockResponse().setResponseCode(200).setBody("sd-seg-1")
                else -> MockResponse().setResponseCode(404)
            }
        }
    })

    @Test fun hlsVariantSelectionFollowsPlayerPreference() {
        val variants = parseHlsVariants(masterPlaylist, "https://cdn.example.net/master.m3u8")
        assertEquals(3, variants.size)
        assertTrue(pickHlsVariant(variants, "720P")!!.url.endsWith("/720/index.m3u8"))
        assertTrue(pickHlsVariant(variants, "1080p")!!.url.endsWith("/1080/index.m3u8"))
        assertTrue(pickHlsVariant(variants, "480P")!!.url.endsWith("/480/index.m3u8"))
        assertTrue(pickHlsVariant(variants, "4K")!!.url.endsWith("/1080/index.m3u8"))
        assertTrue(pickHlsVariant(variants, "原画")!!.url.endsWith("/1080/index.m3u8"))
        assertTrue(pickHlsVariant(variants, null)!!.url.endsWith("/1080/index.m3u8"))
        assertEquals(720, hlsTargetHeight("720P"))
        assertEquals(2160, hlsTargetHeight("4K"))
        assertNull(hlsTargetHeight("原画"))
        assertNull(hlsTargetHeight(null))
    }

    @Test fun hlsMasterDownloadsPreferredVariantOnly() {
        val requests = CopyOnWriteArrayList<String>()
        val srv = masterServer(requests)
        val dir = tempDir()
        try {
            val out = File(dir, "ep.hls").apply { mkdirs() }
            runBlocking {
                downloadHlsResolved(client(), masterPlaylist, srv.url("/master.m3u8").toString(), emptyMap(), null, out, "720P")
            }
            assertEquals("low-seg-1", File(out, "seg_0000.ts").readText())
            assertEquals("low-seg-2", File(out, "seg_0001.ts").readText())
            val local = File(out, "index.m3u8").readText()
            assertTrue(local.contains("seg_0000.ts"))
            assertFalse("no remote URLs left", local.contains("http"))
            assertTrue("other variants never fetched", requests.none { it.startsWith("/1080/") || it.startsWith("/480/") })
        } finally { srv.shutdown(); dir.deleteRecursively() }
    }

    @Test fun hlsMasterAutoDownloadsHighestBandwidthVariant() {
        val srv = masterServer(CopyOnWriteArrayList())
        val dir = tempDir()
        try {
            val out = File(dir, "ep.hls").apply { mkdirs() }
            runBlocking {
                downloadHlsResolved(client(), masterPlaylist, srv.url("/master.m3u8").toString(), emptyMap(), null, out, "原画")
            }
            assertEquals("hi-seg-1", File(out, "seg_0000.ts").readText())
        } finally { srv.shutdown(); dir.deleteRecursively() }
    }

    @Test fun hlsMasterWithSeparateAudioDownloadsBothPlaylists() {
        val master = """
            #EXTM3U
            #EXT-X-VERSION:6
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",NAME="国语",DEFAULT=YES,URI="audio/index.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=3000000,RESOLUTION=1920x1080,CODECS="avc1.640028,mp4a.40.2",AUDIO="aud"
            video/index.m3u8
        """.trimIndent() + "\n"
        val srv = server(object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/video/index.m3u8" -> MockResponse().setResponseCode(200).setBody(mediaPlaylist("v", listOf("1.ts", "2.ts")))
                "/video/v1.ts" -> MockResponse().setResponseCode(200).setBody("video-seg-1")
                "/video/v2.ts" -> MockResponse().setResponseCode(200).setBody("video-seg-2")
                "/audio/index.m3u8" -> MockResponse().setResponseCode(200).setBody(mediaPlaylist("a", listOf("1.ts")))
                "/audio/a1.ts" -> MockResponse().setResponseCode(200).setBody("audio-seg-1")
                else -> MockResponse().setResponseCode(404)
            }
        })
        val dir = tempDir()
        try {
            val out = File(dir, "ep.hls").apply { mkdirs() }
            runBlocking {
                downloadHlsResolved(client(), master, srv.url("/master.m3u8").toString(), emptyMap(), null, out, "1080P")
            }
            assertEquals("video-seg-1", File(out, "vseg_0000.ts").readText())
            assertEquals("video-seg-2", File(out, "vseg_0001.ts").readText())
            assertEquals("audio-seg-1", File(out, "aseg_0000.ts").readText())
            val localMaster = File(out, "index.m3u8").readText()
            assertTrue(localMaster.contains("URI=\"audio.m3u8\""))
            assertTrue(localMaster.contains("AUDIO=\"audio\""))
            assertTrue(localMaster.contains("video.m3u8"))
            assertFalse("local master has no remote URLs", localMaster.contains("http"))
            assertTrue(File(out, "video.m3u8").readText().contains("vseg_0000.ts"))
            assertTrue(File(out, "audio.m3u8").readText().contains("aseg_0000.ts"))
        } finally { srv.shutdown(); dir.deleteRecursively() }
    }

    @Test fun hlsLivePlaylistIsRejected() {
        val live = "#EXTM3U\n#EXT-X-TARGETDURATION:10\n#EXTINF:10,\nseg1.ts\n"
        val srv = server(object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                MockResponse().setResponseCode(200).setBody("live-seg")
        })
        val dir = tempDir()
        try {
            val out = File(dir, "ep.hls").apply { mkdirs() }
            val err = assertThrows(IOException::class.java) {
                runBlocking {
                    downloadHlsResolved(client(), live, srv.url("/live.m3u8").toString(), emptyMap(), null, out, null)
                }
            }
            assertEquals("直播内容不支持下载", err.message)
            assertFalse("nothing downloaded from a live playlist", File(out, "seg_0000.ts").exists())
        } finally { srv.shutdown(); dir.deleteRecursively() }
    }

    @Test fun hlsByterangeSegmentsAndInitAreSlicedLocally() {
        val full = "0123456789ABCDEFGHIJ" // 20 bytes in one source file
        val playlist = """
            #EXTM3U
            #EXT-X-VERSION:6
            #EXT-X-TARGETDURATION:10
            #EXT-X-MAP:URI="chunk.mp4",BYTERANGE="4@0"
            #EXT-X-BYTERANGE:8@4
            chunk.mp4
            #EXT-X-BYTERANGE:8
            chunk.mp4
            #EXT-X-ENDLIST
        """.trimIndent() + "\n"
        // Server ignores Range (200 full body): the slicer must skip/take itself.
        val srv = server(object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                MockResponse().setResponseCode(200).setBody(full)
        })
        val dir = tempDir()
        try {
            val out = File(dir, "ep.hls").apply { mkdirs() }
            runBlocking {
                downloadHlsPlaylist(client(), playlist, srv.url("/list.m3u8").toString(), emptyMap(), null, out)
            }
            assertEquals("0123", File(out, "init.mp4").readText())
            assertEquals("456789AB", File(out, "seg_0000.mp4").readText())
            assertEquals("CDEFGHIJ", File(out, "seg_0001.mp4").readText())
            val local = File(out, "index.m3u8").readText()
            assertFalse("byte-range tags rewritten away", local.contains("BYTERANGE"))
            assertTrue(local.contains("seg_0000.mp4"))
            assertFalse(local.contains("http"))
        } finally { srv.shutdown(); dir.deleteRecursively() }
    }

    private fun fakeMp4(payload: String): ByteArray {
        val head = byteArrayOf(0, 0, 0, 24) + "ftyp".toByteArray(Charsets.US_ASCII) +
            "isom".toByteArray(Charsets.US_ASCII) + byteArrayOf(0, 0, 2, 0)
        return head + payload.toByteArray(Charsets.UTF_8)
    }

    private fun dashInfo(videoUrl: String, audioUrl: String, videoBackups: List<String> = emptyList()) = HGDashInfo(
        duration = 60.0, minBufferTime = 1.5,
        video = HGDashTrack(
            id = 1, url = videoUrl, backupUrls = videoBackups, mimeType = "video/mp4",
            codecs = "avc1.640028", bandwidth = 4_000_000, width = 1920, height = 1080,
            initializationRange = "0-999", indexRange = "1000-1999",
        ),
        audio = HGDashTrack(
            id = 2, url = audioUrl, mimeType = "audio/mp4", codecs = "mp4a.40.2",
            bandwidth = 128_000, initializationRange = "0-99", indexRange = "100-199",
        ),
    )

    @Test fun dashDownloadsBothTracksAndWritesLocalMpd() {
        val videoBody = fakeMp4("VIDEO-DATA")
        val audioBody = fakeMp4("AUDIO-DATA")
        val srv = server(object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/video.m4s" -> MockResponse().setResponseCode(200).setBody(videoBody.inputStream(), videoBody.size.toLong())
                "/audio.m4s" -> MockResponse().setResponseCode(200).setBody(audioBody.inputStream(), audioBody.size.toLong())
                else -> MockResponse().setResponseCode(404)
            }
        })
        val dir = tempDir()
        try {
            runBlocking {
                downloadDashTracks(
                    client(),
                    dashInfo(srv.url("/video.m4s").toString(), srv.url("/audio.m4s").toString()),
                    emptyMap(), dir,
                )
            }
            assertTrue(videoBody.contentEquals(File(dir, "video.mp4").readBytes()))
            assertTrue(audioBody.contentEquals(File(dir, "audio.m4a").readBytes()))
            val mpd = File(dir, "index.mpd").readText()
            assertTrue(mpd.contains(File(dir, "video.mp4").toURI().toString()))
            assertTrue(mpd.contains(File(dir, "audio.m4a").toURI().toString()))
            assertFalse("no signed remote address in the permanent manifest", mpd.contains("video.m4s"))
            assertTrue(mpd.contains("indexRange=\"1000-1999\""))
            assertTrue(mpd.contains("<AdaptationSet contentType=\"video\""))
            assertTrue(mpd.contains("<AdaptationSet contentType=\"audio\""))
            // Completed dash tasks resolve to an offline Dash playable.
            val task = VideoDownloadTask(
                id = "dash1", sid = "s1", vid = "v1", ep = 1, epTitle = "第 1 集",
                page = null, media = null, title = "测试剧", cover = "", quality = "1080P",
                codec = "avc1.640028", kind = "dash", state = VideoDownloadState.COMPLETED,
                relPath = "v1.dash", preferQuality = "1080P",
            )
            val playable = VideoDownloads.playableFor(task, dir)
            assertEquals(MediaKind.Dash, playable?.kind)
            assertEquals(File(dir, "index.mpd").absolutePath, playable?.uri)
        } finally { srv.shutdown(); dir.deleteRecursively() }
    }

    @Test fun dashTrackFallsBackToBackupUrl() {
        val videoBody = fakeMp4("BACKUP-VIDEO")
        val audioBody = fakeMp4("AUDIO-DATA")
        val srv = server(object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/video-backup.m4s" -> MockResponse().setResponseCode(200).setBody(videoBody.inputStream(), videoBody.size.toLong())
                "/audio.m4s" -> MockResponse().setResponseCode(200).setBody(audioBody.inputStream(), audioBody.size.toLong())
                else -> MockResponse().setResponseCode(404)
            }
        })
        val dir = tempDir()
        try {
            runBlocking {
                downloadDashTracks(
                    client(),
                    dashInfo(
                        srv.url("/missing-video.m4s").toString(), srv.url("/audio.m4s").toString(),
                        videoBackups = listOf(srv.url("/video-backup.m4s").toString()),
                    ),
                    emptyMap(), dir,
                )
            }
            assertTrue(videoBody.contentEquals(File(dir, "video.mp4").readBytes()))
        } finally { srv.shutdown(); dir.deleteRecursively() }
    }

    @Test fun dashTrackResumesFromPartFile() {
        val videoBody = fakeMp4("VIDEO-DATA-CONTINUES")
        val audioBody = fakeMp4("AUDIO-DATA")
        var seenRange: String? = null
        val srv = server(object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/video.m4s" -> {
                    seenRange = request.getHeader("Range")
                    val range = request.getHeader("Range")?.removePrefix("bytes=")?.removeSuffix("-")?.toIntOrNull()
                    val body = if (range != null) videoBody.copyOfRange(range, videoBody.size) else videoBody
                    if (range != null) {
                        MockResponse().setResponseCode(206)
                            .setHeader("Content-Range", "bytes $range-${videoBody.lastIndex}/${videoBody.size}")
                            .setBody(body.inputStream(), body.size.toLong())
                    } else {
                        MockResponse().setResponseCode(200).setBody(body.inputStream(), body.size.toLong())
                    }
                }
                "/audio.m4s" -> MockResponse().setResponseCode(200).setBody(audioBody.inputStream(), audioBody.size.toLong())
                else -> MockResponse().setResponseCode(404)
            }
        })
        val dir = tempDir()
        try {
            File(dir, "video.mp4.part").writeBytes(videoBody.copyOfRange(0, 10))
            runBlocking {
                downloadDashTracks(
                    client(),
                    dashInfo(srv.url("/video.m4s").toString(), srv.url("/audio.m4s").toString()),
                    emptyMap(), dir,
                )
            }
            assertEquals("bytes=10-", seenRange)
            assertTrue(videoBody.contentEquals(File(dir, "video.mp4").readBytes()))
        } finally { srv.shutdown(); dir.deleteRecursively() }
    }

    @Test fun storeJsonRoundTripDashTask() {
        val task = VideoDownloadTask(
            id = "dash9", sid = "s1", vid = "v9", ep = 2, epTitle = "第 2 集",
            page = "line1", media = null, title = "测试剧", cover = "",
            quality = "1080P", codec = "avc1.640028", kind = "dash", state = VideoDownloadState.PAUSED,
            downloaded = 5L, total = 100L, relPath = "v9.1080P.avc1.dash",
            createdAt = 7L, updatedAt = 8L, preferQuality = "720P",
        )
        assertEquals(task, VideoDownloadTask.fromJson(task.toJson()))
    }
}
