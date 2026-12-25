package app.iduanju.ui.player

import app.iduanju.data.VideoDownloadState
import app.iduanju.data.VideoDownloadTask
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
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
        assertTrue(hlsUnsupportedReason("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\nx.m3u8\n") != null)
        assertTrue(hlsUnsupportedReason("#EXTM3U\n#EXT-X-BYTERANGE:100@0\nseg.ts\n") != null)
        assertTrue(hlsUnsupportedReason("#EXTM3U\n#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"a\"\nseg.ts\n") != null)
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
            createdAt = 42L, updatedAt = 43L,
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
}
