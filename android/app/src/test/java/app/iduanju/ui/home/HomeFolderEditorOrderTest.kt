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
    fun dragOffsetClampsOnlyAtSelectedSegmentEnds() {
        assertEquals(-30f, clampFolderDragOffset(-30f, 52f, hasSelectedAbove = true, hasSelectedBelow = true), 0.001f)
        assertEquals(-26f, clampFolderDragOffset(-80f, 52f, hasSelectedAbove = false, hasSelectedBelow = true), 0.001f)
        assertEquals(26f, clampFolderDragOffset(80f, 52f, hasSelectedAbove = true, hasSelectedBelow = false), 0.001f)
        assertEquals(10f, clampFolderDragOffset(10f, 52f, hasSelectedAbove = false, hasSelectedBelow = false), 0.001f)
        assertEquals(-26f, clampFolderDragOffset(-80f, 52f, hasSelectedAbove = false, hasSelectedBelow = false), 0.001f)
    }

    @Test
    fun dragEdgeAutoScrollStepsOnlyTowardMoreSelectedItems() {
        val up = folderDragEdgeScrollStep(10f, 220f, 64f, 22f, hasSelectedAbove = true, hasSelectedBelow = true)
        assertEquals(-22f * (0.3f + 0.7f * (54f / 64f)), up, 0.01f)
        assertEquals(0f, folderDragEdgeScrollStep(10f, 220f, 64f, 22f, hasSelectedAbove = false, hasSelectedBelow = true), 0.001f)
        val down = folderDragEdgeScrollStep(210f, 220f, 64f, 22f, hasSelectedAbove = true, hasSelectedBelow = true)
        assertEquals(22f * (0.3f + 0.7f * (54f / 64f)), down, 0.01f)
        assertEquals(0f, folderDragEdgeScrollStep(210f, 220f, 64f, 22f, hasSelectedAbove = true, hasSelectedBelow = false), 0.001f)
        assertEquals(0f, folderDragEdgeScrollStep(110f, 220f, 64f, 22f, true, true), 0.001f)
        assertEquals(-22f, folderDragEdgeScrollStep(-50f, 220f, 64f, 22f, true, true), 0.01f)
        assertEquals(22f, folderDragEdgeScrollStep(300f, 220f, 64f, 22f, true, true), 0.01f)
        assertEquals(0f, folderDragEdgeScrollStep(10f, 0f, 64f, 22f, true, true), 0.001f)
    }

    @Test
    fun dragPointerViewportYIsInvariantUnderSlotMoveAndAutoScroll() {
        // slotTop 100, size 52, handle 52, finger at handle centre -> 126
        assertEquals(126f, folderDragPointerViewportY(100f, 52f, 26f, 52f), 0.001f)
        // list auto-scrolled up 22px: slot moves down 22, finger local Y drops 22 -> same finger Y
        assertEquals(126f, folderDragPointerViewportY(122f, 52f, 4f, 52f), 0.001f)
        // swapped one row down: slot +52, finger local Y -52 relative to handle -> same finger Y
        assertEquals(126f, folderDragPointerViewportY(152f, 52f, -26f, 52f), 0.001f)
        // finger dragged above the viewport: local Y far negative, finger Y goes past the top
        assertEquals(-40f, folderDragPointerViewportY(100f, 52f, -140f, 52f), 0.001f)
    }

    @Test
    fun dragDerivedOffsetCompensatesSwapAndScrollWithoutAccumulating() {
        // drag started slotTop 100 finger 126; finger now 160 -> visual top 134, offset 34
        assertEquals(34f, folderDragDerivedOffset(100f, 126f, 160f, 100f), 0.001f)
        // after swapping down one 52px row the slot top is 152; offset compensates to -18, visual stays 134
        assertEquals(-18f, folderDragDerivedOffset(100f, 126f, 160f, 152f), 0.001f)
        // after the list auto-scrolled down 20px the slot top is 132; offset 2, visual still 134
        assertEquals(2f, folderDragDerivedOffset(100f, 126f, 160f, 132f), 0.001f)
        // finger stationary (160) and slot moved by scroll: derived visual top never drifts
        assertEquals(134f, 132f + folderDragDerivedOffset(100f, 126f, 160f, 132f), 0.001f)
    }

    @Test
    fun dragEdgeAutoScrollFollowsFingerPositionOnly() {
        // finger beyond the top of the viewport: max upward step, drag state itself is not ended
        assertEquals(-22f, folderDragEdgeScrollStep(-80f, 220f, 64f, 22f, true, true), 0.01f)
        // finger in the middle: no scrolling even though a row visual could sit at an edge
        assertEquals(0f, folderDragEdgeScrollStep(110f, 220f, 64f, 22f, true, true), 0.001f)
        // finger beyond the bottom: max downward step only while the finger stays there
        assertEquals(22f, folderDragEdgeScrollStep(300f, 220f, 64f, 22f, true, true), 0.01f)
    }
}
