package app.iduanju.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    @Test fun snapshotReflectsAssignmentsIncludingFreshEpochs() {
        val t = HomeEntryEpochTracker(listOf("a"))
        assertEquals(mapOf("a" to 0), t.snapshot())
        t.onTokensChanged(listOf("a", "b"))
        assertEquals(mapOf("a" to 0, "b" to 1), t.snapshot())
    }

    @Test fun listRestoreStaleEpochGoesToTopCurrentEpochKeepsPosition() {
        // Bucket written before the group was hidden/shown (or never written):
        // the deep pre-hide position (category row) must not come back.
        assertEquals(0 to 0, homeListRestoreIndex(bucketEpoch = -1, currentEpoch = 1, firstIndex = 2, firstOffset = 0, secondItemMaxOffsetPx = 48))
        assertEquals(0 to 0, homeListRestoreIndex(bucketEpoch = 0, currentEpoch = 2, firstIndex = 3, firstOffset = 40, secondItemMaxOffsetPx = 48))
        // Same epoch: remembered deeper position survives (visited groups keep theirs).
        assertEquals(3 to 40, homeListRestoreIndex(bucketEpoch = 2, currentEpoch = 2, firstIndex = 3, firstOffset = 40, secondItemMaxOffsetPx = 48))
        // Same epoch near-top residual still normalizes with the list threshold.
        assertEquals(0 to 0, homeListRestoreIndex(bucketEpoch = 0, currentEpoch = 0, firstIndex = 1, firstOffset = 48, secondItemMaxOffsetPx = 48))
        assertEquals(1 to 49, homeListRestoreIndex(bucketEpoch = 0, currentEpoch = 0, firstIndex = 1, firstOffset = 49, secondItemMaxOffsetPx = 48))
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
    @Test fun freshEpochEntryFlagsStaleBucketOnly() {
        // First entry after the group was hidden/shown (or never written):
        // the bucket epoch differs and the entry must be flagged fresh.
        assertTrue(homeFreshEpochEntry(bucketEpoch = -1, currentEpoch = 1))
        assertTrue(homeFreshEpochEntry(bucketEpoch = 0, currentEpoch = 2))
        // Same epoch (continuously visible, visited before): not fresh, the
        // remembered position is kept.
        assertEquals(false, homeFreshEpochEntry(bucketEpoch = 2, currentEpoch = 2))
        assertEquals(false, homeFreshEpochEntry(bucketEpoch = 0, currentEpoch = 0))
    }

    @Test fun saverRestoreStaleEpochGoesToTopCurrentEpochKeepsPosition() {
        // List saver (48dp near-top threshold): a value saved under the
        // pre-hide epoch must not resurrect the category-row position on
        // the first click into the just-shown group (boss 12:19, 1.1.32).
        assertEquals(0 to 0, homeSaverRestoreIndex(savedIndex = 2, savedOffset = 0, savedEpoch = 0, currentEpoch = 1, secondItemMaxOffsetPx = 48))
        assertEquals(0 to 0, homeSaverRestoreIndex(savedIndex = 3, savedOffset = 40, savedEpoch = 0, currentEpoch = 2, secondItemMaxOffsetPx = 48))
        // Same epoch: position survives, near-top residual still normalizes.
        assertEquals(3 to 40, homeSaverRestoreIndex(savedIndex = 3, savedOffset = 40, savedEpoch = 2, currentEpoch = 2, secondItemMaxOffsetPx = 48))
        assertEquals(0 to 0, homeSaverRestoreIndex(savedIndex = 1, savedOffset = 48, savedEpoch = 2, currentEpoch = 2, secondItemMaxOffsetPx = 48))
        assertEquals(1 to 49, homeSaverRestoreIndex(savedIndex = 1, savedOffset = 49, savedEpoch = 2, currentEpoch = 2, secondItemMaxOffsetPx = 48))
        // Legacy two-element save (no epoch): normalized like before.
        assertEquals(0 to 0, homeSaverRestoreIndex(savedIndex = 1, savedOffset = 10, savedEpoch = null, currentEpoch = 5, secondItemMaxOffsetPx = 48))
        assertEquals(4 to 10, homeSaverRestoreIndex(savedIndex = 4, savedOffset = 10, savedEpoch = null, currentEpoch = 5, secondItemMaxOffsetPx = 48))
    }

    @Test fun gridSaverRestoreStaleEpochGoesToTopCurrentEpochKeepsPosition() {
        // Grid saver (item-0-only normalization): stale epoch discards any
        // saved index; same epoch keeps it, including item 1 at offset 0.
        assertEquals(0 to 0, homeSaverRestoreIndex(savedIndex = 1, savedOffset = 0, savedEpoch = 0, currentEpoch = 2, secondItemMaxOffsetPx = -1))
        assertEquals(0 to 0, homeSaverRestoreIndex(savedIndex = 7, savedOffset = 300, savedEpoch = 1, currentEpoch = 3, secondItemMaxOffsetPx = -1))
        assertEquals(7 to 300, homeSaverRestoreIndex(savedIndex = 7, savedOffset = 300, savedEpoch = 3, currentEpoch = 3, secondItemMaxOffsetPx = -1))
        assertEquals(1 to 0, homeSaverRestoreIndex(savedIndex = 1, savedOffset = 0, savedEpoch = 3, currentEpoch = 3, secondItemMaxOffsetPx = -1))
        assertEquals(0 to 0, homeSaverRestoreIndex(savedIndex = 0, savedOffset = 120, savedEpoch = 3, currentEpoch = 3, secondItemMaxOffsetPx = -1))
    }


    @Test fun freshSnapScrollsWhenDeepOnSlowHeroAndAfterWarm() {
        // Slow banner/hero: cold skeleton stage (heroVisible=false, topspacer
        // counted) and the warm recheck (heroVisible=true) both must land a
        // deep-restored fresh entry (category row) at the very top.
        assertTrue(homeFreshSnapNeedsScroll(true, false, 5, 2, 0))
        assertTrue(homeFreshSnapNeedsScroll(true, true, 5, 2, 0))
        assertTrue(homeFreshSnapNeedsScroll(true, true, 5, 3, 40))
    }

    @Test fun freshSnapStaysQuietAtTrueTopColdWarmAndCached() {
        // Cold: item 0 offset 0 inside the tall topspacer is the top.
        assertFalse(homeFreshSnapNeedsScroll(true, false, 5, 0, 0))
        // Warm/cached: spacer collapsed to 0dp, item 1 offset 0 renders at top.
        assertFalse(homeFreshSnapNeedsScroll(true, true, 5, 1, 0))
        // Cold item 1 with any offset is inside the spacer stage: still snap.
        assertTrue(homeFreshSnapNeedsScroll(true, false, 5, 1, 12))
    }

    @Test fun visitedPageAndUnlaidOutPageNeverSnap() {
        // Truly visited in this epoch: position retention wins, no snap.
        assertFalse(homeFreshSnapNeedsScroll(false, true, 5, 2, 0))
        assertFalse(homeFreshSnapNeedsScroll(false, null, 5, 7, 300))
        // Nothing laid out yet: wait, do not scroll into an empty list.
        assertFalse(homeFreshSnapNeedsScroll(true, true, 0, 2, 0))
    }

    @Test fun gridFreshSnapUsesStrictItemZeroRule() {
        // Grids pass heroVisible=null: item 1 is a real second item, not a hero.
        assertTrue(homeFreshSnapNeedsScroll(true, null, 9, 1, 0))
        assertFalse(homeFreshSnapNeedsScroll(true, null, 9, 0, 0))
    }

    @Test fun neverVisitedBucketInCurrentEpochIsFresh() {
        // A bucket never written by a settled visit keeps epoch -1 (default):
        // first true entry in any epoch is fresh, including a never-loaded
        // plugin page switched to inside its group (same group epoch).
        assertTrue(homeFreshEpochEntry(-1, 0))
        assertTrue(homeFreshEpochEntry(-1, 3))
        assertFalse(homeFreshEpochEntry(0, 0))
    }

    @Test fun feedBucketKeyDiffersPerSourceEvenWithSameTabLabel() {
        // Intra-group switch to a never-loaded source must not inherit the
        // previous source's bucket/saver slot via a shared tab label.
        assertEquals("feed:红果:全部榜单", homeFeedListBucketKey("红果", "全部榜单"))
        assertTrue(homeFeedListBucketKey("红果", "全部榜单") != homeFeedListBucketKey("AI剧", "全部榜单"))
        assertTrue(homeFeedListBucketKey("红果", "全部榜单") != homeFeedListBucketKey("红果", "剧星榜"))
    }

    @Test fun gridHeroPendingOnlyWhileFirstLoadInFlight() {
        // Boss 2026-12-30 on 1.1.37: final landing is at the true top, but
        // the page first sat at the wrong place for ~1s and then jumped.
        // While the first load is in flight (no items yet, not loaded, or
        // still loading) the hero structure must already be held.
        assertTrue(homeGridHeroPending(heroExpected = true, itemCount = 0, loading = true, loaded = false, hasErrorState = false))
        assertTrue(homeGridHeroPending(heroExpected = true, itemCount = 0, loading = false, loaded = false, hasErrorState = false))
        assertTrue(homeGridHeroPending(heroExpected = true, itemCount = 0, loading = true, loaded = true, hasErrorState = false))
    }

    @Test fun gridHeroPendingClearsOnLoadedEmptyErrorAndNoHero() {
        // A completed load that produced no items falls back to the plain
        // structure instead of holding a hero skeleton forever.
        assertFalse(homeGridHeroPending(heroExpected = true, itemCount = 0, loading = false, loaded = true, hasErrorState = false))
        // Error / verify states show their own full-width state, not a hero.
        assertFalse(homeGridHeroPending(heroExpected = true, itemCount = 0, loading = true, loaded = false, hasErrorState = true))
        assertFalse(homeGridHeroPending(heroExpected = true, itemCount = 0, loading = false, loaded = false, hasErrorState = true))
        // Pages without an expected hero (no-hero sources, non-first tabs)
        // never hold the hero structure.
        assertFalse(homeGridHeroPending(heroExpected = false, itemCount = 0, loading = true, loaded = false, hasErrorState = false))
        // Real items have arrived: the hero (or plain grid) replaces the
        // skeleton in place, pending no longer applies.
        assertFalse(homeGridHeroPending(heroExpected = true, itemCount = 3, loading = true, loaded = false, hasErrorState = false))
        assertFalse(homeGridHeroPending(heroExpected = true, itemCount = 9, loading = false, loaded = true, hasErrorState = false))
    }

    @Test fun heroTopZeroWhenHeroVisibleOrPending() {
        // 0dp top inset during the skeleton stage matches the warm state,
        // so warming the hero no longer shifts the page up by headerH.
        assertTrue(homeHeroTopZero(heroVisible = true, heroPending = false))
        assertTrue(homeHeroTopZero(heroVisible = false, heroPending = true))
        assertTrue(homeHeroTopZero(heroVisible = true, heroPending = true))
        // Neither visible nor pending (cold plain page, failed/empty, or
        // no-hero source): the header-height spacer stays.
        assertFalse(homeHeroTopZero(heroVisible = false, heroPending = false))
    }
}
