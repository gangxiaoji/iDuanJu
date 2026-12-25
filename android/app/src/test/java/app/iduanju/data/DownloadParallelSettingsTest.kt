package app.iduanju.data

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Boss 22:56 (1.1.6): simultaneous download episodes and per-episode threads
 * are adjustable persisted settings, defaulting to 5 and 16 when nothing is
 * saved — including the first open after upgrading from 1.1.5.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DownloadParallelSettingsTest {

    private val ctx: Context get() = RuntimeEnvironment.getApplication()

    @Before
    fun clearDownloadParallelKeys() {
        ctx.getSharedPreferences("idj", Context.MODE_PRIVATE).edit()
            .remove("downloadParallelEpisodes")
            .remove("downloadThreadsPerEpisode")
            .commit()
    }

    @Test
    fun defaultsAreFiveEpisodesAndSixteenThreads() {
        val settings = SettingsStore(ctx)
        assertEquals(5, DownloadParallelPrefs.DEFAULT_PARALLEL_EPISODES)
        assertEquals(16, DownloadParallelPrefs.DEFAULT_THREADS_PER_EPISODE)
        assertEquals(5, settings.downloadParallelEpisodes)
        assertEquals(16, settings.downloadThreadsPerEpisode)
    }

    @Test
    fun changedValuesPersistAcrossStoreInstances() {
        val first = SettingsStore(ctx)
        first.downloadParallelEpisodes = 3
        first.downloadThreadsPerEpisode = 24
        // A fresh store over the same prefs (restart / upgrade) keeps the
        // user's values instead of reverting to the defaults.
        val reopened = SettingsStore(ctx)
        assertEquals(3, reopened.downloadParallelEpisodes)
        assertEquals(24, reopened.downloadThreadsPerEpisode)
    }

    @Test
    fun valuesAreClampedToSafeRanges() {
        val settings = SettingsStore(ctx)
        settings.downloadParallelEpisodes = 99
        assertEquals(DownloadParallelPrefs.MAX_PARALLEL_EPISODES, settings.downloadParallelEpisodes)
        settings.downloadParallelEpisodes = 0
        assertEquals(1, settings.downloadParallelEpisodes)
        settings.downloadThreadsPerEpisode = 99
        assertEquals(DownloadParallelPrefs.MAX_THREADS_PER_EPISODE, settings.downloadThreadsPerEpisode)
        settings.downloadThreadsPerEpisode = 0
        assertEquals(1, settings.downloadThreadsPerEpisode)
        assertEquals(1, DownloadParallelPrefs.clampParallelEpisodes(-3))
        assertEquals(1, DownloadParallelPrefs.clampThreadsPerEpisode(-3))
    }
}
