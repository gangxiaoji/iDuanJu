package app.iduanju.data

import android.content.Context
import android.os.Looper
import android.util.Base64
import app.iduanju.IdjApp
import app.iduanju.core.cms.MacCMS
import app.iduanju.core.plugin.PluginVideo
import app.iduanju.ui.detail.DetailSourceSession
import app.iduanju.ui.home.HomeAdultAccess
import app.iduanju.ui.home.adultHomeFolderIds
import app.iduanju.ui.home.adultHomeFolderSourceKeys
import app.iduanju.ui.home.clearVisibleHomeHistory
import app.iduanju.ui.home.homeFolderOriginForSeriesId
import app.iduanju.ui.home.playbackOriginForHistoryWrite
import app.iduanju.ui.home.progressForHomeFolder
import app.iduanju.ui.home.visibleHomeProgress
import app.iduanju.ui.home.visibleHomeProgressForSource
import app.iduanju.ui.home.pendingHomeFolderMove
import app.iduanju.ui.home.resolvePendingHomeFolderMove
import app.iduanju.ui.player.persistPlaybackProgress
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(application = IdjApp::class, sdk = [35])
class AdultHistoryBackupRestoreE2ETest {
    @Before
    fun waitForAppStoresToInitialize() {
        val app = RuntimeEnvironment.getApplication() as IdjApp
        val ready = CompletableFuture<Unit>()
        Thread {
            try {
                runBlocking { app.tvbox.flushForBackup() }
                ready.complete(Unit)
            } catch (failure: Throwable) {
                ready.completeExceptionally(failure)
            }
        }.start()

        val mainLooper = Shadows.shadowOf(Looper.getMainLooper())
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30)
        while (!ready.isDone && System.nanoTime() < deadline) {
            mainLooper.idle()
            Thread.sleep(10)
        }
        mainLooper.idle()
        ready.get(1, TimeUnit.SECONDS)
    }

    @Test
    fun actualArchiveRoundTripRestoresAdultProgressAndAppliesDeleteTombstone() = runBlocking {
        val app = RuntimeEnvironment.getApplication() as IdjApp
        val context: Context = app
        val folder = app.settings.createFolder(
            name = "成人记录往返",
            sourceKeys = listOf("plugin:adult-backup-roundtrip"),
            adult = true,
        )
        val kept = progress("adult-kept", folder.id, updatedAt = 500L)
        val deleted = progress("adult-deleted", folder.id, updatedAt = 100L)
        app.library.record(kept)
        app.library.record(deleted)
        app.library.removeProgress(deleted)

        // Exercise the real archive API, which enters createBackupJsonImpl before encoding.
        val archive = AppBackup.createBackupData(context)
        val portable = AppBackup.parseArchive(archive).getJSONObject("portable")
        val archivedRows = portable.getJSONArray("progress")
        assertEquals(1, archivedRows.length())
        assertEquals(kept.seriesId, archivedRows.getJSONObject(0).optString("sid"))
        assertEquals(folder.id, archivedRows.getJSONObject(0).optString("homeGroupId"))
        assertTrue(archivedRows.getJSONObject(0).optBoolean("homeGroupAdult"))
        val archivedMeta = WatchHistoryMeta.fromJSON(portable.getJSONObject("progressMeta"))
        val deletedAt = archivedMeta.adultDeleted[folder.id]?.get(deleted.seriesId)
        assertNotNull("portable archive must contain the adult delete tombstone", deletedAt)

        // Adult partitions use only the portable merge path, not raw SharedPreferences replacement.
        val prefs = JSONObject(String(AppBackup.unb64(AppBackup.parseArchive(archive).getString("androidPrefsBase64")), Charsets.UTF_8))
            .getJSONObject("library")
        assertFalse(prefs.has("adultHistoryFolders"))
        assertFalse(prefs.keys().asSequence().any { it.startsWith("adultHistory.") || it.startsWith("adultHistoryMeta.") })

        // Simulate a destination device that still has a stale copy of the deleted row and no tombstone.
        seedStaleAdultRecord(context, folder.id, deleted)
        app.library.reloadFromPrefs()
        assertEquals(listOf(deleted.seriesId), app.library.historyForFolder(folder.id, folderAdult = true, adultUnlocked = true, adultFolderIds = setOf(folder.id)).map { it.seriesId })

        // The real restore API parses the archive and enters restoreImpl.
        AppBackup.restore(context, archive)

        val restored = app.library.historyForFolder(folder.id, folderAdult = true, adultUnlocked = true, adultFolderIds = setOf(folder.id))
        assertEquals(listOf(kept.seriesId), restored.map { it.seriesId })
        assertEquals(kept.episodeNumber, restored.single().episodeNumber)
        assertEquals(deletedAt, app.library.watchHistoryMeta().adultDeleted[folder.id]?.get(deleted.seriesId))
    }

    @Test
    fun actualArchiveRestoreAppliesAdultFolderClearTombstoneToStaleRows() = runBlocking {
        val app = RuntimeEnvironment.getApplication() as IdjApp
        val context: Context = app
        val folder = app.settings.createFolder(
            name = "成人清空往返",
            sourceKeys = listOf("plugin:adult-clear-roundtrip"),
            adult = true,
        )
        val cleared = progress("adult-cleared", folder.id, updatedAt = 200L)
        app.library.record(cleared)
        app.library.clearHistory()

        val archive = AppBackup.createBackupData(context)
        val portable = AppBackup.parseArchive(archive).getJSONObject("portable")
        assertEquals(0, portable.getJSONArray("progress").length())
        val archivedMeta = WatchHistoryMeta.fromJSON(portable.getJSONObject("progressMeta"))
        val clearAt = archivedMeta.adultClearedAt[folder.id]
        assertNotNull("portable archive must contain the adult folder clear tombstone", clearAt)
        assertTrue(clearAt!! > cleared.updatedAt)

        seedStaleAdultRecord(context, folder.id, cleared)
        app.library.reloadFromPrefs()
        assertEquals(listOf(cleared.seriesId), app.library.historyForFolder(folder.id, folderAdult = true, adultUnlocked = true, adultFolderIds = setOf(folder.id)).map { it.seriesId })

        AppBackup.restore(context, archive)

        assertTrue(app.library.historyForFolder(folder.id, folderAdult = true, adultUnlocked = true, adultFolderIds = setOf(folder.id)).isEmpty())
        assertEquals(clearAt, app.library.watchHistoryMeta().adultClearedAt[folder.id])
    }

    @Test
    fun sourceSwitchKeepsKnownFolderOriginForLaterAdultLockButPreservesUnknownLegacy() {
        val app = RuntimeEnvironment.getApplication() as IdjApp
        val folder = app.settings.createFolder(
            name = "切源来源元数据回归",
            sourceKeys = listOf("plugin:source-switch-origin-${System.nanoTime()}"),
            adult = false,
        )
        val current = WatchProgress(
            seriesId = "source-switch-current-${folder.id}",
            title = "当前片源",
            cover = "",
            episodeIndex = 2,
            episodeNumber = 3,
            seconds = 42.0,
            duration = 90.0,
            updatedAt = 500L,
        )
        val switched = current.forSwitchedSource(
            targetSeriesId = "source-switch-target-${folder.id}",
            targetTitle = "切换后的片源",
            targetCover = "",
            updatedAt = 600L,
            origin = HomeFolderPlaybackOrigin(folder.id, folder.adult),
        )
        assertEquals(folder.id, switched.homeGroupId)
        assertFalse(switched.homeGroupAdult)

        val unknownLegacy = WatchProgress(
            seriesId = "unknown-legacy-${folder.id}",
            title = "旧记录",
            cover = "",
            episodeIndex = 0,
            episodeNumber = 1,
            seconds = 10.0,
            duration = 60.0,
            updatedAt = 550L,
        )
        app.library.record(switched)
        app.library.record(unknownLegacy)

        app.settings.updateFolder(folder.copy(adult = true))
        val adultIds = app.settings.homeFolders.filter { it.adult }.map { it.id }.toSet()
        assertTrue(folder.id in adultIds)
        val lockedContinueWatching = app.library.visibleContinueWatching(adultIds, adultUnlocked = false)
        assertTrue(lockedContinueWatching.none { it.seriesId == switched.seriesId })
        assertNotNull(lockedContinueWatching.firstOrNull { it.seriesId == unknownLegacy.seriesId })
        assertTrue(app.library.history.any { it.seriesId == switched.seriesId })
    }

    @Test
    fun repeatedDetailSourceSwitchesKeepOriginForExistingTargetsAndSubsequentPlayerWrites() {
        val app = RuntimeEnvironment.getApplication() as IdjApp
        val suffix = System.nanoTime().toString()
        val pluginA = "switch-a-$suffix"
        val siteB = "switch-b-$suffix"
        val pluginC = "switch-c-$suffix"
        val sidA = PluginVideo.sid(pluginA, "series-a")
        val sidB = MacCMS.sid(siteB, "series-b")
        val sidC = PluginVideo.sid(pluginC, "series-c")
        val folder = app.settings.createFolder(
            name = "重复切源 origin 回归",
            sourceKeys = listOf("plugin:$pluginA", "cms:$siteB", "plugin:$pluginC"),
            adult = false,
        )
        val origin = HomeFolderPlaybackOrigin(folder.id, adult = false)
        val initialSession = DetailSourceSession(sidA, origin)
        val current = progress(sidA, folder.id, updatedAt = 500L).copy(homeGroupAdult = false, seconds = 42.0)
        app.library.record(current)

        val existingB = progress(sidB, "", updatedAt = 400L).copy(homeGroupAdult = false, seconds = 17.0)
        app.library.record(existingB)
        val firstSession = initialSession.switchTo(sidB)
        val switchedB = switchedSourceProgress(
            current = current,
            target = existingB,
            targetSeriesId = sidB,
            targetTitle = "已有历史 B",
            targetCover = "",
            updatedAt = 600L,
            origin = firstSession.homeFolderOrigin,
        )!!
        assertEquals(17.0, switchedB.seconds, 0.001)
        assertEquals(folder.id, switchedB.homeGroupId)
        app.library.record(switchedB)

        val playerWriteB = switchedB.copy(seconds = 37.0, updatedAt = 700L)
            .withHomeFolderOrigin(firstSession.homeFolderOrigin)
        app.library.record(playerWriteB)
        assertEquals(37.0, app.library.history.first { it.seriesId == sidB }.seconds, 0.001)
        assertEquals(folder.id, app.library.history.first { it.seriesId == sidB }.homeGroupId)

        val existingC = progress(sidC, "", updatedAt = 450L).copy(homeGroupAdult = false, seconds = 23.0)
        app.library.record(existingC)
        val secondSession = firstSession.switchTo(sidC)
        val currentB = app.library.history.first { it.seriesId == sidB }
        val switchedC = switchedSourceProgress(
            current = currentB,
            target = existingC,
            targetSeriesId = sidC,
            targetTitle = "已有历史 C",
            targetCover = "",
            updatedAt = 800L,
            origin = secondSession.homeFolderOrigin,
        )!!
        assertEquals(23.0, switchedC.seconds, 0.001)
        assertEquals(folder.id, switchedC.homeGroupId)
        app.library.record(switchedC)

        val playerWriteC = switchedC.copy(seconds = 51.0, updatedAt = 900L)
            .withHomeFolderOrigin(secondSession.homeFolderOrigin)
        app.library.record(playerWriteC)
        assertEquals(sidC, secondSession.activeSid)
        assertEquals(origin, secondSession.homeFolderOrigin)
        assertEquals(51.0, app.library.history.first { it.seriesId == sidC }.seconds, 0.001)
        assertEquals(folder.id, app.library.history.first { it.seriesId == sidC }.homeGroupId)

        app.settings.updateFolder(folder.copy(adult = true))
        val adultIds = app.settings.homeFolders.filter { it.adult }.map { it.id }.toSet()
        val adultSourceKeys = adultHomeFolderSourceKeys(app.settings.homeFolders)
        val lockedHistory = app.library.visibleHistory(adultIds, adultUnlocked = false, adultFolderSourceKeys = adultSourceKeys)
        val lockedContinue = app.library.visibleContinueWatching(adultIds, adultUnlocked = false, adultFolderSourceKeys = adultSourceKeys)
        assertTrue(lockedHistory.none { it.seriesId == sidB || it.seriesId == sidC })
        assertTrue(lockedContinue.none { it.seriesId == sidB || it.seriesId == sidC })
        assertEquals(51.0, app.library.visibleHistory(adultIds, adultUnlocked = true, adultFolderSourceKeys = adultSourceKeys)
            .first { it.seriesId == sidC }.seconds, 0.001)
    }

    @Test
    fun persistedLegacyAdultFolderMigratesAndHidesBlankIdContinueWatchingHistory() {
        val app = RuntimeEnvironment.getApplication() as IdjApp
        val siteKey = "legacy-adult-migration-${System.nanoTime()}"
        val sourceKey = "cms:$siteKey"
        val folder = app.settings.createFolder(
            name = "旧成人文件夹迁移回归",
            sourceKeys = listOf(sourceKey),
            adult = true,
            confirmedSourceKeys = emptyList(),
        )
        val legacyRow = progress(MacCMS.sid(siteKey, "legacy-series"), "", updatedAt = 900L)
            .copy(homeGroupAdult = false)
        app.library.record(legacyRow)

        // Simulate the persisted legacy shape: adult=true, with no confirmedSourceKeys field.
        val savedFolders = SettingsStore.homeFoldersToJson(app.settings.homeFolders)
        for (i in 0 until savedFolders.length()) {
            val saved = savedFolders.getJSONObject(i)
            if (saved.optString("id") == folder.id) saved.remove("confirmedSourceKeys")
        }
        app.getSharedPreferences("idj", Context.MODE_PRIVATE).edit()
            .putString(SettingsStore.KEY_HOME_FOLDERS, savedFolders.toString())
            .commit()
        app.settings.reloadFromPrefs()

        val migrated = app.settings.homeFolders.single { it.id == folder.id }
        assertEquals(listOf(sourceKey), migrated.confirmedSourceKeys)
        val adultIds = adultHomeFolderIds(app.settings.homeFolders)
        val adultSourceKeys = adultHomeFolderSourceKeys(app.settings.homeFolders)
        val lockedHistory = app.library.visibleHistory(adultIds, adultUnlocked = false, adultFolderSourceKeys = adultSourceKeys)
        val lockedContinue = app.library.visibleContinueWatching(adultIds, adultUnlocked = false, adultFolderSourceKeys = adultSourceKeys)

        assertNull(lockedHistory.firstOrNull { it.seriesId == legacyRow.seriesId })
        assertNull(lockedContinue.firstOrNull { it.seriesId == legacyRow.seriesId })
        assertNotNull("filtering must not delete the stored history", app.library.history.firstOrNull { it.seriesId == legacyRow.seriesId })
    }

    @Test
    fun persistedAdultFolderWithExplicitEmptyConfirmationHidesLegacyPluginHistory() {
        val app = RuntimeEnvironment.getApplication() as IdjApp
        val pluginIds = listOf(
            "com.idj.bundled.51duanju",
            "com.idj.ext.chengguo",
            "com.idj.ext.dsd",
        )
        val folderId = "legacy-plugin-adult-${System.nanoTime()}"
        val sourceKeys = pluginIds.map { "plugin:$it" }
        val folder = HomeFolder(
            id = folderId,
            name = "旧 key 迁移回归",
            sourceKeys = sourceKeys,
            adult = true,
            confirmedSourceKeys = emptyList(),
        )
        val rows = pluginIds.mapIndexed { index, pluginId ->
            progress(PluginVideo.sid(pluginId, "legacy-series-$index"), "", updatedAt = 920L + index)
                .copy(homeGroupAdult = false)
        }
        rows.forEach(app.library::record)

        // This matches an older build that persisted the new field as [] before migration ran.
        val savedFolders = SettingsStore.homeFoldersToJson(app.settings.homeFolders + folder)
        app.getSharedPreferences("idj", Context.MODE_PRIVATE).edit()
            .putString(SettingsStore.KEY_HOME_FOLDERS, savedFolders.toString())
            .commit()
        app.settings.reloadFromPrefs()

        val migrated = app.settings.homeFolders.single { it.id == folderId }
        assertEquals(sourceKeys, migrated.confirmedSourceKeys)
        val adultIds = adultHomeFolderIds(app.settings.homeFolders)
        val adultSources = adultHomeFolderSourceKeys(app.settings.homeFolders)
        val visible = app.library.visibleContinueWatching(adultIds, adultUnlocked = false, adultFolderSourceKeys = adultSources)
        rows.forEach { row ->
            assertNull("legacy history should be hidden for ${row.seriesId}", visible.firstOrNull { it.seriesId == row.seriesId })
            assertNotNull("filtering must preserve stored history", app.library.history.firstOrNull { it.seriesId == row.seriesId })
        }
    }

    @Test
    fun markingAnExistingFolderAdultConfirmsItsUniqueSourcesImmediately() {
        val app = RuntimeEnvironment.getApplication() as IdjApp
        val siteKey = "legacy-adult-toggle-${System.nanoTime()}"
        val sourceKey = "cms:$siteKey"
        val folder = app.settings.createFolder(
            name = "普通文件夹改 18+ 回归",
            sourceKeys = listOf(sourceKey),
            adult = false,
        )
        val legacyRow = progress(MacCMS.sid(siteKey, "legacy-series"), "", updatedAt = 910L)
            .copy(homeGroupAdult = false)
        app.library.record(legacyRow)

        assertTrue(app.settings.updateFolder(folder.copy(adult = true)))

        val migrated = app.settings.homeFolders.single { it.id == folder.id }
        assertEquals(listOf(sourceKey), migrated.confirmedSourceKeys)
        val keys = adultHomeFolderSourceKeys(app.settings.homeFolders)
        assertNull(app.library.visibleContinueWatching(setOf(folder.id), adultUnlocked = false, adultFolderSourceKeys = keys)
            .firstOrNull { it.seriesId == legacyRow.seriesId })
    }

    @Test
    fun oldBlankFolderHistoryUsesOnlyExactCurrentAdultSourceKeyAndSurvivesLockedClear() {
        val app = RuntimeEnvironment.getApplication() as IdjApp
        val siteKey = "legacy-source-${System.nanoTime()}"
        val folder = app.settings.createFolder(
            name = "旧 SID 映射回归",
            sourceKeys = listOf("cms:$siteKey"),
            adult = false,
            confirmedSourceKeys = listOf("cms:$siteKey"),
        )
        val mappedLegacy = progress(MacCMS.sid(siteKey, "legacy-series"), "", updatedAt = 500L).copy(homeGroupAdult = false)
        val explicitDifferentFolder = progress(MacCMS.sid(siteKey, "other-folder-series"), "ordinary-folder", updatedAt = 450L)
            .copy(homeGroupAdult = false)
        val nonMatchingKnownSource = progress(MacCMS.sid("other-$siteKey", "series"), "", updatedAt = 400L)
            .copy(homeGroupAdult = false)
        val unknown = progress("unmapped-legacy-$siteKey", "", updatedAt = 350L).copy(homeGroupAdult = false)
        val missingSid = progress("", "", updatedAt = 300L).copy(homeGroupAdult = false)
        val bareNumeric = progress("1234567890123", "", updatedAt = 250L).copy(homeGroupAdult = false)
        listOf(mappedLegacy, explicitDifferentFolder, nonMatchingKnownSource, unknown, missingSid, bareNumeric).forEach(app.library::record)

        app.settings.updateFolder(folder.copy(adult = true))
        val adultIds = app.settings.homeFolders.filter { it.adult }.map { it.id }.toSet()
        val adultSourceKeys = adultHomeFolderSourceKeys(app.settings.homeFolders)
        val lockedHistory = app.library.visibleHistory(adultIds, adultUnlocked = false, adultFolderSourceKeys = adultSourceKeys)
        val lockedContinue = app.library.visibleContinueWatching(adultIds, adultUnlocked = false, adultFolderSourceKeys = adultSourceKeys)
        assertNull(lockedHistory.firstOrNull { it.seriesId == mappedLegacy.seriesId })
        assertNull(lockedContinue.firstOrNull { it.seriesId == mappedLegacy.seriesId })
        // Folder publish now reruns the same repair as startup: this row's SID has a unique
        // confirmed adult owner, so it is sealed into the adult partition (hidden while locked)
        // even though its stored folder id pointed elsewhere, matching post-restart behavior.
        assertNull(lockedHistory.firstOrNull { it.seriesId == explicitDifferentFolder.seriesId })
        assertNotNull(lockedHistory.firstOrNull { it.seriesId == nonMatchingKnownSource.seriesId })
        assertNotNull(lockedHistory.firstOrNull { it.seriesId == unknown.seriesId })
        assertNotNull(lockedHistory.firstOrNull { it.seriesId == missingSid.seriesId })
        assertNotNull(lockedHistory.firstOrNull { it.seriesId == bareNumeric.seriesId })
        assertNull(confirmedHomeSourceKeyForHistorySid(bareNumeric.seriesId))

        val unlocked = app.library.visibleHistory(adultIds, adultUnlocked = true, adultFolderSourceKeys = adultSourceKeys)
        assertNotNull(unlocked.firstOrNull { it.seriesId == mappedLegacy.seriesId })
        val adultFolderRows = app.library.historyForFolder(
            folderId = folder.id,
            folderAdult = true,
            adultUnlocked = true,
            adultFolderIds = adultIds,
            adultFolderSourceKeys = adultSourceKeys,
            folderSourceKeys = folder.sourceKeys.toSet(),
        )
        assertNotNull(adultFolderRows.firstOrNull { it.seriesId == mappedLegacy.seriesId })

        app.library.clearVisibleHomeHistory(
            adultUnlocked = false,
            adultFolderIds = adultIds,
            adultFolderSourceKeys = adultSourceKeys,
        )
        val adultRowsAfterClear = app.library.historyForFolder(
            folderId = folder.id,
            folderAdult = true,
            adultUnlocked = true,
            adultFolderIds = adultIds,
            adultFolderSourceKeys = adultSourceKeys,
            folderSourceKeys = folder.sourceKeys.toSet(),
        )
        assertNotNull(adultRowsAfterClear.firstOrNull { it.seriesId == mappedLegacy.seriesId })
        assertNotNull(adultRowsAfterClear.firstOrNull { it.seriesId == explicitDifferentFolder.seriesId })
        assertNull(app.library.watchHistoryMeta().deleted[mappedLegacy.seriesId])
        assertNotNull(app.library.watchHistoryMeta().deleted[unknown.seriesId])
    }

    @Test
    fun switchingToExistingTargetInDifferentAdultFolderKeepsAttributionThroughPlayerWriteback() {
        val app = RuntimeEnvironment.getApplication() as IdjApp
        val access = HomeAdultAccess.state
        val wasUnlocked = access.unlocked
        val tapBase = System.currentTimeMillis()
        if (!wasUnlocked) {
            access.interruptSequence()
            repeat(5) { access.recordHomeTap(tapBase + it) }
        }
        try {
            val suffix = System.nanoTime().toString()
            val pluginId = "switch-origin-a-$suffix"
            val siteKey = "switch-origin-b-$suffix"
            val currentFolder = app.settings.createFolder(
                name = "切源起始普通文件夹",
                sourceKeys = listOf("plugin:$pluginId"),
                adult = false,
            )
            val targetFolder = app.settings.createFolder(
                name = "目标历史成人文件夹",
                sourceKeys = listOf("cms:$siteKey"),
                adult = true,
                confirmedSourceKeys = listOf("cms:$siteKey"),
            )
            val unrelatedFolder = app.settings.createFolder(
                name = "同 SID 无关普通文件夹",
                sourceKeys = listOf("plugin:unrelated-$suffix"),
                adult = false,
            )
            val currentSid = PluginVideo.sid(pluginId, "current-series")
            val targetSid = MacCMS.sid(siteKey, "existing-target-series")
            val blankTargetSid = MacCMS.sid(siteKey, "legacy-blank-folder-target")
            val currentOrigin = HomeFolderPlaybackOrigin(currentFolder.id, adult = false)
            val current = progress(currentSid, currentFolder.id, updatedAt = 500L).copy(homeGroupAdult = false, seconds = 41.0)
            val existingTarget = progress(targetSid, targetFolder.id, updatedAt = 450L).copy(homeGroupAdult = true, seconds = 19.0)
            val unrelatedSameSid = progress(targetSid, unrelatedFolder.id, updatedAt = 800L).copy(homeGroupAdult = false, seconds = 7.0)
            val legacyBlankTarget = progress(blankTargetSid, "", updatedAt = 460L).copy(homeGroupAdult = false, seconds = 13.0)
            app.library.record(current)
            app.library.record(existingTarget)
            app.library.record(unrelatedSameSid)
            app.library.record(legacyBlankTarget)

            val currentRow = app.library.progressForHomeFolder(currentSid, currentOrigin)
            val globalLatest = app.library.visibleHomeProgress(targetSid)
            val targetMatch = app.library.visibleHomeProgressForSource(targetSid, currentOrigin)
            val visibleTarget = targetMatch?.progress
            assertNotNull(currentRow)
            assertEquals("naïve SID-only lookup selects the newer unrelated row", unrelatedFolder.id, globalLatest?.homeGroupId)
            assertNotNull(visibleTarget)
            assertEquals(targetFolder.id, visibleTarget?.homeGroupId)
            assertTrue(visibleTarget?.homeGroupAdult == true)

            val blankTargetMatch = requireNotNull(app.library.visibleHomeProgressForSource(blankTargetSid, currentOrigin))
            assertEquals("a blank legacy folder ID is resolved only through its exact sourceKey", targetFolder.id, blankTargetMatch.origin?.folderId)
            assertTrue(blankTargetMatch.origin?.adult == true)
            val blankTargetSession = DetailSourceSession(currentSid, currentOrigin)
                .switchTo(blankTargetSid, blankTargetMatch.origin)
            val switchedBlankTarget = switchedSourceProgress(
                current = currentRow,
                target = blankTargetMatch.progress,
                targetSeriesId = blankTargetSid,
                targetTitle = "旧记录映射成人目标文件夹",
                targetCover = "",
                updatedAt = 620L,
                origin = blankTargetMatch.origin ?: currentOrigin,
            )!!
            assertEquals(targetFolder.id, switchedBlankTarget.homeGroupId)
            assertTrue(switchedBlankTarget.homeGroupAdult)
            app.library.record(switchedBlankTarget)
            val blankTargetWrite = switchedBlankTarget.copy(seconds = 29.0, updatedAt = 680L)
            assertTrue(persistPlaybackProgress(app.library, blankTargetWrite, blankTargetSession.homeFolderOrigin, adultUnlocked = access.unlocked))
            val savedBlankTarget = app.library.historyForFolder(
                folderId = targetFolder.id,
                folderAdult = true,
                adultUnlocked = access.unlocked,
                adultFolderIds = setOf(targetFolder.id),
                folderSourceKeys = targetFolder.sourceKeys.toSet(),
            ).first { it.seriesId == blankTargetSid }
            assertEquals(targetFolder.id, savedBlankTarget.homeGroupId)
            assertTrue(savedBlankTarget.homeGroupAdult)
            assertEquals(29.0, savedBlankTarget.seconds, 0.001)

            val nextSession = DetailSourceSession(currentSid, currentOrigin).switchTo(targetSid, targetMatch?.origin)
            val switched = switchedSourceProgress(
                current = currentRow,
                target = visibleTarget,
                targetSeriesId = targetSid,
                targetTitle = "已有目标记录",
                targetCover = "",
                updatedAt = 600L,
                origin = targetMatch?.origin ?: currentOrigin,
            )!!
            assertEquals(targetFolder.id, switched.homeGroupId)
            assertTrue(switched.homeGroupAdult)
            assertEquals(19.0, switched.seconds, 0.001)
            app.library.record(switched)

            val noExistingTarget = switchedSourceProgress(
                current = currentRow,
                target = null,
                targetSeriesId = MacCMS.sid(siteKey, "no-existing-target"),
                targetTitle = "无已有历史",
                targetCover = "",
                updatedAt = 650L,
                origin = currentOrigin,
            )!!
            assertEquals(currentFolder.id, noExistingTarget.homeGroupId)
            assertFalse(noExistingTarget.homeGroupAdult)
            val noTargetSession = DetailSourceSession(currentSid, currentOrigin).switchTo(noExistingTarget.seriesId)
            assertEquals(currentFolder.id, noTargetSession.homeFolderOrigin?.folderId)
            val noTargetWrite = noExistingTarget.copy(seconds = 46.0, updatedAt = 660L)
            assertTrue(persistPlaybackProgress(app.library, noTargetWrite, noTargetSession.homeFolderOrigin, adultUnlocked = access.unlocked))
            val savedNoTarget = app.library.history.first { it.seriesId == noExistingTarget.seriesId }
            assertEquals(currentFolder.id, savedNoTarget.homeGroupId)
            assertFalse(savedNoTarget.homeGroupAdult)
            assertEquals(46.0, savedNoTarget.seconds, 0.001)

            val decoyCurrentSid = PluginVideo.sid("unrelated-$suffix", "current-only-in-decoy-folder")
            val decoyCurrent = progress(decoyCurrentSid, unrelatedFolder.id, updatedAt = 750L)
                .copy(homeGroupAdult = false, seconds = 58.0)
            app.library.record(decoyCurrent)
            val fallbackCurrent = app.library.progressForHomeFolder(decoyCurrentSid, currentOrigin)
            assertEquals("explicit ordinary-folder lookup fell back to the unrelated same-SID row", unrelatedFolder.id, fallbackCurrent?.homeGroupId)

            val noExactTargetSid = MacCMS.sid(siteKey, "no-exact-target-with-decoy-current")
            assertNull(app.library.visibleHomeProgressForSource(noExactTargetSid, currentOrigin))
            val directNoTargetCopy = requireNotNull(fallbackCurrent).forSwitchedSource(
                targetSeriesId = noExactTargetSid,
                targetTitle = "异 folder current decoy 后切源",
                targetCover = "",
                updatedAt = 760L,
                origin = currentOrigin,
            )
            assertEquals(currentFolder.id, directNoTargetCopy.homeGroupId)
            val switchedFromDecoy = switchedSourceProgress(
                current = fallbackCurrent,
                target = null,
                targetSeriesId = noExactTargetSid,
                targetTitle = "异 folder current decoy 后切源",
                targetCover = "",
                updatedAt = 760L,
                origin = currentOrigin,
            )!!
            assertEquals(currentFolder.id, switchedFromDecoy.homeGroupId)
            assertEquals(directNoTargetCopy.homeGroupId, switchedFromDecoy.homeGroupId)
            val withDetailOrigin = switchedFromDecoy.withHomeFolderOrigin(currentOrigin)
            assertEquals(currentFolder.id, withDetailOrigin.homeGroupId)
            val decoySession = DetailSourceSession(decoyCurrentSid, currentOrigin).switchTo(noExactTargetSid)
            assertEquals(currentFolder.id, decoySession.homeFolderOrigin?.folderId)
            val decoyPlayerWrite = withDetailOrigin.copy(seconds = 61.0, updatedAt = 770L)
            assertTrue(persistPlaybackProgress(app.library, decoyPlayerWrite, decoySession.homeFolderOrigin, adultUnlocked = access.unlocked))
            val savedFromDecoy = app.library.history.first { it.seriesId == noExactTargetSid }
            assertEquals(currentFolder.id, savedFromDecoy.homeGroupId)
            assertFalse(savedFromDecoy.homeGroupAdult)
            assertEquals(61.0, savedFromDecoy.seconds, 0.001)
            assertEquals(unrelatedFolder.id, app.library.history.first { it.seriesId == decoyCurrentSid }.homeGroupId)

            val playerWrite = switched.copy(seconds = 53.0, updatedAt = 700L)
            assertTrue(persistPlaybackProgress(app.library, playerWrite, nextSession.homeFolderOrigin, adultUnlocked = access.unlocked))

            val adultIds = app.settings.homeFolders.filter { it.adult }.map { it.id }.toSet()
            val adultKeys = adultHomeFolderSourceKeys(app.settings.homeFolders)
            val saved = app.library.historyForFolder(
                folderId = targetFolder.id,
                folderAdult = true,
                adultUnlocked = access.unlocked,
                adultFolderIds = adultIds,
                adultFolderSourceKeys = adultKeys,
                folderSourceKeys = targetFolder.sourceKeys.toSet(),
            ).first { it.seriesId == targetSid }
            assertEquals(targetFolder.id, saved.homeGroupId)
            assertTrue(saved.homeGroupAdult)
            assertEquals(53.0, saved.seconds, 0.001)
            val unrelatedStillStored = app.library.history.first { it.seriesId == targetSid }
            assertEquals(unrelatedFolder.id, unrelatedStillStored.homeGroupId)
            assertEquals(7.0, unrelatedStillStored.seconds, 0.001)
        } finally {
            access.interruptSequence()
            if (!wasUnlocked && access.unlocked) {
                repeat(5) { access.recordHomeTap(tapBase + 10L + it) }
            }
        }
    }

    @Test
    fun lockedContinueWatchingMapsStrictTdlibAndLegacyHuangguoSidsButKeepsMalformedRows() {
        val app = RuntimeEnvironment.getApplication() as IdjApp
        val folder = app.settings.createFolder(
            name = "Telegram 与黄果旧 SID 严格映射回归",
            sourceKeys = listOf("channels", "huangguo"),
            adult = true,
            confirmedSourceKeys = listOf("channels", "huangguo"),
        )
        assertEquals(listOf("channels", "huangguo"), folder.sourceKeys)
        val validTd = progress("td:-1001234567890:42:0", "", updatedAt = 600L).copy(homeGroupAdult = false)
        val validLegacyHuangguo = progress("hg:video:legacy/id", "", updatedAt = 500L).copy(homeGroupAdult = false)
        val malformedTd = progress("td:not-a-chat:42:0", "", updatedAt = 400L).copy(homeGroupAdult = false)
        val malformedLegacyHuangguo = progress("hg:garbage", "", updatedAt = 300L).copy(homeGroupAdult = false)
        val malformedCanonicalHuangguo = progress("huangguo:unknown:legacy-id", "", updatedAt = 200L).copy(homeGroupAdult = false)
        val sameNamePluginSid = PluginVideo.sid("huangguo", "same-name-${System.nanoTime()}")
        val sameNamePlugin = progress(sameNamePluginSid, "", updatedAt = 150L).copy(homeGroupAdult = false)
        listOf(validTd, validLegacyHuangguo, malformedTd, malformedLegacyHuangguo, malformedCanonicalHuangguo, sameNamePlugin)
            .forEach(app.library::record)

        val adultIds = setOf(folder.id)
        val adultSourceKeys = adultHomeFolderSourceKeys(listOf(folder))
        val lockedHistory = app.library.visibleHistory(adultIds, adultUnlocked = false, adultFolderSourceKeys = adultSourceKeys)
        val lockedContinue = app.library.visibleContinueWatching(adultIds, adultUnlocked = false, adultFolderSourceKeys = adultSourceKeys)
        listOf(validTd, validLegacyHuangguo).forEach { row ->
            val normalizedSid = LibraryStore.normalizePortableSid(row.seriesId)
            assertNull(lockedHistory.firstOrNull { it.seriesId == normalizedSid })
            assertNull(lockedContinue.firstOrNull { it.seriesId == normalizedSid })
            assertNotNull("strictly mapped row remains stored: $normalizedSid", app.library.history.firstOrNull { it.seriesId == normalizedSid })
        }
        val storedBeforeUnlock = listOf(validTd, validLegacyHuangguo).associate { row ->
            val sid = LibraryStore.normalizePortableSid(row.seriesId)
            sid to app.library.history.first { it.seriesId == sid }
        }
        listOf(malformedTd, malformedLegacyHuangguo, malformedCanonicalHuangguo).forEach { row ->
            val normalizedSid = LibraryStore.normalizePortableSid(row.seriesId)
            assertNotNull("malformed/unknown row remains visible: $normalizedSid", lockedHistory.firstOrNull { it.seriesId == normalizedSid })
            assertNotNull("malformed/unknown row remains in continue watching: $normalizedSid", lockedContinue.firstOrNull { it.seriesId == normalizedSid })
        }
        val normalizedPluginSid = LibraryStore.normalizePortableSid(sameNamePluginSid)
        assertEquals("plugin:huangguo", confirmedHomeSourceKeyForHistorySid(normalizedPluginSid))
        assertNotNull("same-name plugin remains distinct from the built-in Huangguo folder", lockedHistory.firstOrNull { it.seriesId == normalizedPluginSid })
        assertNotNull(lockedContinue.firstOrNull { it.seriesId == normalizedPluginSid })
        assertNotNull(app.library.history.firstOrNull { it.seriesId == normalizedPluginSid })

        val unlockedHistory = app.library.visibleHistory(adultIds, adultUnlocked = true, adultFolderSourceKeys = adultSourceKeys)
        val unlockedContinue = app.library.visibleContinueWatching(adultIds, adultUnlocked = true, adultFolderSourceKeys = adultSourceKeys)
        listOf(validTd, validLegacyHuangguo).forEach { row ->
            val sid = LibraryStore.normalizePortableSid(row.seriesId)
            assertNotNull("unlock restores mapped history: $sid", unlockedHistory.firstOrNull { it.seriesId == sid })
            assertNotNull("unlock restores mapped continue watching: $sid", unlockedContinue.firstOrNull { it.seriesId == sid })
            assertEquals("unlock must not rewrite the stored row", storedBeforeUnlock[sid], app.library.history.first { it.seriesId == sid })
        }
    }

    @Test
    fun newlyCreatedBuiltinHuangguoFolderRoundTripsWithoutNormalizingSameNamePluginKey() {
        val app = RuntimeEnvironment.getApplication() as IdjApp
        val builtinFolder = app.settings.createFolder(
            name = "内建黄瓜 key 往返",
            sourceKeys = listOf("huangguo"),
            adult = true,
            confirmedSourceKeys = listOf("huangguo"),
        )
        val sameNamePluginFolder = app.settings.createFolder(
            name = "同名插件 key 往返",
            sourceKeys = listOf("plugin:huangguo"),
            adult = true,
            confirmedSourceKeys = listOf("plugin:huangguo"),
        )

        assertEquals(listOf("huangguo"), builtinFolder.sourceKeys)
        assertEquals(listOf("plugin:huangguo"), sameNamePluginFolder.sourceKeys)
        val restored = SettingsStore.parseHomeFolders(
            SettingsStore.homeFoldersToJson(listOf(builtinFolder, sameNamePluginFolder)),
        )

        assertEquals(builtinFolder, restored.first { it.id == builtinFolder.id })
        assertEquals(sameNamePluginFolder, restored.first { it.id == sameNamePluginFolder.id })
    }

    @Test
    fun ambiguousLegacyPluginPrefixedHuangguoFolderKeyIsPreservedWithoutHidingBuiltinHistory() {
        val app = RuntimeEnvironment.getApplication() as IdjApp
        val suffix = System.nanoTime().toString()
        val folder = app.settings.createFolder(
            name = "旧 Huangguo key 不自动猜归属",
            sourceKeys = listOf("plugin:huangguo"),
            adult = true,
        )
        assertEquals(listOf("plugin:huangguo"), folder.sourceKeys)
        assertTrue(folder.confirmedSourceKeys.isEmpty())

        val legacyBuiltin = progress("hg:video:ambiguous-old-key-$suffix", "", updatedAt = 850L)
            .copy(homeGroupAdult = false)
        val sameNamePluginSid = PluginVideo.sid("huangguo", "same-name-plugin-$suffix")
        val sameNamePlugin = progress(sameNamePluginSid, "", updatedAt = 840L).copy(homeGroupAdult = false)
        app.library.record(legacyBuiltin)
        app.library.record(sameNamePlugin)
        val normalizedSid = LibraryStore.normalizePortableSid(legacyBuiltin.seriesId)
        val adultIds = setOf(folder.id)
        val adultSourceKeys = adultHomeFolderSourceKeys(listOf(folder))
        val lockedHistory = app.library.visibleHistory(adultIds, adultUnlocked = false, adultFolderSourceKeys = adultSourceKeys)
        val lockedContinue = app.library.visibleContinueWatching(adultIds, adultUnlocked = false, adultFolderSourceKeys = adultSourceKeys)

        assertEquals("huangguo", confirmedHomeSourceKeyForHistorySid(normalizedSid))
        assertNotNull("ambiguous old key must not be auto-migrated to the built-in source", lockedHistory.firstOrNull { it.seriesId == normalizedSid })
        assertNotNull(lockedContinue.firstOrNull { it.seriesId == normalizedSid })
        assertNotNull(app.library.history.firstOrNull { it.seriesId == normalizedSid })
        val normalizedPluginSid = LibraryStore.normalizePortableSid(sameNamePluginSid)
        assertEquals("plugin:huangguo", confirmedHomeSourceKeyForHistorySid(normalizedPluginSid))
        assertNotNull("unconfirmed same-name plugin history remains visible", lockedHistory.firstOrNull { it.seriesId == normalizedPluginSid })
        assertNotNull("unconfirmed same-name plugin continue watching remains visible", lockedContinue.firstOrNull { it.seriesId == normalizedPluginSid })
        assertNotNull(app.library.history.firstOrNull { it.seriesId == normalizedPluginSid })
    }

    @Test
    fun removingAdultSourceThenAssigningItToOrdinaryFolderDoesNotReuseStaleMarker() {
        val app = RuntimeEnvironment.getApplication() as IdjApp
        val suffix = System.nanoTime().toString()
        val siteKey = "stale-marker-$suffix"
        val sourceKey = "cms:$siteKey"
        val keepKey = "plugin:keep-stale-marker-$suffix"
        val adultFolder = app.settings.createFolder(
            name = "移出成人来源 $suffix",
            sourceKeys = listOf(sourceKey, keepKey),
            adult = true,
            confirmedSourceKeys = listOf(sourceKey, keepKey),
        )

        app.settings.removeSourceFromFolder(sourceKey)
        val afterRemoval = app.settings.homeFolders.single { it.id == adultFolder.id }
        assertEquals(listOf(keepKey), afterRemoval.sourceKeys)
        assertFalse(sourceKey in afterRemoval.confirmedSourceKeys)
        val reloadedAfterRemoval = SettingsStore(app).homeFolders.single { it.id == adultFolder.id }
        assertEquals("stale confirmed key removal must persist through SharedPreferences reload", afterRemoval, reloadedAfterRemoval)
        assertFalse(sourceKey in reloadedAfterRemoval.confirmedSourceKeys)

        val ordinaryFolder = app.settings.createFolder(
            name = "普通来源新归属 $suffix",
            sourceKeys = listOf(sourceKey),
            confirmedSourceKeys = listOf(sourceKey),
        )
        val legacyRow = progress(MacCMS.sid(siteKey, "legacy-row"), "", updatedAt = 870L).copy(homeGroupAdult = false)
        app.library.record(legacyRow)
        val adultSourceKeys = adultHomeFolderSourceKeys(app.settings.homeFolders)
        val lockedHistory = app.library.visibleHistory(setOf(adultFolder.id), adultUnlocked = false, adultFolderSourceKeys = adultSourceKeys)
        val lockedContinue = app.library.visibleContinueWatching(setOf(adultFolder.id), adultUnlocked = false, adultFolderSourceKeys = adultSourceKeys)

        assertEquals(listOf(sourceKey), ordinaryFolder.sourceKeys)
        assertFalse(sourceKey in adultSourceKeys)
        assertNotNull("stale adult marker must not hide a source now owned by an ordinary folder", lockedHistory.firstOrNull { it.seriesId == legacyRow.seriesId })
        assertNotNull(lockedContinue.firstOrNull { it.seriesId == legacyRow.seriesId })
        assertEquals(legacyRow, app.library.history.first { it.seriesId == legacyRow.seriesId })
    }

    @Test
    fun staleMoveOwnerSnapshotIsRejectedAndMustBeReconfirmedAgainstCurrentOwners() {
        val app = RuntimeEnvironment.getApplication() as IdjApp
        val suffix = System.nanoTime().toString()
        val movingKey = "plugin:stale-owner-$suffix"
        val originalOwner = app.settings.createFolder(
            name = "原始 owner $suffix",
            sourceKeys = listOf(movingKey, "plugin:original-keep-$suffix"),
            confirmedSourceKeys = listOf(movingKey),
        )
        val target = app.settings.createFolder(
            name = "移动目标 $suffix",
            sourceKeys = listOf("plugin:target-stale-$suffix"),
            confirmedSourceKeys = listOf("plugin:target-stale-$suffix"),
        )
        val selectedDraft = target.copy(
            sourceKeys = target.sourceKeys + movingKey,
            confirmedSourceKeys = target.confirmedSourceKeys + movingKey,
        )
        val oldPlan = homeFolderSourceMovePlan(app.settings.homeFolders, target.id, listOf(movingKey))
        assertEquals(setOf(originalOwner.id), oldPlan.getValue(movingKey))
        val pending = pendingHomeFolderMove(selectedDraft, oldPlan)

        // Simulate a concurrent sync write that adds a second owner after the confirmation panel opened.
        val concurrentOwner = HomeFolder(
            id = "sync-owner-$suffix",
            name = "同步新增 owner $suffix",
            sourceKeys = listOf(movingKey),
            lastActiveKey = movingKey,
            confirmedSourceKeys = listOf(movingKey),
        )
        app.settings.replaceFoldersFromSync(app.settings.homeFolders + concurrentOwner)
        val beforeStaleConfirmation = app.settings.homeFolders.toList()
        val idjPrefs = app.getSharedPreferences("idj", Context.MODE_PRIVATE)
        val folderPrefsBefore = idjPrefs.getString(SettingsStore.KEY_HOME_FOLDERS, null)
        val orderPrefsBefore = idjPrefs.getString("stv.home.sourceOrder", null)
        val hiddenPrefsBefore = idjPrefs.getString("stv.home.hiddenSources", null)

        val directStaleFailure = runCatching {
            app.settings.createFolder(
                name = "直接创建过期计划 $suffix",
                sourceKeys = listOf(movingKey),
                movePlan = oldPlan,
            )
        }.exceptionOrNull()
        assertTrue("direct create must reject a stale owner snapshot", directStaleFailure is IllegalStateException)
        assertEquals(beforeStaleConfirmation, app.settings.homeFolders)
        assertEquals(folderPrefsBefore, idjPrefs.getString(SettingsStore.KEY_HOME_FOLDERS, null))
        assertEquals(orderPrefsBefore, idjPrefs.getString("stv.home.sourceOrder", null))
        assertEquals(hiddenPrefsBefore, idjPrefs.getString("stv.home.hiddenSources", null))

        val directEmptyPlanFailure = runCatching {
            app.settings.createFolder(name = "直接创建空计划 $suffix", sourceKeys = listOf(movingKey))
        }.exceptionOrNull()
        assertTrue("direct create must reject an empty plan when another folder owns the key", directEmptyPlanFailure is IllegalStateException)
        assertEquals(beforeStaleConfirmation, app.settings.homeFolders)
        assertEquals(folderPrefsBefore, idjPrefs.getString(SettingsStore.KEY_HOME_FOLDERS, null))
        assertEquals(orderPrefsBefore, idjPrefs.getString("stv.home.sourceOrder", null))
        assertEquals(hiddenPrefsBefore, idjPrefs.getString("stv.home.hiddenSources", null))

        assertNull(
            "a create-folder confirmation must reject an owner snapshot that is now stale",
            app.settings.tryCreateFolderWithMovePlan(
                name = "过期新建 $suffix",
                sourceKeys = listOf(movingKey),
                confirmedSourceKeys = listOf(movingKey),
                movePlan = oldPlan,
            ),
        )
        val staleConfirmation = requireNotNull(resolvePendingHomeFolderMove(selectedDraft, pending, confirm = true))
        assertFalse("an edit-folder confirmation must reject a changed owner set", app.settings.updateFolder(staleConfirmation.first, staleConfirmation.second))
        assertEquals("rejecting stale confirmation must be zero-write", beforeStaleConfirmation, app.settings.homeFolders)
        assertFalse(movingKey in app.settings.homeFolders.single { it.id == target.id }.sourceKeys)

        val refreshedPlan = homeFolderSourceMovePlan(app.settings.homeFolders, target.id, listOf(movingKey))
        assertEquals(setOf(originalOwner.id, concurrentOwner.id), refreshedPlan.getValue(movingKey))
        val refreshedPending = pendingHomeFolderMove(selectedDraft, refreshedPlan)
        val refreshedConfirmation = requireNotNull(resolvePendingHomeFolderMove(selectedDraft, refreshedPending, confirm = true))
        assertTrue(app.settings.updateFolder(refreshedConfirmation.first, refreshedConfirmation.second))
        val after = app.settings.homeFolders
        assertTrue(movingKey in after.single { it.id == target.id }.sourceKeys)
        assertFalse(movingKey in after.single { it.id == originalOwner.id }.sourceKeys)
        assertFalse(after.any { it.id == concurrentOwner.id && movingKey in it.sourceKeys })
        assertEquals(1, after.count { movingKey in it.sourceKeys })
    }

    @Test
    fun ambiguousAdultFolderSourceKeyRemainsVisibleThroughLibraryHistoryAndContinueWatching() {
        val app = RuntimeEnvironment.getApplication() as IdjApp
        val suffix = System.nanoTime().toString()
        val siteKey = "ambiguous-library-$suffix"
        val sourceKey = "cms:$siteKey"
        val first = app.settings.createFolder(
            name = "歧义成人来源 A $suffix",
            sourceKeys = listOf(sourceKey),
            adult = true,
            confirmedSourceKeys = listOf(sourceKey),
        )
        val second = HomeFolder(
            id = "ambiguous-$suffix",
            name = "歧义成人来源 B $suffix",
            sourceKeys = listOf(sourceKey),
            lastActiveKey = sourceKey,
            adult = true,
            confirmedSourceKeys = listOf(sourceKey),
        )
        app.settings.replaceFoldersFromSync(app.settings.homeFolders + second)
        val legacyRow = progress(MacCMS.sid(siteKey, "ambiguous-legacy"), "", updatedAt = 885L).copy(homeGroupAdult = false)
        app.library.record(legacyRow)

        val folders = app.settings.homeFolders
        val adultIds = adultHomeFolderIds(folders)
        val adultSourceKeys = adultHomeFolderSourceKeys(folders)
        assertTrue(first.id in adultIds && second.id in adultIds)
        assertFalse("a source key owned by multiple folders is ambiguous", sourceKey in adultSourceKeys)
        val visibleHistory = app.library.visibleHistory(adultIds, adultUnlocked = false, adultFolderSourceKeys = adultSourceKeys)
        val visibleContinueWatching = app.library.visibleContinueWatching(adultIds, adultUnlocked = false, adultFolderSourceKeys = adultSourceKeys)
        assertNotNull("ambiguous source attribution must stay visible in history", visibleHistory.firstOrNull { it.seriesId == legacyRow.seriesId })
        assertNotNull("ambiguous source attribution must stay visible in continue watching", visibleContinueWatching.firstOrNull { it.seriesId == legacyRow.seriesId })
        assertEquals(legacyRow, app.library.history.first { it.seriesId == legacyRow.seriesId })
    }

    @Test
    fun checkingMoveConflictsIsReadOnlyAndConfirmedMoveChangesOnlyNamedOwners() {
        val app = RuntimeEnvironment.getApplication() as IdjApp
        val suffix = System.nanoTime().toString()
        val movingKey = "plugin:move-$suffix"
        val source = app.settings.createFolder(
            name = "移动来源 $suffix",
            sourceKeys = listOf(movingKey, "plugin:keep-$suffix"),
            confirmedSourceKeys = listOf(movingKey, "plugin:keep-$suffix"),
        )
        val target = app.settings.createFolder(
            name = "移动目标 $suffix",
            sourceKeys = listOf("plugin:target-$suffix"),
            confirmedSourceKeys = listOf("plugin:target-$suffix"),
        )
        val lateKey = "plugin:added-after-confirmation-$suffix"
        val unrelated = app.settings.createFolder(
            name = "无关来源 $suffix",
            sourceKeys = listOf("plugin:unrelated-$suffix", lateKey),
        )

        val beforeCancel = app.settings.homeFolders.toList()
        val conflicts = homeFolderSourceMoveConflicts(app.settings.homeFolders, target.id, listOf(movingKey))
        assertEquals(listOf(source.id), conflicts.getValue(movingKey).map { it.id })
        assertEquals(beforeCancel, app.settings.homeFolders)

        val selectedDraft = target.copy(
            sourceKeys = target.sourceKeys + movingKey,
            confirmedSourceKeys = target.confirmedSourceKeys + movingKey,
        )
        val pending = pendingHomeFolderMove(selectedDraft, mapOf(movingKey to setOf(source.id)))
        val changedAfterPrompt = selectedDraft.copy(
            sourceKeys = selectedDraft.sourceKeys + lateKey,
            confirmedSourceKeys = selectedDraft.confirmedSourceKeys + lateKey,
        )
        var saveCallbacks = 0
        resolvePendingHomeFolderMove(changedAfterPrompt, pending, confirm = false)?.let { (folder, movePlan) ->
            saveCallbacks++
            app.settings.updateFolder(folder, movePlan)
        }
        assertEquals("cancel must not invoke save", 0, saveCallbacks)
        assertEquals("cancel must not write folders", beforeCancel, app.settings.homeFolders)

        val confirmedMove = requireNotNull(resolvePendingHomeFolderMove(changedAfterPrompt, pending, confirm = true))
        assertTrue(app.settings.updateFolder(confirmedMove.first, confirmedMove.second))
        val after = app.settings.homeFolders
        assertEquals(listOf("plugin:keep-$suffix"), after.single { it.id == source.id }.sourceKeys)
        assertEquals(listOf("plugin:keep-$suffix"), after.single { it.id == source.id }.confirmedSourceKeys)
        assertTrue(movingKey in after.single { it.id == target.id }.sourceKeys)
        assertFalse("a key added after the prompt must not be moved", lateKey in after.single { it.id == target.id }.sourceKeys)
        assertTrue(lateKey in after.single { it.id == unrelated.id }.sourceKeys)
        assertEquals(unrelated, after.single { it.id == unrelated.id })
    }

    @Test
    fun lockedAdultGateHidesPreMarkedHistoryByExactFolderIdWithoutDeletingOrGuessing() {
        val app = RuntimeEnvironment.getApplication() as IdjApp
        val folder = app.settings.createFolder(
            name = "历史门禁回归",
            sourceKeys = listOf("plugin:adult-history-gate-regression"),
            adult = true,
        )
        val preMarked = progress("pre-marked-${folder.id}", folder.id, updatedAt = 300L).copy(homeGroupAdult = false)
        val unrelated = progress("unrelated-${folder.id}", "ordinary-${folder.id}", updatedAt = 200L).copy(homeGroupAdult = false)
        val unknownSource = progress("unknown-${folder.id}", "", updatedAt = 100L)
        listOf(preMarked, unrelated, unknownSource).forEach(app.library::record)
        val adultIds = setOf(folder.id)

        val lockedList = app.library.visibleHistory(adultIds, adultUnlocked = false)
        assertTrue(lockedList.none { it.seriesId == preMarked.seriesId })
        assertNotNull(lockedList.firstOrNull { it.seriesId == unrelated.seriesId })
        assertNotNull(lockedList.firstOrNull { it.seriesId == unknownSource.seriesId })
        val lockedContinueWatching = app.library.visibleContinueWatching(adultIds, adultUnlocked = false)
        assertTrue(lockedContinueWatching.none { it.seriesId == preMarked.seriesId })
        assertNotNull(lockedContinueWatching.firstOrNull { it.seriesId == unrelated.seriesId })
        assertNotNull(lockedContinueWatching.firstOrNull { it.seriesId == unknownSource.seriesId })
        assertTrue(app.library.visibleContinueWatching(adultIds, false, folder.id, folderAdult = true).isEmpty())
        val ordinaryContinueShelf = app.library.visibleContinueWatching(adultIds, false, "ordinary-shelf")
        assertTrue(ordinaryContinueShelf.none { it.seriesId == preMarked.seriesId })
        assertNotNull(ordinaryContinueShelf.firstOrNull { it.seriesId == unknownSource.seriesId })
        assertTrue(app.library.history.any { it.seriesId == preMarked.seriesId && !it.homeGroupAdult })

        assertNull(app.library.progressForFolder(preMarked.seriesId, null, adultUnlocked = false, adultFolderIds = adultIds))
        assertNull(app.library.progressForFolder(
            preMarked.seriesId,
            HomeFolderPlaybackOrigin("ordinary-shelf", adult = false),
            adultUnlocked = false,
            adultFolderIds = adultIds,
        ))
        assertTrue(app.library.historyForFolder(folder.id, folderAdult = true, adultUnlocked = false, adultFolderIds = adultIds).isEmpty())

        val ordinaryShelf = app.library.historyForFolder("ordinary-shelf", folderAdult = false, adultUnlocked = false, adultFolderIds = adultIds)
        assertTrue(ordinaryShelf.none { it.seriesId == preMarked.seriesId })
        assertNotNull(ordinaryShelf.firstOrNull { it.seriesId == unrelated.seriesId })
        assertNotNull(ordinaryShelf.firstOrNull { it.seriesId == unknownSource.seriesId })

        val unlockedFolder = app.library.historyForFolder(folder.id, folderAdult = true, adultUnlocked = true, adultFolderIds = adultIds)
        assertEquals(preMarked.seriesId, unlockedFolder.firstOrNull { it.seriesId == preMarked.seriesId }?.seriesId)
        assertFalse(unlockedFolder.first { it.seriesId == preMarked.seriesId }.homeGroupAdult)
        assertNotNull(app.library.visibleContinueWatching(adultIds, adultUnlocked = true).firstOrNull { it.seriesId == preMarked.seriesId })
        assertEquals(
            listOf(preMarked.seriesId, unrelated.seriesId, unknownSource.seriesId),
            app.library.visibleContinueWatching(adultIds, true, folder.id, folderAdult = true).map { it.seriesId },
        )
        assertEquals(preMarked.seriesId, app.library.progressForFolder(
            preMarked.seriesId,
            HomeFolderPlaybackOrigin(folder.id, adult = true),
            adultUnlocked = true,
            adultFolderIds = adultIds,
        )?.seriesId)
    }

    @Test
    fun clearingVisibleHistoryWhileLockedPreservesHiddenRowsAcrossReloadAndMerge() {
        val app = RuntimeEnvironment.getApplication() as IdjApp
        val folder = app.settings.createFolder(
            name = "锁定清理保留回归",
            sourceKeys = listOf("plugin:locked-clear-preserve-regression"),
            adult = true,
        )
        val hidden = progress("hidden-clear-${folder.id}", folder.id, updatedAt = 300L).copy(homeGroupAdult = false)
        val visible = progress("visible-clear-${folder.id}", "ordinary-${folder.id}", updatedAt = 200L).copy(homeGroupAdult = false)
        val adultIds = setOf(folder.id)
        app.library.record(hidden)
        app.library.record(visible)

        app.library.clearVisibleHomeHistory(adultUnlocked = false, adultFolderIds = adultIds)
        assertEquals(listOf(hidden.seriesId), app.library.history.map { it.seriesId })
        assertNull(app.library.watchHistoryMeta().deleted[hidden.seriesId])
        assertNotNull(app.library.watchHistoryMeta().deleted[visible.seriesId])

        app.library.flush()
        app.library.reloadFromPrefs()
        assertEquals(listOf(hidden.seriesId), app.library.history.map { it.seriesId })
        app.library.mergePortable(
            incomingProgress = listOf(hidden, visible),
            incomingFavorites = emptyList(),
            incomingSearch = emptyList(),
        )
        assertEquals(listOf(hidden.seriesId), app.library.history.map { it.seriesId })
        assertTrue(app.library.visibleHistory(adultIds, adultUnlocked = false).none { it.seriesId == hidden.seriesId })
    }

    @Test
    fun newestSameFolderSeriesWinsAcrossAdultMergeHistoryListAndBackup() = runBlocking {
        val app = RuntimeEnvironment.getApplication() as IdjApp
        val folder = app.settings.createFolder(
            name = "重复历史最新值回归",
            sourceKeys = listOf("plugin:adult-history-latest-regression"),
            adult = true,
        )
        val seriesId = "same-series-${folder.id}"
        val oldOrdinary = progress(seriesId, folder.id, updatedAt = 200L)
            .copy(homeGroupAdult = false, seconds = 12.0)
        val priorAdult = progress(seriesId, folder.id, updatedAt = 300L)
            .copy(homeGroupAdult = true, seconds = 25.0)
        val latestAdult = priorAdult.copy(updatedAt = 900L, seconds = 54.0)
        app.library.record(oldOrdinary)
        app.library.record(priorAdult)

        app.library.mergePortable(
            incomingProgress = listOf(oldOrdinary.copy(updatedAt = 350L), latestAdult),
            incomingFavorites = emptyList(),
            incomingSearch = emptyList(),
        )

        val visibleMatches = app.library.visibleHistory(setOf(folder.id), adultUnlocked = true).filter { it.seriesId == seriesId }
        assertEquals(1, visibleMatches.size)
        assertTrue(visibleMatches.single().homeGroupAdult)
        assertEquals(54.0, visibleMatches.single().seconds, 0.001)
        assertNull(app.library.visibleProgress(setOf(folder.id), false, seriesId))
        assertEquals(54.0, app.library.visibleProgress(setOf(folder.id), true, seriesId)?.seconds ?: -1.0, 0.001)
        val exportedMatches = app.library.exportHistoryWithAdults().filter { it.homeGroupId == folder.id && it.seriesId == seriesId }
        assertEquals(1, exportedMatches.size)
        assertEquals(54.0, exportedMatches.single().seconds, 0.001)

        val archive = AppBackup.createBackupData(app)
        val archivedRows = AppBackup.parseArchive(archive).getJSONObject("portable").getJSONArray("progress")
        val archivedMatches = (0 until archivedRows.length()).map(archivedRows::getJSONObject)
            .filter { it.optString("homeGroupId") == folder.id && it.optString("sid") == seriesId }
        assertEquals(1, archivedMatches.size)
        assertTrue(archivedMatches.single().optBoolean("homeGroupAdult"))
        assertEquals(54.0, archivedMatches.single().optDouble("sec"), 0.001)
    }

    @Test
    fun legacyNativeOnlyBackupRestoresFoldersThroughSettingsStoreBoundary() = runBlocking {
        val app = RuntimeEnvironment.getApplication() as IdjApp
        val context: Context = app
        val suffix = System.nanoTime().toString()
        val archivedKey = "plugin:legacy-native-$suffix"
        val archivedFolder = HomeFolder(
            id = "legacy-native-folder-$suffix",
            name = "旧 native",
            sourceKeys = listOf(archivedKey),
            lastActiveKey = archivedKey,
            confirmedSourceKeys = listOf(archivedKey),
        )
        val localFolder = app.settings.createFolder(
            name = "本机待替换文件夹 $suffix",
            sourceKeys = listOf("plugin:local-before-restore-$suffix"),
        )

        val archiveRoot = AppBackup.parseArchive(AppBackup.createBackupData(context))
        val nativePrefs = JSONObject(String(AppBackup.unb64(archiveRoot.getString("androidPrefsBase64")), Charsets.UTF_8))
        val idjPrefs = nativePrefs.optJSONObject("idj") ?: JSONObject().also { nativePrefs.put("idj", it) }
        idjPrefs.put(
            SettingsStore.KEY_HOME_FOLDERS,
            JSONObject().put("t", "s").put("v", SettingsStore.homeFoldersToJson(listOf(archivedFolder)).toString()),
        )
        archiveRoot.put("androidPrefsBase64", AppBackup.b64(nativePrefs.toString().toByteArray(Charsets.UTF_8)))
        archiveRoot.getJSONObject("portable").getJSONObject("homePrefs").remove("homeFolders")
        val legacyNativeOnlyArchive = AppBackup.encodeArchive(archiveRoot.toString().toByteArray(Charsets.UTF_8))

        app.settings.replaceFoldersFromSync(listOf(localFolder))
        AppBackup.restore(context, legacyNativeOnlyArchive)

        assertEquals(listOf(archivedFolder), app.settings.homeFolders)
        assertEquals(
            SettingsStore.homeFoldersToJson(listOf(archivedFolder)).toString(),
            context.getSharedPreferences("idj", Context.MODE_PRIVATE).getString(SettingsStore.KEY_HOME_FOLDERS, null),
        )
        assertEquals(listOf(archivedFolder), SettingsStore(context).homeFolders)
    }

    @Test
    fun backupRestoreOwnerSnapshotPrecedesMoveConfirmationAndLeavesNoStaleOwnershipMarker() = runBlocking {
        val app = RuntimeEnvironment.getApplication() as IdjApp
        val context: Context = app
        val suffix = System.nanoTime().toString()
        val movingKey = "plugin:restore-move-$suffix"
        val owner = app.settings.createFolder(
            name = "本机 owner $suffix",
            sourceKeys = listOf(movingKey, "plugin:restore-keep-$suffix"),
            confirmedSourceKeys = listOf(movingKey),
        )
        val target = app.settings.createFolder(
            name = "本机目标 $suffix",
            sourceKeys = listOf("plugin:restore-target-$suffix"),
        )
        val initialFolders = app.settings.homeFolders.toList()
        val stalePlan = homeFolderSourceMovePlan(initialFolders, target.id, listOf(movingKey))
        assertEquals(setOf(owner.id), stalePlan.getValue(movingKey))
        val targetDraft = target.copy(
            sourceKeys = target.sourceKeys + movingKey,
            confirmedSourceKeys = target.confirmedSourceKeys + movingKey,
        )
        val restoredOwner = HomeFolder(
            id = "restored-owner-$suffix",
            name = "恢复 owner",
            sourceKeys = listOf(movingKey),
            lastActiveKey = movingKey,
            confirmedSourceKeys = listOf(movingKey),
        )

        app.settings.replaceFoldersFromSync(initialFolders + restoredOwner)
        val archive = AppBackup.createBackupData(context)
        app.settings.replaceFoldersFromSync(initialFolders)
        assertEquals(initialFolders, app.settings.homeFolders)
        AppBackup.restore(context, archive)

        val restoredFolders = app.settings.homeFolders.toList()
        assertEquals(initialFolders + restoredOwner, restoredFolders)
        assertEquals(2, restoredFolders.count { movingKey in it.sourceKeys })
        val prefs = context.getSharedPreferences("idj", Context.MODE_PRIVATE)
        val persistedAfterRestore = prefs.getString(SettingsStore.KEY_HOME_FOLDERS, null)
        assertNull(app.settings.tryCreateFolderWithMovePlan(
            name = "restore 后过期新建 $suffix",
            sourceKeys = listOf(movingKey),
            movePlan = stalePlan,
        ))
        assertFalse(app.settings.updateFolder(targetDraft, stalePlan))

        val staleDirectFailure = runCatching {
            app.settings.createFolder(name = "restore 后过期 direct $suffix", sourceKeys = listOf(movingKey), movePlan = stalePlan)
        }.exceptionOrNull()
        assertTrue(staleDirectFailure is IllegalStateException)
        val emptyDirectFailure = runCatching {
            app.settings.createFolder(name = "restore 后空计划 direct $suffix", sourceKeys = listOf(movingKey))
        }.exceptionOrNull()
        assertTrue(emptyDirectFailure is IllegalStateException)
        assertEquals(restoredFolders, app.settings.homeFolders)
        assertEquals(persistedAfterRestore, prefs.getString(SettingsStore.KEY_HOME_FOLDERS, null))

        val confirmedPlan = homeFolderSourceMovePlan(app.settings.homeFolders, target.id, listOf(movingKey))
        assertEquals(setOf(owner.id, restoredOwner.id), confirmedPlan.getValue(movingKey))
        assertTrue(app.settings.updateFolder(targetDraft, confirmedPlan))
        val afterMove = app.settings.homeFolders
        assertEquals(1, afterMove.count { movingKey in it.sourceKeys })
        assertTrue(movingKey in afterMove.single { it.id == target.id }.confirmedSourceKeys)
        assertFalse(movingKey in afterMove.single { it.id == owner.id }.confirmedSourceKeys)
        assertFalse(afterMove.any { it.id == restoredOwner.id })
        assertEquals(afterMove, SettingsStore(context).homeFolders)
    }

    @Test
    fun staleLastActiveCallbackCannotReassignAKeyRemovedFromItsFolder() {
        val app = RuntimeEnvironment.getApplication() as IdjApp
        val suffix = System.nanoTime().toString()
        val retainedKey = "plugin:last-active-retained-$suffix"
        val removedKey = "plugin:last-active-removed-$suffix"
        val folder = app.settings.createFolder(
            name = "lastActive 过期回调 $suffix",
            sourceKeys = listOf(retainedKey, removedKey),
        )
        app.settings.setFolderLastActive(folder.id, removedKey)
        assertEquals(removedKey, app.settings.homeFolders.single { it.id == folder.id }.lastActiveKey)
        assertTrue(app.settings.updateFolder(
            app.settings.homeFolders.single { it.id == folder.id }.copy(sourceKeys = listOf(retainedKey)),
        ))
        val current = app.settings.homeFolders.single { it.id == folder.id }
        assertEquals(retainedKey, current.lastActiveKey)
        val prefs = app.getSharedPreferences("idj", Context.MODE_PRIVATE)
        val persisted = prefs.getString(SettingsStore.KEY_HOME_FOLDERS, null)

        app.settings.setFolderLastActive(folder.id, removedKey)

        assertEquals(current, app.settings.homeFolders.single { it.id == folder.id })
        assertEquals(persisted, prefs.getString(SettingsStore.KEY_HOME_FOLDERS, null))
        assertEquals(current, SettingsStore(app).homeFolders.single { it.id == folder.id })
    }

    @Test
    fun noOriginPlaybackWriteResolvesOrdinaryFolderAndShowsOnOrdinaryShelf() {
        val app = RuntimeEnvironment.getApplication() as IdjApp
        val suffix = System.nanoTime().toString()
        val pluginId = "no-origin-ordinary-$suffix"
        val folder = app.settings.createFolder(
            name = "无来源普通组 $suffix",
            sourceKeys = listOf("plugin:$pluginId"),
            adult = false,
            confirmedSourceKeys = listOf("plugin:$pluginId"),
        )
        val sid = PluginVideo.sid(pluginId, "series-no-origin")
        val resolved = homeFolderOriginForSeriesId(app.settings.homeFolders, sid)
        assertEquals(HomeFolderPlaybackOrigin(folder.id, adult = false), resolved)

        val row = progress(sid, "", updatedAt = 9100L).copy(homeGroupAdult = false, seconds = 33.0)
        assertTrue(persistPlaybackProgress(app.library, row, resolved, adultUnlocked = false))

        val stored = app.library.history.first { it.seriesId == sid }
        assertEquals(folder.id, stored.homeGroupId)
        assertFalse(stored.homeGroupAdult)
        assertNotNull(
            app.library.visibleContinueWatching(emptySet(), adultUnlocked = false, folderId = folder.id, folderAdult = false)
                .firstOrNull { it.seriesId == sid },
        )
        assertNotNull(
            app.library.visibleContinueWatching(emptySet(), adultUnlocked = false)
                .firstOrNull { it.seriesId == sid },
        )
    }

    @Test
    fun resolvedAdultOriginDropsWhileLockedAndJoinsOrdinaryShelfOnlyWhenUnlocked() {
        val app = RuntimeEnvironment.getApplication() as IdjApp
        val suffix = System.nanoTime().toString()
        val pluginId = "no-origin-adult-$suffix"
        val folder = app.settings.createFolder(
            name = "无来源成人组 $suffix",
            sourceKeys = listOf("plugin:$pluginId"),
            adult = true,
            confirmedSourceKeys = listOf("plugin:$pluginId"),
        )
        val sid = PluginVideo.sid(pluginId, "series-no-origin-adult")
        val resolved = homeFolderOriginForSeriesId(app.settings.homeFolders, sid)
        assertEquals(HomeFolderPlaybackOrigin(folder.id, adult = true), resolved)

        val row = progress(sid, "", updatedAt = 9200L).copy(homeGroupAdult = false, seconds = 44.0)
        // Locked gate: hard drop, nothing stored anywhere.
        assertFalse(persistPlaybackProgress(app.library, row, resolved, adultUnlocked = false))
        assertTrue(app.library.history.none { it.seriesId == sid })
        assertTrue(app.library.exportHistoryWithAdults().none { it.seriesId == sid })

        // Explicitly unlocked: written to the adult partition.
        assertTrue(persistPlaybackProgress(app.library, row, resolved, adultUnlocked = true))
        val stored = app.library.exportHistoryWithAdults().first { it.seriesId == sid }
        assertEquals(folder.id, stored.homeGroupId)
        assertTrue(stored.homeGroupAdult)

        // Locked again: ordinary shelves and global continue-watching hide it.
        assertTrue(
            app.library.visibleContinueWatching(setOf(folder.id), adultUnlocked = false, folderId = "ordinary-shelf", folderAdult = false)
                .none { it.seriesId == sid },
        )
        assertTrue(
            app.library.visibleContinueWatching(setOf(folder.id), adultUnlocked = false)
                .none { it.seriesId == sid },
        )
        // Unlocked: ordinary shelf shows it exactly like global history; adult shelf too.
        assertNotNull(
            app.library.visibleContinueWatching(setOf(folder.id), adultUnlocked = true, folderId = "ordinary-shelf", folderAdult = false)
                .firstOrNull { it.seriesId == sid },
        )
        assertNotNull(
            app.library.visibleContinueWatching(setOf(folder.id), adultUnlocked = true, folderId = folder.id, folderAdult = true)
                .firstOrNull { it.seriesId == sid },
        )
    }

    @Test
    fun historyEntryRewatchKeepsFolderAttributionSoSecondHideFiltersAgain() {
        val app = RuntimeEnvironment.getApplication() as IdjApp
        val suffix = System.nanoTime().toString()
        val pluginId = "history-rewatch-$suffix"
        val folder = app.settings.createFolder(
            name = "历史重看保留归属 $suffix",
            sourceKeys = listOf("plugin:$pluginId"),
            adult = false,
            confirmedSourceKeys = emptyList(),
        )
        val sid = PluginVideo.sid(pluginId, "series-history-rewatch")
        // First watch from the plugin's own home page carries the folder origin.
        val firstRow = progress(sid, folder.id, updatedAt = 1000L).copy(homeGroupAdult = false, seconds = 10.0)
        assertTrue(
            persistPlaybackProgress(
                app.library, firstRow,
                HomeFolderPlaybackOrigin(folder.id, adult = false),
                adultUnlocked = false,
            ),
        )
        assertEquals(folder.id, app.library.history.first { it.seriesId == sid }.homeGroupId)
        // Source shown: the record is visible in Continue Watching.
        assertNotNull(
            app.library.visibleContinueWatching(emptySet(), adultUnlocked = false)
                .firstOrNull { it.seriesId == sid },
        )

        // Rewatch by tapping the history row: the detail/player route carries no
        // origin, and sid-based folder resolution cannot help here (the source key
        // is unconfirmed), so the player writes a blank-attribution row, origin null.
        assertNull(homeFolderOriginForSeriesId(app.settings.homeFolders, sid))
        val rewatchRow = progress(sid, "", updatedAt = 2000L).copy(homeGroupAdult = false, seconds = 25.0)
        assertTrue(persistPlaybackProgress(app.library, rewatchRow, null, adultUnlocked = false))

        // The origin-less rewrite must not erase the stored folder attribution.
        val stored = app.library.history.first { it.seriesId == sid }
        assertEquals(folder.id, stored.homeGroupId)
        assertFalse(stored.homeGroupAdult)
        assertEquals(25.0, stored.seconds, 0.001)
        // Source shown again: still visible.
        assertNotNull(
            app.library.visibleContinueWatching(emptySet(), adultUnlocked = false)
                .firstOrNull { it.seriesId == sid },
        )
        // Source hidden again: the exact folder ID filters the record out again.
        assertTrue(
            app.library.visibleContinueWatching(setOf(folder.id), adultUnlocked = false)
                .none { it.seriesId == sid },
        )
    }

    @Test
    fun historyEntryRewatchWhileUnlockedKeepsAdultAttributionAndStaysHiddenWhileLocked() {
        val app = RuntimeEnvironment.getApplication() as IdjApp
        val suffix = System.nanoTime().toString()
        val pluginId = "history-rewatch-adult-$suffix"
        val folder = app.settings.createFolder(
            name = "成人历史重看保留归属 $suffix",
            sourceKeys = listOf("plugin:$pluginId"),
            adult = true,
            confirmedSourceKeys = emptyList(),
        )
        val sid = PluginVideo.sid(pluginId, "series-history-rewatch-adult")
        assertNull(homeFolderOriginForSeriesId(app.settings.homeFolders, sid))

        // First watch from the adult folder's own page, gate unlocked.
        val firstRow = progress(sid, folder.id, updatedAt = 1000L).copy(homeGroupAdult = true, seconds = 10.0)
        assertTrue(
            persistPlaybackProgress(
                app.library, firstRow,
                HomeFolderPlaybackOrigin(folder.id, adult = true),
                adultUnlocked = true,
            ),
        )
        val firstStored = app.library.exportHistoryWithAdults().first { it.seriesId == sid }
        assertEquals(folder.id, firstStored.homeGroupId)
        assertTrue(firstStored.homeGroupAdult)
        // Locked: hidden everywhere.
        assertTrue(
            app.library.visibleContinueWatching(setOf(folder.id), adultUnlocked = false)
                .none { it.seriesId == sid },
        )

        // Rewatch from the history row while unlocked: no origin, blank row.
        val rewatchRow = progress(sid, "", updatedAt = 2000L).copy(homeGroupAdult = false, seconds = 30.0)
        assertTrue(persistPlaybackProgress(app.library, rewatchRow, null, adultUnlocked = true))

        // No unassigned ordinary duplicate; the adult partition row keeps its attribution.
        assertTrue(app.library.history.none { it.seriesId == sid })
        val stored = app.library.exportHistoryWithAdults().first { it.seriesId == sid }
        assertEquals(folder.id, stored.homeGroupId)
        assertTrue(stored.homeGroupAdult)
        assertEquals(30.0, stored.seconds, 0.001)

        // Locked again: hidden on global and ordinary shelves; unlocked: visible on the adult shelf.
        assertTrue(
            app.library.visibleContinueWatching(setOf(folder.id), adultUnlocked = false)
                .none { it.seriesId == sid },
        )
        assertTrue(
            app.library.visibleContinueWatching(
                setOf(folder.id), adultUnlocked = false,
                folderId = "ordinary-shelf", folderAdult = false,
            ).none { it.seriesId == sid },
        )
        assertNotNull(
            app.library.visibleContinueWatching(
                setOf(folder.id), adultUnlocked = true,
                folderId = folder.id, folderAdult = true,
            ).firstOrNull { it.seriesId == sid },
        )
    }

    @Test
    fun freshAdultRecordRewatchFromContinueCardKeepsAdultAttributionSoSecondLockHidesAgain() {
        val app = RuntimeEnvironment.getApplication() as IdjApp
        val suffix = System.nanoTime().toString()
        val pluginId = "continue-card-adult-$suffix"
        val adultFolder = app.settings.createFolder(
            name = "继续观看成人复验组 $suffix",
            sourceKeys = listOf("plugin:$pluginId"),
            adult = true,
            confirmedSourceKeys = listOf("plugin:$pluginId"),
        )
        // The folder of the primary home page the Continue Watching shelf sits on
        // (hongguo page): tapping a history card there opens detail with THIS
        // folder as the route origin, not the record's own folder.
        val pageFolder = app.settings.createFolder(
            name = "继续观看页组 $suffix",
            sourceKeys = listOf("hongguo"),
            adult = false,
            confirmedSourceKeys = listOf("hongguo"),
        )
        val sid = PluginVideo.sid(pluginId, "fresh-adult-series")

        // First watch of a brand-new series from its own (adult folder) page.
        val firstOrigin = playbackOriginForHistoryWrite(
            app.settings.homeFolders, sid, HomeFolderPlaybackOrigin(adultFolder.id, adult = true),
        )
        assertEquals(HomeFolderPlaybackOrigin(adultFolder.id, adult = true), firstOrigin)
        val firstRow = progress(sid, "", updatedAt = 1000L).copy(homeGroupAdult = false, seconds = 10.0)
        assertTrue(persistPlaybackProgress(app.library, firstRow, firstOrigin, adultUnlocked = true, folders = app.settings.homeFolders))
        assertTrue(app.library.history.none { it.seriesId == sid })
        assertEquals(
            adultFolder.id,
            app.library.exportHistoryWithAdults().first { it.seriesId == sid }.homeGroupId,
        )
        // First lock: hidden everywhere.
        assertTrue(
            app.library.visibleContinueWatching(setOf(adultFolder.id), adultUnlocked = false)
                .none { it.seriesId == sid },
        )

        // Rewatch by tapping the Continue Watching card on the hongguo page: the
        // detail/player route carries the PAGE folder origin. That origin must be
        // validated out (the page folder does not own this sid's source) and the
        // unique confirmed adult owner resolved instead.
        val rewatchOrigin = playbackOriginForHistoryWrite(
            app.settings.homeFolders, sid, HomeFolderPlaybackOrigin(pageFolder.id, adult = false),
        )
        assertEquals(HomeFolderPlaybackOrigin(adultFolder.id, adult = true), rewatchOrigin)
        val rewatchRow = progress(sid, "", updatedAt = 2000L).copy(homeGroupAdult = false, seconds = 25.0)
        assertTrue(persistPlaybackProgress(app.library, rewatchRow, rewatchOrigin, adultUnlocked = true, folders = app.settings.homeFolders))

        // No ordinary duplicate; the adult partition row keeps its attribution.
        assertTrue(app.library.history.none { it.seriesId == sid })
        val stored = app.library.exportHistoryWithAdults().first { it.seriesId == sid }
        assertEquals(adultFolder.id, stored.homeGroupId)
        assertTrue(stored.homeGroupAdult)
        assertEquals(25.0, stored.seconds, 0.001)
        // Second lock: hidden on global and ordinary shelves again.
        assertTrue(
            app.library.visibleContinueWatching(setOf(adultFolder.id), adultUnlocked = false)
                .none { it.seriesId == sid },
        )
        assertTrue(
            app.library.visibleContinueWatching(
                setOf(adultFolder.id), adultUnlocked = false,
                folderId = "ordinary-shelf", folderAdult = false,
            ).none { it.seriesId == sid },
        )
        // Unlocked adult shelf still shows it.
        assertNotNull(
            app.library.visibleContinueWatching(
                setOf(adultFolder.id), adultUnlocked = true,
                folderId = adultFolder.id, folderAdult = true,
            ).firstOrNull { it.seriesId == sid },
        )
    }

    @Test
    fun freshAdultRecordRewatchWithUnconfirmedOwnerInheritsAdultRowAndPurgesOrdinaryDuplicate() {
        val app = RuntimeEnvironment.getApplication() as IdjApp
        val suffix = System.nanoTime().toString()
        val pluginId = "continue-card-adult-unconfirmed-$suffix"
        val adultFolder = app.settings.createFolder(
            name = "未确认成人复验组 $suffix",
            sourceKeys = listOf("plugin:$pluginId"),
            adult = true,
            confirmedSourceKeys = emptyList(),
        )
        val pageFolder = app.settings.createFolder(
            name = "未确认页组 $suffix",
            sourceKeys = listOf("hongguo"),
            adult = false,
            confirmedSourceKeys = listOf("hongguo"),
        )
        val sid = PluginVideo.sid(pluginId, "fresh-adult-unconfirmed-series")

        // First watch from the adult folder's own page: sourceKeys membership alone
        // validates the route origin even without confirmation.
        val firstOrigin = playbackOriginForHistoryWrite(
            app.settings.homeFolders, sid, HomeFolderPlaybackOrigin(adultFolder.id, adult = true),
        )
        assertEquals(HomeFolderPlaybackOrigin(adultFolder.id, adult = true), firstOrigin)
        val firstRow = progress(sid, "", updatedAt = 1000L).copy(homeGroupAdult = false, seconds = 10.0)
        assertTrue(persistPlaybackProgress(app.library, firstRow, firstOrigin, adultUnlocked = true, folders = app.settings.homeFolders))
        assertTrue(app.library.history.none { it.seriesId == sid })

        // Simulate the misattributed ordinary duplicate an older build could write.
        app.library.record(
            progress(sid, pageFolder.id, updatedAt = 1500L).copy(homeGroupAdult = false, seconds = 15.0),
        )
        assertTrue(app.library.history.any { it.seriesId == sid })

        // Rewatch from the Continue Watching card (page-folder route origin):
        // validation drops it, unique-confirmed resolution finds nothing, and the
        // writer must inherit the ADULT row and purge the ordinary duplicate.
        val rewatchOrigin = playbackOriginForHistoryWrite(
            app.settings.homeFolders, sid, HomeFolderPlaybackOrigin(pageFolder.id, adult = false),
        )
        assertNull(rewatchOrigin)
        val rewatchRow = progress(sid, "", updatedAt = 2000L).copy(homeGroupAdult = false, seconds = 30.0)
        assertTrue(persistPlaybackProgress(app.library, rewatchRow, rewatchOrigin, adultUnlocked = true, folders = app.settings.homeFolders))

        assertTrue(app.library.history.none { it.seriesId == sid })
        val stored = app.library.exportHistoryWithAdults().first { it.seriesId == sid }
        assertEquals(adultFolder.id, stored.homeGroupId)
        assertTrue(stored.homeGroupAdult)
        assertEquals(30.0, stored.seconds, 0.001)
        // Locked again: hidden everywhere.
        assertTrue(
            app.library.visibleContinueWatching(setOf(adultFolder.id), adultUnlocked = false)
                .none { it.seriesId == sid },
        )
        assertTrue(
            app.library.visibleContinueWatching(
                setOf(adultFolder.id), adultUnlocked = false,
                folderId = "ordinary-shelf", folderAdult = false,
            ).none { it.seriesId == sid },
        )
    }

    @Test
    fun freshOrdinaryRecordRewatchFromOtherPageKeepsOwningFolderAttribution() {
        val app = RuntimeEnvironment.getApplication() as IdjApp
        val suffix = System.nanoTime().toString()
        val pluginId = "continue-card-ordinary-$suffix"
        val ownerFolder = app.settings.createFolder(
            name = "普通归属复验组 $suffix",
            sourceKeys = listOf("plugin:$pluginId"),
            adult = false,
            confirmedSourceKeys = listOf("plugin:$pluginId"),
        )
        val pageFolder = app.settings.createFolder(
            name = "普通页组 $suffix",
            sourceKeys = listOf("hongguo"),
            adult = false,
            confirmedSourceKeys = listOf("hongguo"),
        )
        val sid = PluginVideo.sid(pluginId, "fresh-ordinary-series")

        val firstOrigin = playbackOriginForHistoryWrite(
            app.settings.homeFolders, sid, HomeFolderPlaybackOrigin(ownerFolder.id, adult = false),
        )
        assertEquals(HomeFolderPlaybackOrigin(ownerFolder.id, adult = false), firstOrigin)
        val firstRow = progress(sid, "", updatedAt = 1000L).copy(homeGroupAdult = false, seconds = 10.0)
        assertTrue(persistPlaybackProgress(app.library, firstRow, firstOrigin, adultUnlocked = false, folders = app.settings.homeFolders))
        assertEquals(ownerFolder.id, app.library.history.first { it.seriesId == sid }.homeGroupId)

        // Rewatch via a Continue Watching card on another page: the page folder
        // origin is invalid for this sid, the owning folder must be resolved.
        val rewatchOrigin = playbackOriginForHistoryWrite(
            app.settings.homeFolders, sid, HomeFolderPlaybackOrigin(pageFolder.id, adult = false),
        )
        assertEquals(HomeFolderPlaybackOrigin(ownerFolder.id, adult = false), rewatchOrigin)
        val rewatchRow = progress(sid, "", updatedAt = 2000L).copy(homeGroupAdult = false, seconds = 25.0)
        assertTrue(persistPlaybackProgress(app.library, rewatchRow, rewatchOrigin, adultUnlocked = false, folders = app.settings.homeFolders))

        val stored = app.library.history.first { it.seriesId == sid }
        assertEquals(ownerFolder.id, stored.homeGroupId)
        assertFalse(stored.homeGroupAdult)
        assertNotNull(
            app.library.visibleContinueWatching(emptySet(), adultUnlocked = false)
                .firstOrNull { it.seriesId == sid },
        )
    }

    @Test
    fun stockMisattributedRowsRepairToConfirmedOwnersWithoutRewatch() {
        val app = RuntimeEnvironment.getApplication() as IdjApp
        val suffix = System.nanoTime().toString()
        val adultPluginId = "stock-repair-adult-$suffix"
        val adultFolder = app.settings.createFolder(
            name = "存量修复成人组 $suffix",
            sourceKeys = listOf("plugin:$adultPluginId"),
            adult = true,
            confirmedSourceKeys = listOf("plugin:$adultPluginId"),
        )
        val ordinaryPluginId = "stock-repair-ordinary-$suffix"
        val ordinaryFolder = app.settings.createFolder(
            name = "存量修复普通组 $suffix",
            sourceKeys = listOf("plugin:$ordinaryPluginId"),
            adult = false,
            confirmedSourceKeys = listOf("plugin:$ordinaryPluginId"),
        )
        val pageFolder = app.settings.createFolder(
            name = "存量修复页组 $suffix",
            sourceKeys = listOf("hongguo"),
            adult = false,
            confirmedSourceKeys = listOf("hongguo"),
        )
        val adultSid = PluginVideo.sid(adultPluginId, "stock-adult-series")
        val ordinarySid = PluginVideo.sid(ordinaryPluginId, "stock-ordinary-series")
        val blankSid = PluginVideo.sid(ordinaryPluginId, "stock-blank-series")

        // Stock rows as an older build could leave them: the adult-owned record
        // rewritten onto the page folder, an ordinary record on the wrong ordinary
        // folder, and an unattributed legacy row. No rewatch from here on.
        app.library.record(progress(adultSid, pageFolder.id, updatedAt = 1500L).copy(homeGroupAdult = false, seconds = 15.0))
        app.library.record(progress(ordinarySid, pageFolder.id, updatedAt = 1600L).copy(homeGroupAdult = false, seconds = 16.0))
        app.library.record(progress(blankSid, "", updatedAt = 1700L).copy(homeGroupAdult = false, seconds = 17.0))

        // Pre-repair leak: the adult-owned row survives the adult gate locking.
        assertNotNull(
            app.library.visibleContinueWatching(setOf(adultFolder.id), adultUnlocked = false)
                .firstOrNull { it.seriesId == adultSid },
        )

        assertEquals(3, app.library.repairMisattributedHistoryRows(app.settings.homeFolders, adultUnlocked = false))

        // Adult-owned stock row sealed into the adult partition, progress preserved.
        assertTrue(app.library.history.none { it.seriesId == adultSid })
        val adultStored = app.library.exportHistoryWithAdults().first { it.seriesId == adultSid }
        assertEquals(adultFolder.id, adultStored.homeGroupId)
        assertTrue(adultStored.homeGroupAdult)
        assertEquals(1500L, adultStored.updatedAt)
        assertEquals(15.0, adultStored.seconds, 0.001)
        assertTrue(
            app.library.visibleContinueWatching(setOf(adultFolder.id), adultUnlocked = false)
                .none { it.seriesId == adultSid },
        )
        assertTrue(
            app.library.visibleContinueWatching(
                setOf(adultFolder.id), adultUnlocked = false,
                folderId = "ordinary-shelf", folderAdult = false,
            ).none { it.seriesId == adultSid },
        )
        assertNotNull(
            app.library.visibleContinueWatching(
                setOf(adultFolder.id), adultUnlocked = true,
                folderId = adultFolder.id, folderAdult = true,
            ).firstOrNull { it.seriesId == adultSid },
        )

        // Ordinary stock rows re-attributed in place to the confirmed ordinary owner.
        for (sid in listOf(ordinarySid, blankSid)) {
            val stored = app.library.history.first { it.seriesId == sid }
            assertEquals(ordinaryFolder.id, stored.homeGroupId)
            assertFalse(stored.homeGroupAdult)
        }
        assertEquals(1600L, app.library.history.first { it.seriesId == ordinarySid }.updatedAt)
        assertNotNull(
            app.library.visibleContinueWatching(emptySet(), adultUnlocked = false)
                .firstOrNull { it.seriesId == ordinarySid },
        )
        assertNotNull(
            app.library.visibleContinueWatching(emptySet(), adultUnlocked = false)
                .firstOrNull { it.seriesId == blankSid },
        )
        assertTrue(
            app.library.visibleContinueWatching(setOf(ordinaryFolder.id), adultUnlocked = false)
                .none { it.seriesId == ordinarySid || it.seriesId == blankSid },
        )

        // Idempotent: a second pass repairs nothing.
        assertEquals(0, app.library.repairMisattributedHistoryRows(app.settings.homeFolders, adultUnlocked = false))
    }

    @Test
    fun stockRepairLeavesSharedUnconfirmedAndMissingSourceRowsUntouched() {
        val app = RuntimeEnvironment.getApplication() as IdjApp
        val suffix = System.nanoTime().toString()
        val sharedPluginId = "stock-repair-shared-$suffix"
        // createFolder now forbids one sourceKey in two folders, so build the
        // legacy shared-ownership shape directly; repair must leave it alone.
        val sharedA = HomeFolder(
            id = "f_stockshareda$suffix",
            name = "存量修复共享组A $suffix",
            sourceKeys = listOf("plugin:$sharedPluginId"),
            adult = false,
            confirmedSourceKeys = listOf("plugin:$sharedPluginId"),
        )
        val sharedB = HomeFolder(
            id = "f_stocksharedb$suffix",
            name = "存量修复共享组B $suffix",
            sourceKeys = listOf("plugin:$sharedPluginId"),
            adult = false,
            confirmedSourceKeys = listOf("plugin:$sharedPluginId"),
        )
        val unconfirmedPluginId = "stock-repair-unconfirmed-$suffix"
        app.settings.createFolder(
            name = "存量修复未确认组 $suffix",
            sourceKeys = listOf("plugin:$unconfirmedPluginId"),
            adult = false,
            confirmedSourceKeys = emptyList(),
        )
        val pageFolder = app.settings.createFolder(
            name = "存量修复未触页组 $suffix",
            sourceKeys = listOf("hongguo"),
            adult = false,
            confirmedSourceKeys = listOf("hongguo"),
        )
        val sharedSid = PluginVideo.sid(sharedPluginId, "stock-shared-series")
        val unconfirmedSid = PluginVideo.sid(unconfirmedPluginId, "stock-unconfirmed-series")
        val missingSid = PluginVideo.sid("stock-repair-missing-$suffix", "stock-missing-series")
        app.library.record(progress(sharedSid, pageFolder.id, updatedAt = 1500L).copy(homeGroupAdult = false))
        app.library.record(progress(unconfirmedSid, pageFolder.id, updatedAt = 1600L).copy(homeGroupAdult = false))
        app.library.record(progress(missingSid, pageFolder.id, updatedAt = 1700L).copy(homeGroupAdult = false))

        assertEquals(0, app.library.repairMisattributedHistoryRows(app.settings.homeFolders + listOf(sharedA, sharedB), adultUnlocked = false))

        // Untouched byte-for-byte in attribution and timestamp: no guessing.
        for ((sid, at) in listOf(sharedSid to 1500L, unconfirmedSid to 1600L, missingSid to 1700L)) {
            val stored = app.library.history.first { it.seriesId == sid }
            assertEquals(pageFolder.id, stored.homeGroupId)
            assertFalse(stored.homeGroupAdult)
            assertEquals(at, stored.updatedAt)
        }
    }

    @Test
    fun stockAdultPartitionRowRepairsOnlyWhenUnlocked() {
        val app = RuntimeEnvironment.getApplication() as IdjApp
        val suffix = System.nanoTime().toString()
        val ownerPluginId = "stock-repair-adult-owner-$suffix"
        val adultOwner = app.settings.createFolder(
            name = "存量修复成人归属组 $suffix",
            sourceKeys = listOf("plugin:$ownerPluginId"),
            adult = true,
            confirmedSourceKeys = listOf("plugin:$ownerPluginId"),
        )
        val wrongPluginId = "stock-repair-adult-wrong-$suffix"
        val adultWrong = app.settings.createFolder(
            name = "存量修复成人错组 $suffix",
            sourceKeys = listOf("plugin:$wrongPluginId"),
            adult = true,
            confirmedSourceKeys = listOf("plugin:$wrongPluginId"),
        )
        val sid = PluginVideo.sid(ownerPluginId, "stock-adult-partition-series")

        // Stock row stored in the wrong adult partition.
        app.library.record(progress(sid, adultWrong.id, updatedAt = 1500L).copy(homeGroupAdult = true, seconds = 15.0))
        assertEquals(adultWrong.id, app.library.exportHistoryWithAdults().first { it.seriesId == sid }.homeGroupId)

        // Locked repair must not load or move adult partitions.
        assertEquals(0, app.library.repairMisattributedHistoryRows(app.settings.homeFolders, adultUnlocked = false))
        assertEquals(adultWrong.id, app.library.exportHistoryWithAdults().first { it.seriesId == sid }.homeGroupId)

        // Unlocked repair moves it to the confirmed owner partition.
        assertEquals(1, app.library.repairMisattributedHistoryRows(app.settings.homeFolders, adultUnlocked = true))
        assertTrue(app.library.history.none { it.seriesId == sid })
        val stored = app.library.exportHistoryWithAdults().first { it.seriesId == sid }
        assertEquals(adultOwner.id, stored.homeGroupId)
        assertTrue(stored.homeGroupAdult)
        assertEquals(1500L, stored.updatedAt)

        assertTrue(
            app.library.visibleContinueWatching(setOf(adultOwner.id, adultWrong.id), adultUnlocked = false)
                .none { it.seriesId == sid },
        )
        assertNotNull(
            app.library.visibleContinueWatching(
                setOf(adultOwner.id, adultWrong.id), adultUnlocked = true,
                folderId = adultOwner.id, folderAdult = true,
            ).firstOrNull { it.seriesId == sid },
        )
        // Display shelf follows the open gate globally (1.0.101); the repair above
        // still proves exact-folder attribution stays partitioned in storage.
        assertNotNull(
            app.library.visibleContinueWatching(
                setOf(adultOwner.id, adultWrong.id), adultUnlocked = true,
                folderId = adultWrong.id, folderAdult = true,
            ).firstOrNull { it.seriesId == sid },
        )
    }

    @Test
    fun joiningNewAdultFolderHidesExistingHistoryInSameSessionWithoutRestart() {
        val app = RuntimeEnvironment.getApplication() as IdjApp
        val suffix = System.nanoTime().toString()
        val pluginId = "in-session-join-$suffix"
        val key = "plugin:$pluginId"
        val sid = PluginVideo.sid(pluginId, "in-session-join-series")

        // Boss 2026-12-30 report: watched first, history exists, then the plugin is
        // added to an 18+ folder and the folder hidden. Without an app restart the
        // history must hide in the same session (no manual repair call below).
        app.library.record(progress(sid, "", updatedAt = 1800L).copy(homeGroupAdult = false, seconds = 33.0))
        assertNotNull(
            app.library.visibleContinueWatching(emptySet(), adultUnlocked = false)
                .firstOrNull { it.seriesId == sid },
        )

        val folder = app.settings.createFolder(
            name = "会话内加入成人组 $suffix",
            sourceKeys = listOf(key),
            adult = true,
            confirmedSourceKeys = listOf(key),
        )

        assertTrue(app.library.history.none { it.seriesId == sid })
        assertTrue(
            app.library.visibleContinueWatching(setOf(folder.id), adultUnlocked = false)
                .none { it.seriesId == sid },
        )
        assertTrue(
            app.library.visibleContinueWatching(
                setOf(folder.id), adultUnlocked = false,
                folderId = "ordinary-shelf", folderAdult = false,
            ).none { it.seriesId == sid },
        )
        val stored = app.library.exportHistoryWithAdults().first { it.seriesId == sid }
        assertEquals(folder.id, stored.homeGroupId)
        assertTrue(stored.homeGroupAdult)
        assertEquals(33.0, stored.seconds, 0.001)
        assertNotNull(
            app.library.visibleContinueWatching(
                setOf(folder.id), adultUnlocked = true,
                folderId = folder.id, folderAdult = true,
            ).firstOrNull { it.seriesId == sid },
        )
    }

    @Test
    fun movingSourceIntoExistingAdultFolderHidesExistingHistoryInSameSession() {
        val app = RuntimeEnvironment.getApplication() as IdjApp
        val suffix = System.nanoTime().toString()
        val dummyKey = "plugin:in-session-move-dummy-$suffix"
        val folder = app.settings.createFolder(
            name = "会话内移入成人组 $suffix",
            sourceKeys = listOf(dummyKey),
            adult = true,
            confirmedSourceKeys = listOf(dummyKey),
        )
        val pluginId = "in-session-move-$suffix"
        val key = "plugin:$pluginId"
        val sid = PluginVideo.sid(pluginId, "in-session-move-series")
        app.library.record(progress(sid, "", updatedAt = 1900L).copy(homeGroupAdult = false, seconds = 21.0))

        app.settings.moveSourceToFolder(key, folder.id)

        assertTrue(app.library.history.none { it.seriesId == sid })
        assertTrue(
            app.library.visibleContinueWatching(setOf(folder.id), adultUnlocked = false)
                .none { it.seriesId == sid },
        )
        val stored = app.library.exportHistoryWithAdults().first { it.seriesId == sid }
        assertEquals(folder.id, stored.homeGroupId)
        assertTrue(stored.homeGroupAdult)
        assertEquals(21.0, stored.seconds, 0.001)
        assertNotNull(
            app.library.visibleContinueWatching(
                setOf(folder.id), adultUnlocked = true,
                folderId = folder.id, folderAdult = true,
            ).firstOrNull { it.seriesId == sid },
        )
    }

    @Test
    fun editingFolderToAdultHidesExistingHistoryInSameSession() {
        val app = RuntimeEnvironment.getApplication() as IdjApp
        val suffix = System.nanoTime().toString()
        val dummyKey = "plugin:in-session-edit-dummy-$suffix"
        val folder = app.settings.createFolder(
            name = "会话内编辑成人组 $suffix",
            sourceKeys = listOf(dummyKey),
            adult = false,
            confirmedSourceKeys = listOf(dummyKey),
        )
        val pluginId = "in-session-edit-$suffix"
        val key = "plugin:$pluginId"
        val sid = PluginVideo.sid(pluginId, "in-session-edit-series")
        app.library.record(progress(sid, "", updatedAt = 2000L).copy(homeGroupAdult = false, seconds = 7.0))

        val updated = folder.copy(sourceKeys = listOf(dummyKey, key), adult = true)
        assertTrue(app.settings.updateFolder(updated))

        assertTrue(app.library.history.none { it.seriesId == sid })
        assertTrue(
            app.library.visibleContinueWatching(setOf(folder.id), adultUnlocked = false)
                .none { it.seriesId == sid },
        )
        val stored = app.library.exportHistoryWithAdults().first { it.seriesId == sid }
        assertEquals(folder.id, stored.homeGroupId)
        assertTrue(stored.homeGroupAdult)
        assertEquals(7.0, stored.seconds, 0.001)
        assertNotNull(
            app.library.visibleContinueWatching(
                setOf(folder.id), adultUnlocked = true,
                folderId = folder.id, folderAdult = true,
            ).firstOrNull { it.seriesId == sid },
        )
    }

    private fun progress(seriesId: String, folderId: String, updatedAt: Long) = WatchProgress(
        seriesId = seriesId,
        title = seriesId,
        cover = "",
        episodeIndex = 0,
        episodeNumber = 1,
        seconds = 12.0,
        duration = 60.0,
        updatedAt = updatedAt,
        homeGroupId = folderId,
        homeGroupAdult = true,
    )

    private fun seedStaleAdultRecord(context: Context, folderId: String, progress: WatchProgress) {
        val encodedId = Base64.encodeToString(
            folderId.toByteArray(Charsets.UTF_8),
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING,
        )
        val row = JSONObject()
            .put("sid", progress.seriesId)
            .put("title", progress.title)
            .put("cover", progress.cover)
            .put("idx", progress.episodeIndex)
            .put("ep", progress.episodeNumber)
            .put("sec", progress.seconds)
            .put("dur", progress.duration)
            .put("at", progress.updatedAt)
            .put("epTitle", progress.episodeTitle)
            .put("epGroup", progress.episodeGroup)
            .put("homeGroupId", folderId)
            .put("homeGroupAdult", true)
        val prefs = context.getSharedPreferences("library", Context.MODE_PRIVATE)
        prefs.edit()
            .putString("adultHistoryFolders", JSONArray().put(folderId).toString())
            .putString("adultHistory.$encodedId", JSONArray().put(row).toString())
            .remove("adultHistoryMeta.$encodedId")
            .commit()
    }
}
