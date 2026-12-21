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
            ),
        )

        val restored = SettingsStore.parseHomeFolders(SettingsStore.homeFoldersToJson(folders))
        assertEquals(folders, restored)
        assertTrue(restored.last().adult)
    }

    @Test
    fun adultPartitionsUsePortableMergeInsteadOfRawPrefsReplacement() {
        assertFalse(AppBackup.shouldBackupPrefKey("library", "adultHistoryFolders"))
        assertFalse(AppBackup.shouldBackupPrefKey("library", "adultHistory.folder-id"))
        assertFalse(AppBackup.shouldBackupPrefKey("library", "adultHistoryMeta.folder-id"))
        assertTrue(AppBackup.shouldBackupPrefKey("library", "history"))
    }
}
