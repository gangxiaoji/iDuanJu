package app.iduanju.ui.home

import app.iduanju.data.HomeFolder
import org.junit.Assert.assertEquals
import org.junit.Test

class HomeFolderEditorOrderTest {

    private fun ref(key: String) = HomePageRef(key, key, key, HomePageKind.PLUGIN)

    @Test
    fun selectedCandidatesComeFirstInFolderOrderUnselectedKeepOriginalOrder() {
        val candidates = listOf("a", "b", "c", "d", "e").map(::ref)
        val ordered = homeFolderCandidatesInDisplayOrder(candidates, listOf("d", "b", "missing", "d"))
        assertEquals(listOf("d", "b", "a", "c", "e"), ordered.map { it.key })
    }

    @Test
    fun noSelectionKeepsCandidateOrderAndEmptyCandidatesStayEmpty() {
        val candidates = listOf("a", "b").map(::ref)
        assertEquals(listOf("a", "b"), homeFolderCandidatesInDisplayOrder(candidates, emptyList()).map { it.key })
        assertEquals(emptyList<HomePageRef>(), homeFolderCandidatesInDisplayOrder(emptyList(), listOf("a")))
    }

    @Test
    fun movingSelectedSwapsOnlyWithinSelectionAndPreservesConfirmations() {
        val state = HomeFolderSourceSelection(
            selectedKeys = listOf("a", "b", "c"),
            confirmedKeys = listOf("a", "b"),
            newlySelectedKeys = listOf("c"),
        )
        assertEquals(
            listOf("b", "a", "c"),
            moveHomeFolderSourceSelection(state, "a", 1).selectedKeys,
        )
        assertEquals(
            listOf("a", "c", "b"),
            moveHomeFolderSourceSelection(state, "c", -1).selectedKeys,
        )
        val moved = moveHomeFolderSourceSelection(state, "b", -1)
        assertEquals(listOf("b", "a", "c"), moved.selectedKeys)
        assertEquals(state.confirmedKeys, moved.confirmedKeys)
        assertEquals(state.newlySelectedKeys, moved.newlySelectedKeys)
    }

    @Test
    fun movingAtBoundaryOrUnknownKeyIsNoOp() {
        val state = HomeFolderSourceSelection(listOf("a", "b"), listOf("a"), emptyList())
        assertEquals(state, moveHomeFolderSourceSelection(state, "a", -1))
        assertEquals(state, moveHomeFolderSourceSelection(state, "b", 1))
        assertEquals(state, moveHomeFolderSourceSelection(state, "unknown", 1))
        val single = HomeFolderSourceSelection(listOf("a"), listOf("a"), emptyList())
        assertEquals(single, moveHomeFolderSourceSelection(single, "a", 1))
    }

    @Test
    fun initialSelectionPreservesSavedFolderOrder() {
        val folder = HomeFolder(
            id = "f1",
            name = "收藏",
            sourceKeys = listOf("c", "a", "c", "b"),
            confirmedSourceKeys = listOf("a"),
        )
        val selection = initialHomeFolderSourceSelection(folder, seedKey = null)
        assertEquals(listOf("c", "a", "b"), selection.selectedKeys)
        assertEquals(listOf("a"), selection.confirmedKeys)
    }

    @Test
    fun pinningSelectedMovesToTopOnlyWithinSelectionAndPreservesMarks() {
        val state = HomeFolderSourceSelection(
            selectedKeys = listOf("a", "b", "c"),
            confirmedKeys = listOf("a", "b"),
            newlySelectedKeys = listOf("c"),
        )
        val pinned = pinHomeFolderSourceSelectionToTop(state, "c")
        assertEquals(listOf("c", "a", "b"), pinned.selectedKeys)
        assertEquals(state.confirmedKeys, pinned.confirmedKeys)
        assertEquals(state.newlySelectedKeys, pinned.newlySelectedKeys)
        assertEquals(state.selectedKeys.toSet(), pinned.selectedKeys.toSet())
    }

    @Test
    fun pinningFirstUnknownOrSingleIsNoOp() {
        val state = HomeFolderSourceSelection(listOf("a", "b"), listOf("a"), emptyList())
        assertEquals(state, pinHomeFolderSourceSelectionToTop(state, "a"))
        assertEquals(state, pinHomeFolderSourceSelectionToTop(state, "unknown"))
        val single = HomeFolderSourceSelection(listOf("a"), listOf("a"), emptyList())
        assertEquals(single, pinHomeFolderSourceSelectionToTop(single, "a"))
    }

