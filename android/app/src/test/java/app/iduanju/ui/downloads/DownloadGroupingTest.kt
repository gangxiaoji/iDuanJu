package app.iduanju.ui.downloads

import app.iduanju.data.VideoDownloadState
import app.iduanju.data.VideoDownloadTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadGroupingTest {

    private fun task(
        id: String,
        sid: String,
        vid: String,
        ep: Int,
        state: VideoDownloadState,
        title: String = "剧-$sid",
        cover: String = "cover-$sid",
        downloaded: Long = 0L,
        total: Long = 0L,
        segmentsDone: Int = 0,
        segmentsTotal: Int = 0,
        homeFolderId: String = "",
        homeFolderAdult: Boolean = false,
        createdAt: Long = ep.toLong(),
        updatedAt: Long = ep.toLong(),
        kind: String = "mp4Clear",
    ) = VideoDownloadTask(
        id = id, sid = sid, vid = vid, ep = ep, epTitle = "第$ep 集", page = null, media = null,
        title = title, cover = cover, quality = "1080p", codec = "h264", kind = kind,
        state = state, downloaded = downloaded, total = total,
        segmentsDone = segmentsDone, segmentsTotal = segmentsTotal,
        relPath = "$id.mp4", createdAt = createdAt, updatedAt = updatedAt,
        homeFolderId = homeFolderId, homeFolderAdult = homeFolderAdult,
    )

    @Test fun sameSeriesIsOneGroupEpisodesAscending() {
        val tasks = listOf(
            task("a3", "s1", "v1", 3, VideoDownloadState.COMPLETED),
            task("a1", "s1", "v1", 1, VideoDownloadState.COMPLETED),
            task("a2", "s1", "v1", 2, VideoDownloadState.COMPLETED),
        )
        val groups = groupDownloadTasks(tasks)
        assertEquals(1, groups.size)
        assertEquals(listOf(1, 2, 3), groups[0].tasks.map { it.ep })
        assertFalse(groups[0].active)
        assertEquals(3, groups[0].completedCount)
    }

    @Test fun activeGroupsFirstCompletedAfterNewestFirstInsideSection() {
        val doneOld = task("d1", "done-old", "v", 1, VideoDownloadState.COMPLETED, updatedAt = 10)
        val doneNew = task("d2", "done-new", "v", 1, VideoDownloadState.COMPLETED, updatedAt = 20)
        val activeOld = task("a1", "act-old", "v", 1, VideoDownloadState.DOWNLOADING, updatedAt = 15)
        val activeNew = task("a2", "act-new", "v", 1, VideoDownloadState.PAUSED, updatedAt = 25)
        val groups = groupDownloadTasks(listOf(doneOld, activeOld, doneNew, activeNew))
        assertEquals(
            listOf("act-new", "act-old", "done-new", "done-old"),
            groups.map { it.sid },
        )
        assertEquals(listOf(true, true, false, false), groups.map { it.active })
    }

    @Test fun mixedSeriesStaysOneGroupInFrontSection() {
        val tasks = listOf(
            task("m1", "mix", "v", 1, VideoDownloadState.COMPLETED, downloaded = 100, total = 100),
            task("m2", "mix", "v", 2, VideoDownloadState.DOWNLOADING, downloaded = 50, total = 200),
            task("m3", "mix", "v", 3, VideoDownloadState.QUEUED),
            task("c1", "clean", "v", 1, VideoDownloadState.COMPLETED),
        )
        val groups = groupDownloadTasks(tasks)
        assertEquals(2, groups.size)
        assertEquals("mix", groups[0].sid)
        assertEquals(1, groups.count { it.sid == "mix" })
        assertTrue(groups[0].active)
        assertEquals(1, groups[0].completedCount)
        assertEquals(3, groups[0].totalCount)
        // active progress over unfinished byte-sized tasks only: 50/200
        assertEquals(0.25f, groups[0].activeProgress!!, 0.001f)
    }

    @Test fun hlsSegmentProgressWhenNoByteTotals() {
        val tasks = listOf(
            task("h1", "hls-series", "v", 1, VideoDownloadState.DOWNLOADING,
                kind = "hls", segmentsDone = 3, segmentsTotal = 12),
        )
        val group = groupDownloadTasks(tasks).single()
        assertEquals(0.25f, group.activeProgress!!, 0.001f)
    }

    @Test fun failedCountsAsUnfinishedAndSummarizes() {
        val tasks = listOf(
            task("f1", "fail-series", "v", 1, VideoDownloadState.FAILED),
            task("f2", "fail-series", "v", 2, VideoDownloadState.COMPLETED),
        )
        val group = groupDownloadTasks(tasks).single()
        assertTrue(group.active)
        assertEquals(1, group.failedCount)
    }

    @Test fun differentVidSameSidAreSeparateGroups() {
        val tasks = listOf(
            task("s1e1", "same-sid", "season-a", 1, VideoDownloadState.COMPLETED),
            task("s2e1", "same-sid", "season-b", 1, VideoDownloadState.COMPLETED),
        )
        assertEquals(2, groupDownloadTasks(tasks).size)
    }

    @Test fun lockedAdultTasksAreInvisibleAndNeverFormGroups() {
        val locked = task("l1", "adult-series", "v", 1, VideoDownloadState.COMPLETED,
            homeFolderId = "adult-folder", homeFolderAdult = true)
        val flaggedOnly = task("l2", "adult-series-2", "v", 1, VideoDownloadState.COMPLETED,
            homeFolderAdult = true)
        val folderOnly = task("l3", "adult-series-3", "v", 1, VideoDownloadState.COMPLETED,
            homeFolderId = "adult-folder")
        val normal = task("n1", "normal", "v", 1, VideoDownloadState.COMPLETED)
        val tasks = listOf(locked, flaggedOnly, folderOnly, normal)

        val lockedView = visibleDownloadTasks(tasks, adultUnlocked = false, adultFolderIds = setOf("adult-folder"))
        assertEquals(listOf("n1"), lockedView.map { it.id })
        assertEquals(listOf("normal"), groupDownloadTasks(lockedView).map { it.sid })

        val unlocked = visibleDownloadTasks(tasks, adultUnlocked = true, adultFolderIds = setOf("adult-folder"))
        assertEquals(4, unlocked.size)
    }

    @Test fun tasksForSeriesMatchesDetailJumpTarget() {
        val tasks = listOf(
            task("t1", "target", "v1", 1, VideoDownloadState.COMPLETED),
            task("t2", "target", "v2", 1, VideoDownloadState.DOWNLOADING),
            task("o1", "other", "v1", 1, VideoDownloadState.COMPLETED),
        )
        assertEquals(listOf("t1", "t2"), tasksForSeries(tasks, "target").map { it.id })
        assertTrue(tasksForSeries(tasks, "missing").isEmpty())
    }

    @Test fun headerFieldsComeFromFirstNonBlankTask() {
        val tasks = listOf(
            task("b1", "s", "v", 2, VideoDownloadState.COMPLETED, title = "", cover = ""),
            task("b2", "s", "v", 1, VideoDownloadState.COMPLETED, title = "真标题", cover = "real-cover"),
        )
        val group = groupDownloadTasks(tasks).single()
        assertEquals("真标题", group.title)
        assertEquals("real-cover", group.cover)
    }
}
