package app.iduanju.data

import android.content.Context
import android.os.Looper
import android.util.Base64
import app.iduanju.IdjApp
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
        assertEquals(listOf(deleted.seriesId), app.library.historyForFolder(folder.id, folderAdult = true, adultUnlocked = true).map { it.seriesId })

        // The real restore API parses the archive and enters restoreImpl.
        AppBackup.restore(context, archive)

        val restored = app.library.historyForFolder(folder.id, folderAdult = true, adultUnlocked = true)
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
        assertEquals(listOf(cleared.seriesId), app.library.historyForFolder(folder.id, folderAdult = true, adultUnlocked = true).map { it.seriesId })

        AppBackup.restore(context, archive)

        assertTrue(app.library.historyForFolder(folder.id, folderAdult = true, adultUnlocked = true).isEmpty())
        assertEquals(clearAt, app.library.watchHistoryMeta().adultClearedAt[folder.id])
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
