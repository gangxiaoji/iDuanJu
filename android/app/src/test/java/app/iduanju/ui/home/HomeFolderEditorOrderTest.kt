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
}
