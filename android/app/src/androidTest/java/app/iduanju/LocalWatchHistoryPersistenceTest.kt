package app.iduanju

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.test.platform.app.InstrumentationRegistry
import app.iduanju.core.plugin.PluginVideo
import app.iduanju.data.LibraryStore
import app.iduanju.data.WatchProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.util.UUID

class LocalWatchHistoryPersistenceTest {
    @Test fun pluginPlaybackProgressRemainsInAppLocalHistoryAcrossStoreReload() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val prefsName = "library-watch-history-test-${UUID.randomUUID()}"
        val isolatedContext = object : ContextWrapper(base) {
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
                base.getSharedPreferences(prefsName, mode)
        }
        val seriesId = PluginVideo.sid("com.cue.bilibili", "BV1234567890")
        val progress = WatchProgress(
            seriesId = seriesId,
            title = "本地历史测试视频",
            cover = "",
            episodeIndex = 1,
            episodeNumber = 2,
            seconds = 98.0,
            duration = 360.0,
            updatedAt = 1_765_000_000_000L,
        )

        try {
            val store = LibraryStore(isolatedContext)
            store.record(progress)
            store.flush()

            val reloaded = LibraryStore(isolatedContext)
            val saved = reloaded.progress(seriesId)
            assertNotNull("Bilibili plugin progress is persisted in App local history", saved)
            assertEquals("本地历史测试视频", saved!!.title)
            assertEquals(98.0, saved.seconds, 0.0)
            assertEquals(360.0, saved.duration, 0.0)
            assertEquals(2, saved.episodeNumber)
        } finally {
            base.getSharedPreferences(prefsName, Context.MODE_PRIVATE).edit().clear().commit()
            base.deleteSharedPreferences(prefsName)
        }
    }
}