    @Test
    fun movingToTargetSelectedKeySwapsWithinSelectionOnly() {
        val state = HomeFolderSourceSelection(
            selectedKeys = listOf("a", "b", "c", "d"),
            confirmedKeys = listOf("a"),
            newlySelectedKeys = listOf("d"),
        )
        assertEquals(
            listOf("b", "c", "a", "d"),
            moveHomeFolderSourceSelectionToTarget(state, "a", "c", afterTarget = true).selectedKeys,
        )
        assertEquals(
            listOf("a", "d", "b", "c"),
            moveHomeFolderSourceSelectionToTarget(state, "d", "b", afterTarget = false).selectedKeys,
        )
        assertEquals(state, moveHomeFolderSourceSelectionToTarget(state, "a", "unknown", afterTarget = true))
        assertEquals(state.selectedKeys.toSet(), moveHomeFolderSourceSelectionToTarget(state, "a", "c", true).selectedKeys.toSet())
    }

    @Test
    fun reorderingClampsTargetIntoSelection() {
        val state = HomeFolderSourceSelection(listOf("a", "b", "c"), listOf("a"), emptyList())
        assertEquals(listOf("b", "c", "a"), reorderHomeFolderSourceSelection(state, "a", 99).selectedKeys)
        assertEquals(listOf("c", "a", "b"), reorderHomeFolderSourceSelection(state, "c", -5).selectedKeys)
    }

    @Test
    fun dragSwapDirectionFollowsHalfRowThresholdWithinSelection() {
        // row 100px -> threshold 52px, mirroring ChannelOrderBody's 0.52 factor
        assertEquals(0, folderDragSwapDirection(0f, 1, 4, 100f))
        assertEquals(0, folderDragSwapDirection(52f, 1, 4, 100f))
        assertEquals(1, folderDragSwapDirection(53f, 1, 4, 100f))
        assertEquals(0, folderDragSwapDirection(-52f, 1, 4, 100f))
        assertEquals(-1, folderDragSwapDirection(-53f, 1, 4, 100f))
        // segment boundaries: never swap out of the selection
        assertEquals(0, folderDragSwapDirection(-500f, 0, 4, 100f))
        assertEquals(0, folderDragSwapDirection(500f, 3, 4, 100f))
        // degenerate inputs
        assertEquals(0, folderDragSwapDirection(500f, 1, 4, 0f))
        assertEquals(0, folderDragSwapDirection(500f, 1, 1, 100f))
        assertEquals(0, folderDragSwapDirection(500f, -1, 4, 100f))
    }

    @Test
    fun singleDragEventSwapsAtMostOnceEvenForHugeDelta() {
        // Mirrors onFolderDragDelta for one event: accumulate, swap once, compensate one row.
        val state = HomeFolderSourceSelection(listOf("a", "b", "c", "d"), listOf("a"), emptyList())
        var offset = 1000f
        val dir = folderDragSwapDirection(offset, 0, 4, 100f)
        assertEquals(1, dir)
        offset -= dir * 100f
        val moved = moveHomeFolderSourceSelectionToTarget(state, "a", "b", afterTarget = true)
        assertEquals(listOf("b", "a", "c", "d"), moved.selectedKeys)
        // The remaining 900px stays as visual offset only; no second swap happens
        // without another drag event (a stationary finger sends none).
        assertEquals(900f, offset, 0.001f)
    }

    @Test
    fun accumulatedSmallDragDeltasSwapOncePerRowCrossed() {
        // Finger moving in small events (row 100px, threshold 52px): one swap after
        // crossing half a row with one-row compensation; moving back swaps back;
        // at the segment top further upward travel never swaps out of the selection.
        var offset = 0f
        fun dragEvent(state: HomeFolderSourceSelection, key: String, dy: Float): HomeFolderSourceSelection {
            offset += dy
            val idx = state.selectedKeys.indexOf(key)
            val dir = folderDragSwapDirection(offset, idx, state.selectedKeys.size, 100f)
            if (dir == 0) return state
            offset -= dir * 100f
            return moveHomeFolderSourceSelectionToTarget(state, key, state.selectedKeys[idx + dir], afterTarget = dir > 0)
        }
        var state = HomeFolderSourceSelection(listOf("a", "b", "c", "d"), listOf("a"), emptyList())
        repeat(3) { state = dragEvent(state, "a", 20f) } // 60px crosses 52 -> one swap, offset -40
        assertEquals(listOf("b", "a", "c", "d"), state.selectedKeys)
        assertEquals(-40f, offset, 0.001f)
        repeat(3) { state = dragEvent(state, "a", 20f) } // back to +20: no further swap
        assertEquals(listOf("b", "a", "c", "d"), state.selectedKeys)
        state = dragEvent(state, "a", -80f) // offset -60 crosses upward -> swap back once, offset 40
        assertEquals(listOf("a", "b", "c", "d"), state.selectedKeys)
        state = dragEvent(state, "a", -500f) // at the top: direction stays 0
        assertEquals(listOf("a", "b", "c", "d"), state.selectedKeys)
    }

