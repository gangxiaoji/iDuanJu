package app.iduanju.data

import org.junit.Assert.assertEquals
import org.junit.Test

class SeasonHistoryMergeTest {

    private fun progress(
        sid: String,
        title: String,
        updatedAt: Long,
        homeGroupId: String = "",
        episodeNumber: Int = 1,
        seconds: Double = 0.0,
    ) = WatchProgress(
        seriesId = sid, title = title, cover = "", episodeIndex = episodeNumber - 1, episodeNumber = episodeNumber,
        seconds = seconds, duration = 0.0, updatedAt = updatedAt, homeGroupId = homeGroupId,
    )

    @Test
    fun sameSourceSameBaseDifferentSeasonsCollapseToLatest() {
        val rows = listOf(
            progress("111", "芽芽荷包里的烟火人间", 100L),
            progress("222", "芽芽荷包里的烟火人间第五季", 300L),
            progress("333", "芽芽荷包里的烟火人间第二季", 200L),
        )
        val merged = mergedSeasonHistory(rows)
        assertEquals(listOf("222"), merged.map { it.seriesId })
    }

    @Test
    fun bareTitleGroupsWithExplicitSeasonOne() {
        val rows = listOf(
            progress("111", "芽芽荷包里的烟火人间", 50L),
            progress("112", "芽芽荷包里的烟火人间第一季", 60L),
        )
        val merged = mergedSeasonHistory(rows)
        assertEquals(listOf("112"), merged.map { it.seriesId })
    }

    @Test
    fun wrappedTitlesMergeWithBareTitle() {
        val rows = listOf(
            progress("111", "芽芽荷包里的烟火人间", 100L),
            progress("222", "《芽芽荷包里的烟火人间第五季》", 200L),
        )
        assertEquals(listOf("222"), mergedSeasonHistory(rows).map { it.seriesId })
    }

    @Test
    fun spinoffsNeverMerge() {
        val rows = listOf(
            progress("111", "某剧", 100L),
            progress("112", "某剧番外", 200L),
            progress("113", "某剧特别篇", 300L),
            progress("114", "某剧第五季", 400L),
        )
        // 111 + 114 are one series (latest 114); spinoffs stay separate.
        assertEquals(listOf("114", "113", "112"), mergedSeasonHistory(rows).map { it.seriesId })
    }

    @Test
    fun differentSourcesNeverMerge() {
        val rows = listOf(
            progress("plugin:aaa:1", "某剧第五季", 100L),
            progress("plugin:bbb:2", "某剧第二季", 200L),
            progress("999", "某剧第三季", 300L),
        )
        assertEquals(3, mergedSeasonHistory(rows).size)
    }

    @Test
    fun multipleGroupsSortedByLatestWatchTime() {
        val rows = listOf(
            progress("101", "甲剧", 100L),
            progress("201", "乙剧", 300L),
            progress("102", "甲剧第二季", 200L),
            progress("301", "丙剧", 150L),
        )
        // a-group latest is 200 (102), b-group 300, c-group 150.
        assertEquals(listOf("201", "102", "301"), mergedSeasonHistory(rows).map { it.seriesId })
    }

    @Test
    fun mergeIsIdempotentAndEmptyStaysEmpty() {
        val rows = listOf(
            progress("111", "某剧", 100L),
            progress("222", "某剧第三季", 200L),
            progress("333", "另一部剧", 150L),
        )
        val once = mergedSeasonHistory(rows)
        assertEquals(once, mergedSeasonHistory(once))
        assertEquals(emptyList<WatchProgress>(), mergedSeasonHistory(emptyList()))
    }

    @Test
    fun baseKeyStripsSeasonSuffixAndRejectsSpinoffs() {
        assertEquals("芽芽荷包里的烟火人间", seasonMergeBaseKey("芽芽荷包里的烟火人间第五季"))
        assertEquals("芽芽荷包里的烟火人间", seasonMergeBaseKey("芽芽荷包里的烟火人间"))
        assertEquals(null, seasonMergeBaseKey("芽芽荷包里的烟火人间番外"))
        assertEquals(null, seasonMergeBaseKey(""))
    }

    @Test
    fun differentHomeGroupIdsStillMergeToLatestSeason() {
        // Season 5 entered from a home folder, season 3 later from search: one visible row,
        // the season watched last. Home-group attribution must not split the display.
        val season5 = progress(
            "555", "芽芽荷包里的烟火人间第五季", 200L,
            homeGroupId = "home-folder", episodeNumber = 405, seconds = 9.0,
        )
        val season3 = progress(
            "333", "芽芽荷包里的烟火人间第三季", 300L,
            homeGroupId = "", episodeNumber = 1, seconds = 1.0,
        )
        val rows = listOf(season5, season3)
        val merged = mergedSeasonHistory(rows)
        assertEquals(listOf("333"), merged.map { it.seriesId })
        // The merge is display-only: input rows (the stored per-sid progress) are unchanged,
        // so switching back to season 5 in the detail page still resumes its own progress.
        assertEquals(listOf(season5, season3), rows)
        assertEquals(405, rows.first { it.seriesId == "555" }.episodeNumber)
        assertEquals(9.0, rows.first { it.seriesId == "555" }.seconds, 0.0)
    }

    @Test
    fun spinoffsWithDifferentHomeGroupIdsStaySeparate() {
        val rows = listOf(
            progress("111", "某剧", 100L, homeGroupId = "folder-a"),
            progress("112", "某剧番外", 200L, homeGroupId = "folder-b"),
            progress("114", "某剧第五季", 300L, homeGroupId = ""),
        )
        // 111 + 114 are one series across home groups (latest 114); the spinoff stays separate.
        assertEquals(listOf("114", "112"), mergedSeasonHistory(rows).map { it.seriesId })
    }

    @Test
    fun adultFilteringStillRunsBeforeMerging() {
        // The pipeline shape used by visibleHistory: filter adult folders first, then merge.
        // Dropping homeGroupId from the merge key must not resurrect a locked adult row.
        val ordinary = progress("333", "某剧第三季", 100L)
        val adult = progress("555", "某剧第五季", 300L, homeGroupId = "adult-folder")
        val rows = listOf(ordinary, adult)
        val locked = mergedSeasonHistory(
            visibleHistoryForAdultFolderIds(rows, setOf("adult-folder"), adultUnlocked = false)
        )
        assertEquals(listOf("333"), locked.map { it.seriesId })
        val unlocked = mergedSeasonHistory(
            visibleHistoryForAdultFolderIds(rows, setOf("adult-folder"), adultUnlocked = true)
        )
        assertEquals(listOf("555"), unlocked.map { it.seriesId })
    }
}
