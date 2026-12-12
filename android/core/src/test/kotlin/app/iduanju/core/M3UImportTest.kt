package app.iduanju.core

import app.iduanju.core.plugin.*
import org.json.*
import org.junit.*
import org.junit.Assert.*

/** Native M3U import must accept, name and reject exactly like scripts/source-compat/m3u_to_idj.py (shared cases). */
class M3UImportTest {
    private val cases = JSONObject(javaClass.getResource("/m3u-cases.json")!!.readText())

    @Test fun channelsDomainsAndMainJsMatchTheReviewedScript() {
        val accept = cases.getJSONArray("accept")
        assertTrue(accept.length() >= 4)
        for (i in 0 until accept.length()) {
            val c = accept.getJSONObject(i)
            val channels = M3UImport.parse(c.getString("m3u"), if (c.isNull("base")) null else c.getString("base"))
            val expected = c.getJSONArray("channels")
            assertEquals(c.getString("id"), expected.length(), channels.size)
            channels.forEachIndexed { j, ch ->
                val e = expected.getJSONObject(j)
                assertEquals(e.getString("title"), ch.title)
                assertEquals(e.getString("group"), ch.group)
                assertEquals(if (e.has("cover")) e.getString("cover") else null, ch.cover)
                assertEquals(e.getString("id"), ch.id)
                assertEquals(e.getString("url"), ch.url)
                val h = e.getJSONObject("headers")
                assertEquals(h.keys().asSequence().associateWith { h.getString(it) }, ch.headers)
            }
            val text = M3UImport.bundle(channels, c.getString("name"), c.getString("id"))
            val manifest = JSONObject(text).getJSONObject("manifest")
            assertEquals(c.getString("id"), c.getString("integrity"), manifest.getJSONObject("integrity").getJSONObject("files").getString("main.js"))
            assertEquals(c.getJSONArray("domains").toList(), manifest.getJSONObject("permissions").getJSONArray("http").toList())
            assertEquals(c.getJSONArray("domains").toList(), manifest.getJSONObject("permissions").getJSONArray("media").toList())
            val bundle = PluginBundle.parse(text)
            assertEquals(c.getString("id"), bundle.manifest.id)
            assertEquals(c.getString("integrity"), "sha256-" + java.util.Base64.getEncoder().encodeToString(java.security.MessageDigest.getInstance("SHA-256").digest(bundle.source.toByteArray())))
        }
    }

    @Test fun rejectsNonAddressCasesFromTheReviewedScript() {
        val reject = cases.getJSONArray("reject")
        assertTrue(reject.length() >= 30)
        val addressHostCodes = setOf("url_ambiguous_host", "url_invalid_host", "url_local_host")
        for (i in 0 until reject.length()) {
            val c = reject.getJSONObject(i)
            if (c.getString("code") in addressHostCodes) {
                if (c.getString("m3u").lineSequence().any { it.startsWith("http://") && !it.startsWith("#") }) {
                    val error = runCatching { M3UImport.parse(c.getString("m3u")) }.exceptionOrNull()
                    assertTrue(error is M3UImport.Rejected)
                    assertEquals("https_required", (error as M3UImport.Rejected).code)
                    continue
                }
                val channels = M3UImport.parse(c.getString("m3u"))
                assertFalse("${c.getString("code")} must not block a destination host/IP", channels.isEmpty())
                val bundle = PluginBundle.parse(M3UImport.bundle(channels, "X", "com.example.address"))
                assertTrue(bundle.manifest.problems().toString(), bundle.manifest.problems().isEmpty())
                continue
            }
            val error = runCatching {
                val channels = M3UImport.parse(c.getString("m3u"))
                if (c.has("id")) M3UImport.bundle(channels, "X", c.getString("id"))
            }.exceptionOrNull()
            assertTrue("${c.getString("code")} accepted: ${c.getString("m3u")}", error is M3UImport.Rejected)
            assertEquals(c.getString("m3u"), c.getString("code"), (error as M3UImport.Rejected).code)
        }
    }

    @Test fun m3uPreservesAddressDestinationsInManifestPermissions() {
        val text = """#EXTM3U
#EXTINF:-1,IPv4
https://127.0.0.1/live.m3u8
#EXTINF:-1,IPv6
https://[::1]/live.m3u8
#EXTINF:-1,Local
https://localhost/live.m3u8
#EXTINF:-1,PrivateName
https://receiver.local/live.m3u8
"""
        val bundle = PluginBundle.parse(M3UImport.bundle(M3UImport.parse(text), "Addresses", "com.example.address"))
        val permissions = bundle.manifest.raw.getJSONObject("permissions")
        val http = (0 until permissions.getJSONArray("http").length()).map { permissions.getJSONArray("http").getString(it) }.toSet()
        val ipv6 = "::1"
        assertEquals(setOf("127.0.0.1", ipv6, "localhost", "receiver.local"), http)
        assertTrue(bundle.manifest.problems().isEmpty())
    }

    @Test fun importIdsAndNamesAreStable() {
        assertEquals(M3UImport.importId("https://a.org/x.m3u"), M3UImport.importId("https://a.org/x.m3u"))
        assertTrue(Regex("com\\.idj\\.m3u\\.[0-9a-f]{12}").matches(M3UImport.importId("x")))
        assertEquals("公开 动画", M3UImport.nameFromUrl("https://a.org/lists/%E5%85%AC%E5%BC%80%20%E5%8A%A8%E7%94%BB.m3u?x=1"))
        assertNull(M3UImport.nameFromUrl("https://a.org/"))
        assertTrue(M3UImport.isChannelList("\uFEFF#EXTM3U\n"))
        assertFalse(M3UImport.isChannelList("{\"manifest\":{}}"))
    }
}