    @Test
    fun edgeScrollDirectionFollowsFingerViewportZones() {
        // viewport 600px, edge zone 150px: top zone <150, bottom zone >450
        assertEquals(0, folderEdgeScrollDirection(300f, 600f, 150f))
        assertEquals(0, folderEdgeScrollDirection(150f, 600f, 150f))
        assertEquals(-1, folderEdgeScrollDirection(149f, 600f, 150f))
        assertEquals(0, folderEdgeScrollDirection(450f, 600f, 150f))
        assertEquals(1, folderEdgeScrollDirection(451f, 600f, 150f))
        // finger dragged beyond the viewport (above the window / below the list)
        // still counts as the corresponding edge zone
        assertEquals(-1, folderEdgeScrollDirection(-80f, 600f, 150f))
        assertEquals(1, folderEdgeScrollDirection(900f, 600f, 150f))
        // degenerate inputs never scroll
        assertEquals(0, folderEdgeScrollDirection(100f, 0f, 150f))
        assertEquals(0, folderEdgeScrollDirection(100f, 600f, 0f))
        assertEquals(0, folderEdgeScrollDirection(Float.NaN, 600f, 150f))
    }

    @Test
    fun edgeScrollStepIsZeroInMiddleProportionalInZoneAndBounded() {
        // Row 100px -> cap 9px per 16.7ms reference frame (~5.4 rows/s at
        // 60fps); floor is only 6% of the cap at the zone's inner edge
        // (~0.35 row/s). Speed eases in quadratically with penetration, so
        // brushing the edge barely moves the list instead of flinging it.
        assertEquals(0f, folderEdgeScrollStepPx(300f, 600f, 150f, 100f), 0.001f)
        assertEquals(0f, folderEdgeScrollStepPx(Float.NaN, 600f, 150f, 100f), 0.001f)
        assertEquals(0f, folderEdgeScrollStepPx(599f, 600f, 150f, 0f), 0.001f)
        val shallowDown = folderEdgeScrollStepPx(460f, 600f, 150f, 100f)
        val midDown = folderEdgeScrollStepPx(525f, 600f, 150f, 100f)
        val deepDown = folderEdgeScrollStepPx(590f, 600f, 150f, 100f)
        val beyondDown = folderEdgeScrollStepPx(900f, 600f, 150f, 100f)
        // Just inside the zone (penetration 10/150): still near the floor.
        assertEquals(0.578f, shallowDown, 0.001f)
        assertEquals(true, midDown > shallowDown)
        assertEquals(true, deepDown > midDown)
        assertEquals(7.91f, deepDown, 0.01f)
        assertEquals(9f, beyondDown, 0.001f) // capped at 0.09 * row height
        val shallowUp = folderEdgeScrollStepPx(140f, 600f, 150f, 100f)
        val beyondUp = folderEdgeScrollStepPx(-80f, 600f, 150f, 100f)
        assertEquals(true, shallowUp < 0f)
        assertEquals(true, shallowDown in 0f..9f)
        assertEquals(-9f, beyondUp, 0.001f)
        assertEquals(shallowDown, -folderEdgeScrollStepPx(600f - 460f, 600f, 150f, 100f), 0.001f)
        // Ease-in: halfway into the zone is far below halfway to the cap.
        assertEquals(true, midDown < 4.5f)
    }

    @Test
    fun fingerViewportYFollowsBaselinePlusOwnTravelOnly() {
        // Baseline captured at drag start: finger 430px into a 600px viewport.
        // The finger's own travel (+170px) derives the current position (600px,
        // at the bottom edge) — programmatic scrolling is never part of THIS
        // cumulative value, so scrolling alone cannot move this position or keep
        // the finger in an edge zone once it returns to the middle. (The dragged
        // row's offset separately accumulates the actual scroll delta; see
        // edgeScrollCompensationMovesDraggedCardWithFingerAndStepsPerRowPassed.)
        assertEquals(600f, folderDragFingerViewportY(430f, 170f), 0.001f)
        assertEquals(1, folderEdgeScrollDirection(folderDragFingerViewportY(430f, 170f), 600f, 150f))
        // Finger back up by its own travel: middle of the viewport, no scroll.
        assertEquals(300f, folderDragFingerViewportY(430f, -130f), 0.001f)
        assertEquals(0, folderEdgeScrollDirection(folderDragFingerViewportY(430f, -130f), 600f, 150f))
        // No travel yet: still the baseline itself.
        assertEquals(430f, folderDragFingerViewportY(430f, 0f), 0.001f)
        // No baseline captured: NaN propagates and never scrolls.
        assertEquals(true, folderDragFingerViewportY(Float.NaN, 250f).isNaN())
        assertEquals(0, folderEdgeScrollDirection(folderDragFingerViewportY(Float.NaN, 250f), 600f, 150f))
    }

