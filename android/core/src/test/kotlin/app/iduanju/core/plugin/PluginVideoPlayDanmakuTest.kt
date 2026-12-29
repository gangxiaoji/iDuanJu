package app.iduanju.core.plugin

import app.iduanju.core.hongguo.HGEpisode
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

/** Verifies upstream play().danmaku URL, URL+headers, items and XML forms alongside legacy danmaku(). */
class PluginVideoPlayDanmakuTest {
    private val manifest = """{"schema":1,"id":"com.example.dm","name":"DM","version":"1.0.0","author":{"name":"t"},"type":"video","adult":false,"minAppVersion":"1.0","entry":"main.js","permissions":{"http":["cdn.example.com"]},"capabilities":["home","detail","play"]}"""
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
    private fun resolve(play: String): app.iduanju.core.hongguo.HGResolvedVideo {
        val bundle = PluginBundle.parse(JSONObject().put("manifest", JSONObject(manifest)).put("files", JSONObject().put("main.js", "export default { play() {} }")).toString())
        val inst = PluginInstance(bundle, PluginHost(bundle.manifest, Files.createTempDirectory("play-danmaku").toFile()), { Engine(play) })
        val ep = HGEpisode(1, PluginVideo.epVid("com.example.dm", "s1", "e1"))
        return PluginVideo(inst).resolve(ep)
    }
    private fun base(dm: String) = """{"streams":[{"url":"https://cdn.example.com/video.m3u8","format":"hls"}],"danmaku":$dm}"""

    @Test fun urlStringAndObjectWithHeaders() {
        val url = resolve(base("\"https://cdn.example.com/comments.xml\"")).also {
            assertEquals("https://cdn.example.com/comments.xml", it.danmaku)
            assertTrue(it.danmakuHeaders.isEmpty())
            assertNull(it.danmakuItems)
        }
        val withHeaders = resolve(base("""{"url":"https://cdn.example.com/comments.xml","headers":{"Referer":"https://site.example/","X-Ignore":"no"}}"""))
        assertEquals("https://cdn.example.com/comments.xml", withHeaders.danmaku)
        assertEquals(mapOf("Referer" to "https://site.example/"), withHeaders.danmakuHeaders)
        assertNull(url.danmakuItems)
    }

    @Test fun itemsAndXmlObjectAreParsedInline() {
        val items = resolve(base("""{"items":[{"time":1.25,"text":"hello","mode":"top"},{"progress":2500,"content":"second"}]}"""))
        assertNull(items.danmaku)
        assertEquals(listOf("hello", "second"), items.danmakuItems?.map { it.text })
        assertEquals(listOf(1.25, 2.5), items.danmakuItems?.map { it.time })
        val xmlBody = "<i><d p=\"3.5,1,25,0\">hello &amp; bye</d></i>"
        val xml = resolve(base(JSONObject().put("xml", xmlBody).toString()))
        assertEquals("hello & bye", xml.danmakuItems?.single()?.text)
        assertEquals(3.5, xml.danmakuItems?.single()?.time ?: 0.0, 0.001)
    }

    @Test fun legacyDirectXmlStringStillParses() {
        val xmlBody = "<i><d p=\"2,1,25,0\">legacy</d></i>"
        val legacy = resolve(base(JSONObject.quote(xmlBody)))
        assertEquals("legacy", legacy.danmakuItems?.single()?.text)
    }

    @Test fun invalidDanmakuUrlIsDroppedWithoutDroppingStream() {
        val invalid = resolve(base("\"http://cdn.example.com/comments.xml\""))
        assertNull(invalid.danmaku)
        assertEquals(1, invalid.streams.size)
    }
}
