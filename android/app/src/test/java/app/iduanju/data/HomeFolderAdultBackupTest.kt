package app.iduanju.data

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeFolderAdultBackupTest {
    @Test
    fun legacyFolderWithoutAdultFieldDefaultsToFalse() {
        val folders = SettingsStore.parseHomeFolders(
            JSONArray("""[{"id":"legacy","name":"旧文件夹","sourceKeys":["plugin:source"]}]"""),
        )

        assertEquals(1, folders.size)
        assertFalse(folders.single().adult)
        assertTrue(folders.single().confirmedSourceKeys.isEmpty())
    }

    @Test
    fun builtinHuangguoUsesCanonicalKeyAndAmbiguousPluginPrefixedKeyIsPreserved() {
        assertEquals("huangguo", SettingsStore.normalizeHomeKey("huangguo"))
        assertEquals("plugin:huangguo", SettingsStore.normalizeHomeKey("plugin:huangguo"))

        val folders = SettingsStore.parseHomeFolders(
            JSONArray(
                """[
                    {"id":"builtin","name":"内建黄瓜","sourceKeys":["huangguo"]},
                    {"id":"ambiguous-old-key","name":"旧 key 或同名插件","sourceKeys":["plugin:huangguo"]}
                ]""",
            ),
        )

        assertEquals(listOf("huangguo"), folders.first { it.id == "builtin" }.sourceKeys)
        assertEquals(listOf("plugin:huangguo"), folders.first { it.id == "ambiguous-old-key" }.sourceKeys)
    }

    @Test
    fun explicitAdultFolderMarkerSurvivesPortableBackupRoundTrip() {
        val folders = listOf(
            HomeFolder(
                id = "ordinary",
                name = "普通",
                sourceKeys = listOf("plugin:source-a"),
                lastActiveKey = "plugin:source-a",
                adult = false,
            ),
            HomeFolder(
                id = "adult",
                name = "收藏夹",
                sourceKeys = listOf("plugin:source-b"),
                lastActiveKey = "plugin:source-b",
                adult = true,
                confirmedSourceKeys = listOf("plugin:source-b"),
            ),
        )

        val restored = SettingsStore.parseHomeFolders(SettingsStore.homeFoldersToJson(folders))
        assertEquals(folders, restored)
        assertTrue(restored.last().adult)
        assertEquals(listOf("plugin:source-b"), restored.last().confirmedSourceKeys)
    }

    @Test
    fun adultPartitionsUsePortableMergeInsteadOfRawPrefsReplacement() {
        assertFalse(AppBackup.shouldBackupPrefKey("library", "adultHistoryFolders"))
        assertFalse(AppBackup.shouldBackupPrefKey("library", "adultHistory.folder-id"))
        assertFalse(AppBackup.shouldBackupPrefKey("library", "adultHistoryMeta.folder-id"))
        assertTrue(AppBackup.shouldBackupPrefKey("library", "history"))
    }
}
