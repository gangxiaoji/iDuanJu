package app.iduanju.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Hidden group shown again (boss 2026-12-30): switching to it landed at the
 * category row instead of the very top. Groups visible from the start keep
 * epoch 0 and their remembered positions; a group that appears later, or
 * reappears after being hidden, gets a fresh epoch so its first entry
 * restores to the top on both list and grid pages.
 */
class HomeEntryEpochTest {

    @Test fun initialTokensKeepEpochZeroWithoutChanges() {
        val t = HomeEntryEpochTracker(listOf("a", "b"))
        assertEquals(0, t.epochFor("a"))
        assertEquals(0, t.epochFor("b"))
        assertTrue(t.onTokensChanged(listOf("a", "b")).isEmpty())
        assertEquals(0, t.epochFor("a"))
        assertEquals(0, t.epochFor("b"))
    }

    @Test fun newlyShownTokenGetsFreshEpochOthersUnchanged() {
        val t = HomeEntryEpochTracker(listOf("a", "b"))
        val changed = t.onTokensChanged(listOf("a", "b", "c"))
        assertEquals(listOf("c" to 1), changed)
        assertEquals(1, t.epochFor("c"))
        assertEquals(0, t.epochFor("a"))
        assertEquals(0, t.epochFor("b"))
    }

    @Test fun tokenReappearingAfterAbsenceGetsFreshEpoch() {
        val t = HomeEntryEpochTracker(listOf("a", "b"))
        assertEquals(listOf("c" to 1), t.onTokensChanged(listOf("a", "b", "c")))
        // c hidden again: no assignments, a/b untouched.
        assertTrue(t.onTokensChanged(listOf("a", "b")).isEmpty())
        // c shown again: fresh epoch, not the old one.
        assertEquals(listOf("c" to 2), t.onTokensChanged(listOf("a", "b", "c")))
        assertEquals(2, t.epochFor("c"))
        assertEquals(0, t.epochFor("a"))
    }

    @Test fun folderTokenBehavesLikeAnyOtherToken() {
        val t = HomeEntryEpochTracker(listOf("folder:1"))
        assertEquals(listOf("folder:2" to 1), t.onTokensChanged(listOf("folder:1", "folder:2")))
        assertEquals(1, t.epochFor("folder:2"))
    }

    @Test fun gridRestoreStaleEpochGoesToTopCurrentEpochKeepsPosition() {
        // Bucket written before the group was hidden/shown (or never written):
        // any remembered index is discarded in favour of the very top.
        assertEquals(0 to 0, homeGridRestoreIndex(bucketEpoch = -1, currentEpoch = 1, firstIndex = 1, firstOffset = 0))
        assertEquals(0 to 0, homeGridRestoreIndex(bucketEpoch = 0, currentEpoch = 1, firstIndex = 7, firstOffset = 300))
        // Same epoch: the remembered deeper position survives untouched.
        assertEquals(7 to 300, homeGridRestoreIndex(bucketEpoch = 1, currentEpoch = 1, firstIndex = 7, firstOffset = 300))
        // Same epoch near-top residual still normalizes (grid rule: item 0 only).
        assertEquals(0 to 0, homeGridRestoreIndex(bucketEpoch = 0, currentEpoch = 0, firstIndex = 0, firstOffset = 120))
        assertEquals(1 to 0, homeGridRestoreIndex(bucketEpoch = 0, currentEpoch = 0, firstIndex = 1, firstOffset = 0))
    }
}
