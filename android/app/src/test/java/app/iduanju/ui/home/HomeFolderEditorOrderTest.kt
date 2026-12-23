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
}
