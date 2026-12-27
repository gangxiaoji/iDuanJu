package app.iduanju.plugin

import app.iduanju.core.plugin.PluginException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class PluginExportTest {

    private fun bundle(id: String = "com.example.demo", version: String = "1.0.0"): ByteArray {
        val manifest = """
            {
              "schema": 1,
              "id": "$id",
              "name": "Demo 插件",
              "version": "$version",
              "author": {"name": "Tester"},
              "type": "video",
              "adult": false,
              "minAppVersion": "1.0.0",
              "entry": "main.js",
              "permissions": {"http": ["example.com"]},
              "capabilities": ["detail", "play"]
            }
        """.trimIndent()
        val text = """{"manifest":$manifest,"files":{"main.js":"export default {}"}}"""
        return text.toByteArray(Charsets.UTF_8)
    }

    @Test
    fun exportFileNameContainsNameIdAndVersion() {
        assertEquals(
            "哔哩哔哩-com.cue.bilibili-0.1.22.idjplugin",
            PluginStore.exportFileName("哔哩哔哩", "com.cue.bilibili", "0.1.22"),
        )
    }

    @Test
    fun exportFileNameSanitizesFilesystemUnsafeCharacters() {
        val name = PluginStore.exportFileName("A/B:C*D?E\"F<G>H|I", "com.example.demo", "1.0.0")
        assertEquals("A_B_C_D_E_F_G_H_I-com.example.demo-1.0.0.idjplugin", name)
        assertTrue(name.endsWith(".idjplugin"))
        assertTrue(name.none { it in "/\\:*?\"<>|" })
    }

    @Test
    fun exportFileNameFallsBackToIdWhenNameIsBlank() {
        assertEquals(
            "com.example.demo-1.0.0.idjplugin",
            PluginStore.exportFileName("  ", "com.example.demo", "1.0.0"),
        )
    }

    @Test
    fun validatedExportBytesReturnsImportableBundleUnchanged() {
        val bytes = bundle()
        // The same bytes must survive the importer's own parser untouched.
        assertArrayEquals(bytes, PluginStore.validatedExportBytes("com.example.demo", bytes))
    }

    @Test
    fun validatedExportBytesRejectsMismatchedPluginId() {
        try {
            PluginStore.validatedExportBytes("com.example.other", bundle())
            fail("mismatched plugin id must not export")
        } catch (e: PluginException) {
            assertTrue(e.message!!.contains("不匹配"))
        }
    }

    @Test
    fun validatedExportBytesRejectsNonPluginBytes() {
        try {
            PluginStore.validatedExportBytes("com.example.demo", "not a plugin".toByteArray())
            fail("non-plugin bytes must not export")
        } catch (_: PluginException) {
            // expected: the import parser rejects it
        }
    }
}
