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
}
