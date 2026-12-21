package app.iduanju.ui.home

import app.iduanju.data.HomeFolder
import app.iduanju.data.WatchProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeAdultAccessStateTest {
    @Test
    fun requiresFiveTapsWithinThreeSecondsAndDoesNotPersistAcrossInstances() {
        val access = HomeAdultAccessState()
        repeat(4) { access.recordHomeTap(it * 500L) }
        assertFalse(access.unlocked)
        access.recordHomeTap(2_000L)
        assertTrue(access.unlocked)
        assertFalse(HomeAdultAccessState().unlocked)
    }

    @Test
    fun fiveHomeTapsToggleAdultAccessAndNewProcessStateStartsLocked() {
        val access = HomeAdultAccessState()
        repeat(5) { access.recordHomeTap(it * 100L) }
        assertTrue(access.unlocked)

        repeat(5) { access.recordHomeTap(1_000L + it * 100L) }
        assertFalse(access.unlocked)

        repeat(5) { access.recordHomeTap(2_000L + it * 100L) }
        assertTrue(access.unlocked)
        assertFalse(HomeAdultAccessState().unlocked)
    }

    @Test
    fun expiredSequenceAndNonHomeTapInterruptUnlocking() {
        val expired = HomeAdultAccessState()
        repeat(4) { expired.recordHomeTap(it.toLong()) }
        expired.recordHomeTap(3_001L)
        assertFalse(expired.unlocked)

        val interrupted = HomeAdultAccessState()
        repeat(4) { interrupted.recordHomeTap(it.toLong()) }
        interrupted.interruptSequence()
        interrupted.recordHomeTap(10L)
        assertFalse(interrupted.unlocked)
        repeat(4) { interrupted.recordHomeTap(11L + it) }
        assertTrue(interrupted.unlocked)
    }

    @Test
    fun onlyExplicitlyMarkedFoldersAreHiddenRegardlessOfTheirName() {
        val folders = listOf(
            HomeFolder(id = "named-adult", name = "18+", adult = false),
            HomeFolder(id = "explicit", name = "普通收藏", adult = true),
        )
        assertEquals(listOf("named-adult"), visibleHomeFolders(folders, adultUnlocked = false).map { it.id })
        assertEquals(folders, visibleHomeFolders(folders, adultUnlocked = true))
        assertFalse(HomeFolder(id = "legacy", name = "旧文件夹").adult)
    }

    @Test
    fun lockedAdultFolderDoesNotLoadItsHistoryAndHidesOldRowsOnlyByExactFolderId() {
        var loads = 0
        val lockedFolder = historyForHomeFolder(
            folderId = "explicit",
            folderAdult = true,
            adultUnlocked = false,
            adultFolderIds = setOf("explicit"),
            loader = { loads++; listOf(progress("explicit", true)) },
        )
        assertTrue(lockedFolder.isEmpty())
        assertEquals(0, loads)

        val preMarked = progress("explicit", false)
        val unrelated = progress("other", false)
        val unknownSource = progress("", true)
        val history = listOf(preMarked, unrelated, unknownSource)
        assertEquals(
            listOf(unrelated, unknownSource),
            visibleHistoryForHome(history, adultUnlocked = false, adultFolderIds = setOf("explicit")),
        )
        assertEquals(history, visibleHistoryForHome(history, adultUnlocked = true, adultFolderIds = setOf("explicit")))

        val unlockedFolder = historyForHomeFolder(
            folderId = "explicit",
            folderAdult = true,
            adultUnlocked = true,
            adultFolderIds = setOf("explicit"),
            loader = { loads++; listOf(preMarked, unrelated) },
        )
        assertEquals(1, loads)
        assertEquals(listOf("explicit"), unlockedFolder.map { it.homeGroupId })
    }

    private fun progress(folderId: String, adult: Boolean) = WatchProgress(
        seriesId = "series-${folderId.ifBlank { "legacy" }}",
        title = "title",
        cover = "",
        episodeIndex = 0,
        episodeNumber = 1,
        seconds = 1.0,
        duration = 2.0,
        updatedAt = 1L,
        homeGroupId = folderId,
        homeGroupAdult = adult,
    )
}
