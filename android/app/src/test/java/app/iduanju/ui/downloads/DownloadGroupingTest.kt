package app.iduanju.ui.downloads

import app.iduanju.data.VideoDownloadState
import app.iduanju.data.VideoDownloadTask
import app.iduanju.data.WatchProgress
import app.iduanju.core.hongguo.HGEpisode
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
        // Real tasks carry a per-episode vid: the old sid+vid key split these.
        val tasks = listOf(
            task("a3", "s1", "v3", 3, VideoDownloadState.COMPLETED, title = "同名剧"),
            task("a1", "s1", "v1", 1, VideoDownloadState.COMPLETED, title = "同名剧"),
            task("a2", "s1", "v2", 2, VideoDownloadState.COMPLETED, title = "同名剧"),
        )
        val groups = groupDownloadTasks(tasks)
        assertEquals(1, groups.size)
        assertEquals(listOf(1, 2, 3), groups[0].tasks.map { it.ep })
        assertFalse(groups[0].active)
        assertEquals(3, groups[0].completedCount)
        assertEquals(0, groups[0].activeCount)
    }

    @Test fun bossScreenshotShapeMergesToOneRowWithCounts() {
        // 21:45 screenshot shape: same title/cover, ep2 inserted before ep1,
        // each episode with its own vid, both waiting. 1.1.4 showed two
        // headers ("已完成 0/1 集") for this; it must be one row, 2 active.
        val tasks = listOf(
            task("w2", "wan-sid", "wan-v2", 2, VideoDownloadState.QUEUED,
                title = "万妖图录传第十六季", cover = "wan-cover", updatedAt = 2),
            task("w1", "wan-sid", "wan-v1", 1, VideoDownloadState.QUEUED,
                title = "万妖图录传第十六季", cover = "wan-cover", updatedAt = 1),
        )
        val groups = groupDownloadTasks(tasks)
        assertEquals(1, groups.size)
        assertEquals(listOf(1, 2), groups[0].tasks.map { it.ep })
        assertEquals(2, groups[0].activeCount)
        assertEquals(0, groups[0].completedCount)
        assertEquals("万妖图录传第十六季", groups[0].title)
    }


    @Test fun seasonSidsOfSameDramaMergeAcrossVids() {
        // Different season entries (different sid + vid) of the same drama on
        // the same source are one viewer-visible series (history merge rule).
        val tasks = listOf(
            task("s16e2", "hg:1002", "v-b", 2, VideoDownloadState.DOWNLOADING,
                title = "万妖图录传第十六季", downloaded = 10, total = 100, updatedAt = 30),
            task("s15e9", "hg:1001", "v-a", 9, VideoDownloadState.COMPLETED,
                title = "万妖图录传第十五季", downloaded = 100, total = 100, updatedAt = 20),
            task("s16e1", "hg:1002", "v-c", 1, VideoDownloadState.COMPLETED,
                title = "万妖图录传第十六季", downloaded = 100, total = 100, updatedAt = 10),
        )
        val groups = groupDownloadTasks(tasks)
        assertEquals(1, groups.size)
        assertEquals(1, groups[0].activeCount)
        assertEquals(2, groups[0].completedCount)
        assertEquals("hg:1002", groups[0].sid) // newest relevant sid is the representative
        // inner page order is episode ascending across the merged row
        assertEquals(listOf(1, 2, 9), groups[0].tasks.map { it.ep })
    }

    @Test fun sameTitleDifferentSourceStaysSeparate() {
        val tasks = listOf(
            task("p1", "plugin:alpha:1", "v", 1, VideoDownloadState.COMPLETED, title = "同名剧"),
            task("c1", "cms:site1:1", "v", 1, VideoDownloadState.COMPLETED, title = "同名剧"),
        )
        assertEquals(2, groupDownloadTasks(tasks).size)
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
            task("m1", "mix", "v1", 1, VideoDownloadState.COMPLETED, title = "混合剧", downloaded = 100, total = 100),
            task("m2", "mix", "v2", 2, VideoDownloadState.DOWNLOADING, title = "混合剧", downloaded = 50, total = 200),
            task("m3", "mix", "v3", 3, VideoDownloadState.QUEUED, title = "混合剧"),
            task("c1", "clean", "v", 1, VideoDownloadState.COMPLETED, title = "干净剧"),
        )
        val groups = groupDownloadTasks(tasks)
        assertEquals(2, groups.size)
        assertEquals("mix", groups[0].sid)
        assertEquals(1, groups.count { it.sid == "mix" })
        assertTrue(groups[0].active)
        assertEquals(1, groups[0].completedCount)
        assertEquals(2, groups[0].activeCount)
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
            task("f1", "fail-series", "v1", 1, VideoDownloadState.FAILED, title = "失败剧"),
            task("f2", "fail-series", "v2", 2, VideoDownloadState.COMPLETED, title = "失败剧"),
        )
        val group = groupDownloadTasks(tasks).single()
        assertTrue(group.active)
        assertEquals(1, group.failedCount)
        assertEquals(1, group.activeCount)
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

    @Test fun tasksForSeriesKeyMatchesDetailAndPlayerTargets() {
        val tasks = listOf(
            task("t1", "hg:2001", "v1", 1, VideoDownloadState.COMPLETED, title = "目标剧第一季"),
            task("t2", "hg:2002", "v2", 1, VideoDownloadState.DOWNLOADING, title = "目标剧第二季"),
            task("o1", "other", "v1", 1, VideoDownloadState.COMPLETED, title = "别的剧"),
        )
        // Detail/player jump target is computed from the current sid+title…
        val key = downloadSeriesKeyForSid(tasks, "hg:2002", "目标剧第二季")
        assertEquals(listOf("t1", "t2"), tasksForSeriesKey(tasks, key).map { it.id })
        // …and from a bare sid alone (task titles still carry the merge).
        val bareKey = downloadSeriesKeyForSid(tasks, "hg:2001")
        assertEquals(key, bareKey)
        assertTrue(tasksForSeriesKey(tasks, "sid\u0000missing").isEmpty())
        // The outer row for this key holds exactly those tasks.
        val row = groupDownloadTasks(tasks).single { it.key == key }
        assertEquals(listOf("t1", "t2"), row.tasks.map { it.id })
        assertEquals(1, row.activeCount)
        assertEquals(1, row.completedCount)
    }

    @Test fun headerFieldsComeFromNewestNonBlankTask() {
        val tasks = listOf(
            task("b1", "s", "v2", 2, VideoDownloadState.COMPLETED, title = "", cover = "", updatedAt = 99),
            task("b2", "s", "v1", 1, VideoDownloadState.COMPLETED, title = "真标题", cover = "real-cover", updatedAt = 1),
        )
        val group = groupDownloadTasks(tasks).single()
        assertEquals("真标题", group.title)
        assertEquals("real-cover", group.cover)
        // The blank-title task joins the titled sibling's group everywhere the
        // key is recomputed (outer list, inner page, detail/player targets).
        assertEquals(listOf("b2", "b1"), group.tasks.map { it.id })
        assertEquals(group.key, downloadSeriesKeyForSid(tasks, "s"))
        assertEquals(listOf("b2", "b1"), tasksForSeriesKey(tasks, group.key).map { it.id })
    }

    @Test fun groupCoverPrefersResolvedLocalFileCover() {
        // Newest task still carries the remote cover; an older episode already
        // has its .cover.jpg backfilled locally — the row must show the file.
        val tasks = listOf(
            task("lc2", "lc", "v2", 2, VideoDownloadState.COMPLETED, title = "本地封面剧", cover = "https://img.example/new.jpg", updatedAt = 99),
            task("lc1", "lc", "v1", 1, VideoDownloadState.COMPLETED, title = "本地封面剧", cover = "https://img.example/old.jpg", updatedAt = 1),
        )
        val group = groupDownloadTasks(tasks) { t ->
            if (t.id == "lc1") "file:///data/dl/old.cover.jpg" else t.cover
        }.single()
        assertEquals("file:///data/dl/old.cover.jpg", group.cover)
        // Without a local file resolver the newest non-blank remote cover wins.
        assertEquals("https://img.example/new.jpg", groupDownloadTasks(tasks).single().cover)
    }

    @Test fun pickerExistingStatesMapDownloadingCompletedAndFailed() {
        // Boss 00:10 shape: eps 1-3 already downloading must map by index so
        // the sheet can lock them; FAILED maps too but stays unlocked.
        val eps = (1..6).map { HGEpisode(it, "v$it", 60, "第 $it 集") }
        val tasks = listOf(
            task("t1", "s", "v1", 1, VideoDownloadState.DOWNLOADING),
            task("t2", "s", "v2", 2, VideoDownloadState.DOWNLOADING),
            task("t3", "s", "v3", 3, VideoDownloadState.DOWNLOADING),
            task("t4", "s", "v4", 4, VideoDownloadState.COMPLETED),
            task("t5", "s", "v5", 5, VideoDownloadState.FAILED),
        )
        val states = downloadPickerExistingStates(eps, tasks)
        assertEquals(VideoDownloadState.DOWNLOADING, states[0])
        assertEquals(VideoDownloadState.DOWNLOADING, states[1])
        assertEquals(VideoDownloadState.DOWNLOADING, states[2])
        assertEquals(VideoDownloadState.COMPLETED, states[3])
        assertEquals(VideoDownloadState.FAILED, states[4])
        assertFalse(states.containsKey(5))
        assertTrue(downloadPickerLocked(VideoDownloadState.DOWNLOADING))
        assertTrue(downloadPickerLocked(VideoDownloadState.QUEUED))
        assertTrue(downloadPickerLocked(VideoDownloadState.PAUSED))
        assertTrue(downloadPickerLocked(VideoDownloadState.COMPLETED))
        assertFalse(downloadPickerLocked(VideoDownloadState.FAILED))
    }

    @Test fun pickerExistingStatesFallBackToEpisodeNumber() {
        // Stored vid from another line no longer matches: ep fallback still locks.
        val eps = listOf(HGEpisode(1, "new-v1", 60, "第 1 集"), HGEpisode(2, "new-v2", 60, "第 2 集"))
        val tasks = listOf(task("old1", "s", "old-v1", 1, VideoDownloadState.QUEUED))
        val states = downloadPickerExistingStates(eps, tasks)
        assertEquals(VideoDownloadState.QUEUED, states[0])
        assertFalse(states.containsKey(1))
    }

    @Test fun selectAllOnlyChecksSelectableEpisodes() {
        // 1.1.9 boss 08:14: 「全选」must mirror the 1.1.7 lock rule — locked
        // indices (downloading/waiting/paused/completed) are never added, so
        // they cannot be counted again or create duplicate tasks. FAILED is
        // not locked, so a failed episode stays selectable via 全选.
        val locked = setOf(0, 1, 2, 3, 4, 5) // eps 1-6 already have tasks
        val selectable = downloadPickerSelectableIndices(20, locked)
        assertEquals((6..19).toSet(), selectable)
        assertFalse(selectable.any { it in locked })
        // Confirm after 全选 creates only the selectable ones.
        assertEquals(selectable, downloadPickerNewSelection(selectable, locked))
        // Even if a locked index somehow sits in the selection, confirm drops it.
        assertEquals(selectable, downloadPickerNewSelection(selectable + locked, locked))
    }

    @Test fun selectAllWithNoSelectableEpisodesIsEmpty() {
        // Boundary: every episode already has a non-FAILED task -> 全选 has
        // nothing to check (button disabled in UI) and confirm stays at 0.
        assertEquals(emptySet<Int>(), downloadPickerSelectableIndices(3, setOf(0, 1, 2)))
        assertEquals(emptySet<Int>(), downloadPickerSelectableIndices(0, emptySet()))
        assertEquals(emptySet<Int>(), downloadPickerNewSelection(emptySet(), setOf(0)))
    }

    @Test fun deselectAllReturnsToZeroWithoutTouchingLocked() {
        // 「全不选」clears only the manual selection (incl. pre-checked start
        // episode); locked rows keep their display state outside `selected`
        // and existing tasks are untouched (nothing here mutates tasks).
        assertEquals(emptySet<Int>(), downloadPickerNewSelection(emptySet(), setOf(0, 1)))
    }

    @Test fun rangeSelectionForwardReverseAndSameEpisode() {
        // Boss 09:24: 点一集开始、再点一集结束；正反点序结果相同，同集连点只选它。
        assertEquals(setOf(2, 3, 4, 5), downloadPickerRangeSelection(2, 5, 20, emptySet()))
        assertEquals(setOf(2, 3, 4, 5), downloadPickerRangeSelection(5, 2, 20, emptySet()))
        assertEquals(setOf(4), downloadPickerRangeSelection(4, 4, 20, emptySet()))
    }

    @Test fun rangeSelectionKeepsLockedAsAnchorsOnly() {
        // 锁定集（下载中/等待/暂停/已完成）可作起止锚点，但不进选择、不计数；
        // FAILED 不在锁定集内，区间内可重选。区间是加法：区间外手动勾保留。
        val locked = setOf(0, 1, 2, 3)
        val range = downloadPickerRangeSelection(0, 6, 20, locked)
        assertEquals(setOf(4, 5, 6), range)
        assertFalse(range.any { it in locked })
        val manualOutside = setOf(18)
        assertEquals(setOf(4, 5, 6, 18), downloadPickerNewSelection(manualOutside + range, locked))
        // 同集连点点在锁定集上：只作锚点，什么都不选。
        assertEquals(emptySet<Int>(), downloadPickerRangeSelection(1, 1, 20, locked))
    }

    @Test fun rangeTapArmsThenCompletesAndClearsAnchor() {
        val locked = setOf(7)
        val first = downloadPickerRangeTap(null, 5, 20, locked)
        assertEquals(5, first.nextAnchor)
        assertEquals(emptySet<Int>(), first.addedIndices)
        assertFalse(first.rangeComplete)
        // 反序结束点：5..9，锁定 7 不计入；完成后锚点清空、模式退出由 UI 执行。
        val second = downloadPickerRangeTap(first.nextAnchor, 9, 20, locked)
        assertEquals(setOf(5, 6, 8, 9), second.addedIndices)
        assertEquals(null, second.nextAnchor)
        assertTrue(second.rangeComplete)
        // 同集第二点：只选它自己（可选时）。
        val same = downloadPickerRangeTap(3, 3, 20, locked)
        assertEquals(setOf(3), same.addedIndices)
        assertTrue(same.rangeComplete)
    }

    @Test fun rangeTapRejectsOutOfBounds() {
        assertEquals(emptySet<Int>(), downloadPickerRangeSelection(-1, 3, 20, emptySet()))
        assertEquals(emptySet<Int>(), downloadPickerRangeSelection(0, 20, 20, emptySet()))
        assertEquals(emptySet<Int>(), downloadPickerRangeSelection(0, 1, 0, emptySet()))
        val bad = downloadPickerRangeTap(null, 20, 20, emptySet())
        assertEquals(null, bad.nextAnchor)
        assertFalse(bad.rangeComplete)
    }

    @Test fun invertSelectionFlipsOnlySelectableEpisodes() {
        // Boss 10:12 follow-up 「反选」: checked selectable unchecks, unchecked
        // selectable checks (FAILED reselectable included); locked episodes
        // (downloading/waiting/paused/completed) stay out — never counted,
        // never re-created as tasks. Confirm-side new selection drops any
        // locked index that somehow slips in.
        val locked = setOf(0, 1, 2, 3, 4, 5)
        val selectable = downloadPickerSelectableIndices(20, locked)
        val inverted = downloadPickerInvertedSelection(setOf(7, 8, 18), selectable, locked)
        assertEquals(selectable - setOf(7, 8, 18), inverted)
        assertFalse(inverted.any { it in locked })
        assertEquals(inverted, downloadPickerNewSelection(inverted, locked))
        assertEquals(inverted, downloadPickerNewSelection(inverted + locked, locked))
        // FAILED (index 6, not locked) flips on like any selectable episode.
        assertTrue(6 in inverted)
        // Inverting twice restores the original manual selection.
        assertEquals(setOf(7, 8, 18), downloadPickerInvertedSelection(inverted, selectable, locked))
        // Nothing selectable -> nothing to flip (button disabled in UI).
        assertEquals(emptySet<Int>(), downloadPickerInvertedSelection(emptySet(), emptySet(), setOf(0, 1)))
    }

    @Test fun rangeTabOpensOnCurrentEpisodeSegment() {
        // Boss 10:12 follow-up: download picker tabs share the playback
        // picker's 30-episode segments; opening at ep183 (index 182 of 210)
        // selects the 181-210 tab. Tapping a tab scrolls the grid to that
        // segment's first index (UI-side), manual grid scroll leaves the tab.
        assertEquals(6, app.iduanju.ui.detail.EpisodeGroups.indexOfEpisode(210, 182))
        assertEquals(0, app.iduanju.ui.detail.EpisodeGroups.indexOfEpisode(210, 5))
        assertEquals(2, app.iduanju.ui.detail.EpisodeGroups.indexOfEpisode(210, 60))
        // A fresh season (new sid/eps) recomputes from its own start episode.
        assertEquals(1, app.iduanju.ui.detail.EpisodeGroups.indexOfEpisode(45, 44))
    }

    @Test fun pickerExistingStatesPreferNonFailedOnDuplicate() {
        val eps = listOf(HGEpisode(1, "v1", 60, "第 1 集"))
        val tasks = listOf(
            task("f1", "s", "v1", 1, VideoDownloadState.FAILED, updatedAt = 99),
            task("q1", "s", "v1", 1, VideoDownloadState.QUEUED, updatedAt = 1),
        )
        assertEquals(VideoDownloadState.QUEUED, downloadPickerExistingStates(eps, tasks)[0])
    }

    private fun watch(sid: String, title: String, ep: Int, updatedAt: Long) = WatchProgress(
        seriesId = sid, title = title, cover = "", episodeIndex = ep - 1,
        episodeNumber = ep, seconds = 0.0, duration = 0.0, updatedAt = updatedAt,
    )

    @Test fun watchedMapsByExactSidWithLabelAndEpisodeTag() {
        val t1 = task("w1", "s1", "v1", 1, VideoDownloadState.COMPLETED, title = "风雨清北路")
        val t2 = task("w2", "s1", "v2", 2, VideoDownloadState.COMPLETED, title = "风雨清北路")
        val groups = groupDownloadTasks(listOf(t1, t2))
        val mapped = downloadWatchedBySeries(listOf(t1, t2), listOf(watch("s1", "风雨清北路", 2, 100)))
        val info = mapped[groups[0].key]
        assertEquals(DownloadWatchedInfo("s1", 2, 100), info)
        assertEquals("看到第2集", info?.label)
        assertTrue(isWatchedDownloadEpisode(t2, info))
        assertFalse(isWatchedDownloadEpisode(t1, info))
        assertFalse(isWatchedDownloadEpisode(t2, null))
    }

    @Test fun watchedMergesAcrossSeasonSidsAndPicksNewestRow() {
        val s15e3 = task("s15e3", "hg:1001", "v-a", 3, VideoDownloadState.COMPLETED, title = "万妖图录传第十五季")
        val s16e3 = task("s16e3", "hg:1002", "v-b", 3, VideoDownloadState.COMPLETED, title = "万妖图录传第十六季")
        val tasks = listOf(s15e3, s16e3)
        val groups = groupDownloadTasks(tasks)
        assertEquals(1, groups.size)
        val mapped = downloadWatchedBySeries(
            tasks,
            listOf(
                watch("hg:1001", "万妖图录传第十五季", 9, 20),
                watch("hg:1002", "万妖图录传第十六季", 3, 30),
            ),
        )
        val info = mapped[groups[0].key]
        assertEquals("hg:1002", info?.seriesId)
        assertEquals(3, info?.episodeNumber)
        // Per-episode tag is exact sid+ep: the same ep on the other season sid is not tagged.
        assertTrue(isWatchedDownloadEpisode(s16e3, info))
        assertFalse(isWatchedDownloadEpisode(s15e3, info))
    }

    @Test fun watchedNeverMatchesDifferentSourceOrMissingHistory() {
        val tasks = listOf(
            task("p1", "plugin:alpha:1", "v", 1, VideoDownloadState.COMPLETED, title = "同名剧"),
            task("n1", "s-nohist", "v", 1, VideoDownloadState.COMPLETED, title = "无历史剧"),
        )
        val mapped = downloadWatchedBySeries(tasks, listOf(watch("cms:site1:1", "同名剧", 5, 99)))
        assertTrue(mapped.isEmpty())
        assertTrue(downloadWatchedBySeries(tasks, emptyList()).isEmpty())
        assertTrue(downloadWatchedBySeries(emptyList(), listOf(watch("s1", "风雨清北路", 2, 1))).isEmpty())
    }

    @Test fun watchedBlankTitleRowStillMapsByExactSid() {
        val t = task("b1", "s9", "v1", 4, VideoDownloadState.COMPLETED, title = "某剧名")
        val groups = groupDownloadTasks(listOf(t))
        val mapped = downloadWatchedBySeries(listOf(t), listOf(watch("s9", "", 4, 50)))
        assertEquals(4, mapped[groups[0].key]?.episodeNumber)
    }

    @Test fun watchedPicksNewestThenHigherEpisodeAndIgnoresLive() {
        val t = task("n1", "s5", "v1", 1, VideoDownloadState.COMPLETED, title = "追剧中")
        val groups = groupDownloadTasks(listOf(t))
        val live = WatchProgress(
            seriesId = "tvl:1", title = "追剧中", cover = "", episodeIndex = 0,
            episodeNumber = 1, seconds = 0.0, duration = 0.0, updatedAt = 999,
            episodeTitle = "CCTV1",
        )
        val mapped = downloadWatchedBySeries(
            listOf(t),
            listOf(
                watch("s5", "追剧中", 2, 20),
                watch("s5", "追剧中", 7, 20),
                watch("s5", "追剧中", 5, 10),
                live,
            ),
        )
        assertEquals(7, mapped[groups[0].key]?.episodeNumber)
    }

    @Test fun deleteSeriesMessageListsTitleTotalAndNonZeroStatesOnly() {
        val tasks = listOf(
            task("d1", "del", "v1", 1, VideoDownloadState.DOWNLOADING, title = "测试剧"),
            task("d2", "del", "v2", 2, VideoDownloadState.QUEUED, title = "测试剧"),
            task("d3", "del", "v3", 3, VideoDownloadState.PAUSED, title = "测试剧"),
            task("d4", "del", "v4", 4, VideoDownloadState.COMPLETED, title = "测试剧"),
            task("d5", "del", "v5", 5, VideoDownloadState.COMPLETED, title = "测试剧"),
            task("d6", "del", "v6", 6, VideoDownloadState.FAILED, title = "测试剧"),
        )
        val group = groupDownloadTasks(tasks).single()
        val msg = deleteSeriesConfirmMessage(group)
        assertTrue(msg.contains("《测试剧》共 6 集"))
        assertTrue(msg.contains("下载中 1 集"))
        assertTrue(msg.contains("等待 1 集"))
        assertTrue(msg.contains("已暂停 1 集"))
        assertTrue(msg.contains("已完成 2 集"))
        assertTrue(msg.contains("失败 1 集"))
        assertTrue(msg.contains("播放历史不会删除"))
        val doneOnly = groupDownloadTasks(
            listOf(task("x1", "done", "v1", 1, VideoDownloadState.COMPLETED, title = "完结剧")),
        ).single()
        val doneMsg = deleteSeriesConfirmMessage(doneOnly)
        assertTrue(doneMsg.contains("已完成 1 集"))
        assertFalse(doneMsg.contains("下载中"))
        assertFalse(doneMsg.contains("失败"))
    }

}
