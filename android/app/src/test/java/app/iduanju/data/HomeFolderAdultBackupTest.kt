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
    fun legacyAdultFolderConfirmsOnlySourcesWithOneCurrentOwner() {
        val unique = "cms:unique-source"
        val shared = "plugin:shared-source"
        val folders = listOf(
            HomeFolder(id = "adult", name = "18+", sourceKeys = listOf(unique, shared), adult = true),
            HomeFolder(id = "ordinary", name = "普通", sourceKeys = listOf(shared, "plugin:ordinary-source")),
        )

        val migrated = confirmUniqueAdultFolderSourceKeys(folders)

        assertEquals(listOf(unique), migrated.first().confirmedSourceKeys)
        assertTrue(migrated.last().confirmedSourceKeys.isEmpty())
        assertFalse(migrated.last().adult)
    }

    @Test
    fun adultFolderWithMissingEmptyOrPartialConfirmationMigratesOnlyUniqueSources() {
        val folders = SettingsStore.parseHomeFolders(
            JSONArray(
                """[
                    {"id":"legacy-adult","name":"旧18+","sourceKeys":["plugin:unique","plugin:shared"],"adult":true},
                    {"id":"ordinary","name":"普通","sourceKeys":["plugin:shared"]},
                    {"id":"explicit-empty","name":"未确认18+","sourceKeys":["plugin:explicit-empty"],"adult":true,"confirmedSourceKeys":[]},
                    {"id":"partial","name":"部分确认18+","sourceKeys":["plugin:confirmed","plugin:legacy"],"adult":true,"confirmedSourceKeys":["plugin:confirmed"]}
                ]""",
            ),
        )

        assertEquals(listOf("plugin:unique"), folders.single { it.id == "legacy-adult" }.confirmedSourceKeys)
        assertEquals(listOf("plugin:explicit-empty"), folders.single { it.id == "explicit-empty" }.confirmedSourceKeys)
        assertEquals(listOf("plugin:confirmed", "plugin:legacy"), folders.single { it.id == "partial" }.confirmedSourceKeys)
        assertTrue(folders.single { it.id == "ordinary" }.confirmedSourceKeys.isEmpty())
    }

    @Test
    fun markingOneFolderAdultDoesNotConfirmOtherAdultFolders() {
        val unique = "plugin:unique"
        val alreadyAdult = HomeFolder(id = "already-adult", name = "旧18+", sourceKeys = listOf(unique), adult = true)
        val newlyAdult = HomeFolder(id = "new-adult", name = "新18+", sourceKeys = listOf("plugin:new"), adult = true)

        val confirmed = confirmUniqueAdultFolderSourceKeys(
            listOf(alreadyAdult, newlyAdult),
            onlyFolderIds = setOf("new-adult"),
        )

        assertTrue(confirmed.first().confirmedSourceKeys.isEmpty())
        assertEquals(listOf("plugin:new"), confirmed.last().confirmedSourceKeys)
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
