package app.iduanju.data

import org.junit.Assert.assertEquals
import org.junit.Test

class SeasonHistoryMergeTest {

    private fun progress(sid: String, title: String, updatedAt: Long) = WatchProgress(
        seriesId = sid, title = title, cover = "", episodeIndex = 0, episodeNumber = 1,
        seconds = 0.0, duration = 0.0, updatedAt = updatedAt,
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
}