    @Test
    fun scrollCompensationCancelsLayoutShiftAndClampAddsNothing() {
        // The dragged row's layout moves opposite to the scroll delta; adding only
        // the ACTUAL delta to its translation keeps its visual position unchanged
        // under a stationary finger. A step clamped at a list end really moves 0px
        // and contributes nothing, so holding at the end cannot build up phantom
        // travel that would later fling the row.
        assertEquals(-20f, folderDragOffsetAfterScroll(10f, -30f), 0.001f)
        assertEquals(30f, folderDragOffsetAfterScroll(-70f, 100f), 0.001f)
        assertEquals(42f, folderDragOffsetAfterScroll(42f, 0f), 0.001f)
    }

    @Test
    fun edgeScrollCompensationMovesDraggedCardWithFingerAndStepsPerRowPassed() {
        // Mirrors the edge loop: the finger holds in an edge zone (no drag events),
        // the list really scrolls by whole pixels, and each actual delta is added
        // to the dragged offset before one half-row swap check. Row height 100px,
        // threshold 52px. Visual invariant per step: layout shift (-delta) plus
        // translation (+delta, minus one row on a swap whose layout jumps back by
        // one row) nets to the finger staying put — the card is not left behind
        // near the opposite viewport end as in 1.0.74.
        var offset = 0f
        fun scrollStep(state: HomeFolderSourceSelection, key: String, actualDeltaPx: Int): HomeFolderSourceSelection {
            offset = folderDragOffsetAfterScroll(offset, actualDeltaPx.toFloat())
            val idx = state.selectedKeys.indexOf(key)
            val dir = folderDragSwapDirection(offset, idx, state.selectedKeys.size, 100f)
            if (dir == 0) return state
            offset -= dir * 100f
            return moveHomeFolderSourceSelectionToTarget(state, key, state.selectedKeys[idx + dir], afterTarget = dir > 0)
        }
        var state = HomeFolderSourceSelection(listOf("a", "b", "c", "d"), listOf("a"), emptyList())
        // Brushing the bottom edge (small actual deltas): no swap until a row is
        // actually passed — 40px of real scroll is still short of the threshold.
        repeat(2) { state = scrollStep(state, "a", 20) }
        assertEquals(listOf("a", "b", "c", "d"), state.selectedKeys)
        assertEquals(40f, offset, 0.001f)
        // Holding at the edge keeps scrolling: crossing half a row steps exactly
        // once, with one-row compensation leaving the card under the finger.
        state = scrollStep(state, "a", 20)
        assertEquals(listOf("b", "a", "c", "d"), state.selectedKeys)
        assertEquals(-40f, offset, 0.001f)
        // Continuing to hold: the next row is passed after a full row of travel.
        repeat(5) { state = scrollStep(state, "a", 20) }
        assertEquals(listOf("b", "c", "a", "d"), state.selectedKeys)
        assertEquals(-40f, offset, 0.001f)
        // Finger back in the middle: no further scroll steps are applied, so no
        // further swaps can accumulate on their own.
        assertEquals(listOf("b", "c", "a", "d"), state.selectedKeys)
        assertEquals(-40f, offset, 0.001f)
        // Scrolling back up past the row swaps back exactly once.
        repeat(3) { state = scrollStep(state, "a", -20) }
        assertEquals(listOf("b", "a", "c", "d"), state.selectedKeys)
        assertEquals(40f, offset, 0.001f)
        // Clamped at the top of the selection: upward scroll travel never swaps
        // out of the selected segment, and a clamped 0px step adds nothing.
        offset = 0f
        var topState = HomeFolderSourceSelection(listOf("a", "b", "c", "d"), listOf("a"), emptyList())
        topState = scrollStep(topState, "a", -60)
        assertEquals(listOf("a", "b", "c", "d"), topState.selectedKeys)
        assertEquals(-60f, offset, 0.001f)
        topState = scrollStep(topState, "a", 0)
        assertEquals(listOf("a", "b", "c", "d"), topState.selectedKeys)
        assertEquals(-60f, offset, 0.001f)
    }

}
