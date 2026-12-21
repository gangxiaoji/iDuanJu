package app.iduanju.data

import android.content.Context
import android.os.Looper
import android.util.Base64
import app.iduanju.IdjApp
import app.iduanju.ui.home.clearVisibleHomeHistory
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
            listOf(preMarked.seriesId),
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
