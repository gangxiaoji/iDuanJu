package app.iduanju.core.plugin

import app.iduanju.core.hongguo.HGEpisode
import app.iduanju.core.hongguo.HGStreamKind
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

/** Upstream playback compatibility: expiry units and case-insensitive stream formats. */
class PluginVideoExpiresFormatTest {
    private val manifest = """{"schema":1,"id":"com.example.format","name":"Format","version":"1.0.0","author":{"name":"t"},"type":"video","adult":false,"minAppVersion":"1.0","entry":"main.js","permissions":{"http":["cdn.example.com"]},"capabilities":["home","detail","play"]}"""
    private class Engine(private val response: String) : PluginEngine {
        override fun install(hostRaw: (String, String) -> String?) {}
        override fun eval(src: String, name: String): Any? = when {
            src.startsWith("__idjCall(") -> null
            src == "globalThis.__idjState" -> "ok"
            src == "globalThis.__idjResult" -> response
            else -> null
        }
        override fun close() {}
    }
    private fun resolve(play: String) = run {
        val bundle = PluginBundle.parse(JSONObject().put("manifest", JSONObject(manifest)).put("files", JSONObject().put("main.js", "export default { play() {} }")).toString())
        val instance = PluginInstance(bundle, PluginHost(bundle.manifest, Files.createTempDirectory("plugin-format").toFile()), { Engine(play) })
        PluginVideo(instance).resolve(HGEpisode(1, PluginVideo.epVid("com.example.format", "s", "e")))
    }

    @Test fun expirySecondsNormalizeToMillisAndMillisStayMillis() {
        assertEquals(1_790_000_000_000L, resolve("""{"streams":[{"url":"https://cdn.example.com/a.mp4"}],"expiresAt":1790000000}""").expiresAt)
        assertEquals(1_790_000_000_000L, resolve("""{"streams":[{"url":"https://cdn.example.com/a.mp4"}],"expiresAt":1790000000000}""").expiresAt)
        assertEquals(0L, resolve("""{"streams":[{"url":"https://cdn.example.com/a.mp4"}]}""").expiresAt)
        assertEquals(0L, PluginVideo.normalizeExpiresAt(-5L))
        assertEquals(999_999_999_999_000L, PluginVideo.normalizeExpiresAt(999_999_999_999L))
        assertEquals(1_000_000_000_000L, PluginVideo.normalizeExpiresAt(1_000_000_000_000L))
    }

    @Test fun formatIsCaseInsensitiveAndHlsIsPathExtensionOnly() {
        val streams = resolve("""{"streams":[
          {"url":"https://cdn.example.com/a.mp4","format":"HLS"},
          {"url":"https://cdn.example.com/b.mp4","format":"Mp4"},
          {"url":"https://cdn.example.com/c.m3u8?token=1"},
          {"url":"https://cdn.example.com/d.mp4?x=.m3u8"},
          {"url":"https://cdn.example.com/e.mp4#.m3u8"}]}
        """).streams
        assertEquals(5, streams.size)
        assertEquals(HGStreamKind.hls, streams[0].kind)
        assertEquals(HGStreamKind.mp4Clear, streams[1].kind)
        assertEquals(HGStreamKind.hls, streams[2].kind)
        assertEquals(HGStreamKind.mp4Clear, streams[3].kind)
        assertEquals(HGStreamKind.mp4Clear, streams[4].kind)
    }

    @Test fun isM3u8UrlUsesPath() {
        assertTrue(PluginVideo.isM3u8Url("https://cdn.example.com/a.M3U8?token=1"))
        assertFalse(PluginVideo.isM3u8Url("https://cdn.example.com/a.mp4?x=.m3u8"))
        assertFalse(PluginVideo.isM3u8Url("https://cdn.example.com/a.mp4#.m3u8"))
    }
}
