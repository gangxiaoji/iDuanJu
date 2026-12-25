package app.iduanju.data

import android.os.Looper
import app.iduanju.IdjApp
import app.iduanju.core.plugin.PluginVideo
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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

/**
 * Boss 1.1.2 report: dramas watched while a hidden (adult) folder was shown
 * lost their covers after exit/re-enter and re-showing the folder, in both
 * history and the detail poster, while playback still worked. Chain: the
 * plugin detail carried no cover, so the row was persisted blank; after a
 * restart the adult partition never warmed the peek cache (ordinary rows do
 * at load), so no fallback source remained for history/detail.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = IdjApp::class, sdk = [35])
class AdultCoverRestartTest {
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
    fun adultCoverSurvivesRestartReloadAndBlankRewrite() {
        val app = RuntimeEnvironment.getApplication() as IdjApp
        val suffix = System.nanoTime().toString()
        val pluginId = "cover-$suffix"
        val folder = app.settings.createFolder(
            name = "封面重启回归",
            sourceKeys = listOf("plugin:$pluginId"),
            adult = true,
            confirmedSourceKeys = listOf("plugin:$pluginId"),
        )
        val sid = PluginVideo.sid(pluginId, "series-${folder.id}")
        val title = "封面重启剧${folder.id}"
        val cover = "https://example.net/poster-${folder.id}.jpg"
        app.library.record(
            WatchProgress(
                seriesId = sid,
                title = title,
                cover = cover,
                episodeIndex = 0,
                episodeNumber = 1,
                seconds = 12.0,
                duration = 90.0,
                updatedAt = 1000L,
                homeGroupId = folder.id,
                homeGroupAdult = true,
            ),
        )

        // Simulate exit + re-enter: in-memory peek/detail caches are gone, and
        // adult rows are not warmed at load (they stay locked away).
        app.library.reloadFromPrefs()
        assertEquals("", app.library.peekCoverSafe(sid))

        // Locked: neither the row nor its cover leaks or warms the peek cache.
        val locked = app.library.historyForFolder(
            folderId = folder.id,
            folderAdult = true,
            adultUnlocked = false,
            adultFolderIds = setOf(folder.id),
        )
        assertTrue(locked.isEmpty())
        assertEquals("", app.library.peekCoverSafe(sid))

        // Re-shown (unlocked): the persisted cover comes back and warms the
        // peek cache that history thumbnails and the detail hero fall back to.
        val unlocked = app.library.historyForFolder(
            folderId = folder.id,
            folderAdult = true,
            adultUnlocked = true,
            adultFolderIds = setOf(folder.id),
        )
        val restored = unlocked.firstOrNull { it.seriesId == sid }
        assertNotNull(restored)
        assertEquals(cover, restored!!.cover)
        assertEquals(title, restored.title)
        assertEquals(cover, app.library.peekCoverSafe(sid))

        // Rewatching from history with a detail that carries no cover/title
        // must not erase the stored ones.
        app.library.record(restored.copy(cover = "", title = "", seconds = 40.0, updatedAt = 2000L))
        val afterRewrite = app.library.historyForFolder(
            folderId = folder.id,
            folderAdult = true,
            adultUnlocked = true,
            adultFolderIds = setOf(folder.id),
        ).first { it.seriesId == sid }
        assertEquals(cover, afterRewrite.cover)
        assertEquals(title, afterRewrite.title)
        assertEquals(40.0, afterRewrite.seconds, 0.001)
    }

    @Test
    fun ordinaryCoverSurvivesBlankRewrite() {
        val app = RuntimeEnvironment.getApplication() as IdjApp
        val sid = "ordinary-cover-${System.nanoTime()}"
        val title = "普通封面剧$sid"
        val cover = "https://example.net/ordinary-$sid.jpg"
        app.library.record(
            WatchProgress(sid, title, cover, 0, 1, 5.0, 60.0, 3000L),
        )
        app.library.record(
            WatchProgress(sid, "", "", 0, 1, 25.0, 60.0, 4000L),
        )
        val stored = app.library.history.first { it.seriesId == sid }
        assertEquals(cover, stored.cover)
        assertEquals(title, stored.title)
        assertEquals(25.0, stored.seconds, 0.001)
    }
}
