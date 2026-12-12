package app.iduanju.core.plugin

import app.iduanju.core.manga.MangaChapter
import app.iduanju.core.manga.MangaItem
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.file.Files

class PluginComicTest {
    @Test fun comicPagesCreateMediaRefsForAnyHostAndIpLiteral() {
        val manifest = JSONObject("""
            {"schema":1,"id":"com.test.comic","name":"Comic","version":"1.0.0","author":{"name":"test"},
             "type":"comic","adult":false,"minAppVersion":"1.0","entry":"main.js",
             "permissions":{"http":["books.example.com"]},"capabilities":["detail","pages"]}
        """.trimIndent())
        val bundle = PluginBundle.parse(JSONObject().put("manifest", manifest)
            .put("files", JSONObject().put("main.js", "export default { pages() {} }" )).toString())
        val host = PluginHost(bundle.manifest, Files.createTempDirectory("plugin-comic-media").toFile())
        val output = JSONObject().put("images", JSONArray()
            .put("https://unlisted.example/page.jpg")
            .put("https://192.168.1.4/private.jpg")
            .put("http://[::1]/loopback.jpg"))
        val instance = PluginInstance(bundle, host) { object : PluginEngine {
            override fun install(hostRaw: (String, String) -> String?) = Unit
            override fun eval(src: String, name: String): Any? = when (name) {
                "st.js" -> "ok"
                "r.js" -> output.toString()
                else -> null
            }
            override fun close() = Unit
        } }
        try {
            val refs = PluginComic(instance, "Comic", "test").pages(
                MangaItem("p.com.test.comic", "book", "Book", ""),
                MangaChapter("chapter", "Chapter", 0),
            )
            assertEquals(3, refs.size)
            assertEquals("https://unlisted.example/page.jpg", PluginMedia.parse(refs[0])!!.url)
            assertEquals("https://192.168.1.4/private.jpg", PluginMedia.parse(refs[1])!!.url)
            assertEquals("http://[::1]/loopback.jpg", PluginMedia.parse(refs[2])!!.url)
        } finally {
            instance.close()
        }
    }
}
