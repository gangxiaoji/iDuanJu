package app.iduanju.ui.tv.sync

import app.iduanju.data.WatchProgress
import org.junit.Assert.assertEquals
import org.junit.Test

class TvSyncHistoryGateTest {
    @Test
    fun pulledRowsUseExactExplicitAdultFolderIdsAndKeepUnknownSourcesVisible() {
        val adultFolderId = "explicit-adult-folder"
        val hiddenPreMarked = progress("pre-marked", adultFolderId, adult = false)
        val ordinary = progress("ordinary", "ordinary-folder", adult = false)
        val unknownSource = progress("unknown", "", adult = false)
        val pulled = listOf(hiddenPreMarked, ordinary, unknownSource)

        assertEquals(
            listOf(ordinary, unknownSource),
            visibleTvSyncPulledHistory(pulled, adultUnlocked = false, adultFolderIds = setOf(adultFolderId)),
        )
        assertEquals(
            pulled,
            visibleTvSyncPulledHistory(pulled, adultUnlocked = true, adultFolderIds = setOf(adultFolderId)),
        )
    }

    private fun progress(seriesId: String, folderId: String, adult: Boolean) = WatchProgress(
        seriesId = seriesId,
        title = seriesId,
        cover = "",
        episodeIndex = 0,
        episodeNumber = 1,
        seconds = 1.0,
        duration = 10.0,
        updatedAt = 1L,
        homeGroupId = folderId,
        homeGroupAdult = adult,
    )
}
