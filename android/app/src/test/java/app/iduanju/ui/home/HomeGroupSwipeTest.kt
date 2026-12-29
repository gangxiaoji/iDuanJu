package app.iduanju.ui.home

import app.iduanju.core.cms.MacCMS
import app.iduanju.core.plugin.PluginVideo
import app.iduanju.data.HomeFolder
import app.iduanju.data.HomeFolderPlaybackOrigin
import app.iduanju.data.WatchProgress
import app.iduanju.data.withHomeFolderOrigin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeGroupSwipeTest {
    private fun page(key: String) = HomePageRef(key, key, Any(), HomePageKind.PLUGIN)

    private fun folderEntry(id: String, lastActiveKey: String?, vararg keys: String): HomeTopEntry.Folder {
        val members = keys.map(::page)
        return HomeTopEntry.Folder(
            HomeFolder(
                id = id,
                name = id,
                sourceKeys = keys.toList(),
                lastActiveKey = lastActiveKey,
                confirmedSourceKeys = keys.toList(),
            ),
            members,
        )
    }

    private fun fixture(aLast: String? = "plugin:a2", bLast: String? = "plugin:b2"): Pair<List<HomePageRef>, List<HomeTopEntry>> {
        val a = folderEntry("folder-a", aLast, "plugin:a1", "plugin:a2", "plugin:a3")
        val b = folderEntry("folder-b", bLast, "plugin:b1", "plugin:b2")
        val entries = listOf<HomeTopEntry>(a, b, HomeTopEntry.Source(page("plugin:s1")))
        val pages = listOf(a.members[0], a.members[1], a.members[2], b.members[0], b.members[1], page("plugin:s1"))
        return pages to entries
    }

    @Test
    fun leftSwipeIntoPreviousGroupLandsOnRememberedSourceNotRightmost() {
        val (pages, entries) = fixture()
        // From B's remembered b2 (index 4) swiping left settles on A's rightmost a3 (index 2);
        // the redirect must go to A's remembered a2 (index 1), never clamping to the edge.
        assertEquals(1, homeGroupEntryRedirectIndex(pages, entries, fromIndex = 4, toIndex = 2))
    }

    @Test
    fun rightSwipeIntoNextGroupLandsOnRememberedSourceNotLeftmost() {
        val (pages, entries) = fixture()
        assertEquals(4, homeGroupEntryRedirectIndex(pages, entries, fromIndex = 1, toIndex = 3))
    }

    @Test
    fun landingExactlyOnRememberedSourceNeedsNoRedirect() {
        val (pages, entries) = fixture()
        assertNull(homeGroupEntryRedirectIndex(pages, entries, fromIndex = 1, toIndex = 4))
        assertNull(homeGroupEntryRedirectIndex(pages, entries, fromIndex = 4, toIndex = 1))
    }

    @Test
    fun insideGroupSwipeStaysPut() {
        val (pages, entries) = fixture()
        assertNull(homeGroupEntryRedirectIndex(pages, entries, fromIndex = 0, toIndex = 2))
        assertNull(homeGroupEntryRedirectIndex(pages, entries, fromIndex = 3, toIndex = 4))
    }

    @Test
    fun swipeInsideGroupStepsToAdjacentGroupRememberedSource() {
        val (pages, entries) = fixture()
        // Boss T439/T451: from A (a2) swiping right past a3 must switch GROUP
        // to B's remembered b2 (index 4), not settle on a3 inside A.
        assertEquals(4, homeSwipeRedirectIndex(pages, entries, fromIndex = 1, toIndex = 2))
        // From B (b2) swiping left past b1 must switch to A's remembered a2 (1).
        assertEquals(1, homeSwipeRedirectIndex(pages, entries, fromIndex = 4, toIndex = 3))
    }

    @Test
    fun swipeAcrossGroupLandsOnRememberedAndEdgeBounces() {
        val (pages, entries) = fixture()
        // Cross-group settle on an edge plugin redirects to the remembered one.
        assertEquals(1, homeSwipeRedirectIndex(pages, entries, fromIndex = 4, toIndex = 2))
        assertEquals(4, homeSwipeRedirectIndex(pages, entries, fromIndex = 1, toIndex = 3))
        // Landing exactly on the remembered source needs no redirect.
        assertNull(homeSwipeRedirectIndex(pages, entries, fromIndex = 1, toIndex = 4))
        // Same-group swipe at the first group edge bounces back to the start page.
        assertEquals(2, homeSwipeRedirectIndex(pages, entries, fromIndex = 2, toIndex = 1))
        // Invalid / equal indices never redirect.
        assertNull(homeSwipeRedirectIndex(pages, entries, fromIndex = -1, toIndex = 3))
        assertNull(homeSwipeRedirectIndex(pages, entries, fromIndex = 1, toIndex = 1))
    }

    @Test
    fun standaloneTargetAndInvalidIndicesNeedNoRedirect() {
        val (pages, entries) = fixture()
        assertNull(homeGroupEntryRedirectIndex(pages, entries, fromIndex = 4, toIndex = 5))
        assertNull(homeGroupEntryRedirectIndex(pages, entries, fromIndex = -1, toIndex = 3))
        assertNull(homeGroupEntryRedirectIndex(pages, entries, fromIndex = 1, toIndex = 99))
        assertNull(homeGroupEntryRedirectIndex(pages, entries, fromIndex = 2, toIndex = 2))
    }

    @Test
    fun fromStandaloneIntoFolderRedirectsToRememberedSource() {
        val (pages, entries) = fixture()
        assertEquals(4, homeGroupEntryRedirectIndex(pages, entries, fromIndex = 5, toIndex = 3))
    }

    @Test
    fun deletedOrNeverVisitedRememberedSourceFallsBackToFirstMember() {
        val deleted = fixture(bLast = "plugin:b-gone")
        assertEquals(3, homeGroupEntryRedirectIndex(deleted.first, deleted.second, fromIndex = 1, toIndex = 4))

        val never = fixture(bLast = null)
        assertEquals(3, homeGroupEntryRedirectIndex(never.first, never.second, fromIndex = 1, toIndex = 4))
    }

    @Test
    fun hiddenRememberedSourceFallsBackToFirstAvailableMember() {
        // b2 was remembered but is no longer among the group's available members (hidden).
        val b = folderEntry("folder-b", "plugin:b2", "plugin:b1", "plugin:b3")
        val a = folderEntry("folder-a", "plugin:a2", "plugin:a1", "plugin:a2", "plugin:a3")
        val entries = listOf<HomeTopEntry>(a, b)
        val pages = listOf(a.members[0], a.members[1], a.members[2], b.members[0], b.members[1])
        assertEquals(3, homeGroupEntryRedirectIndex(pages, entries, fromIndex = 1, toIndex = 4))
    }

    private fun originFolders() = listOf(
        HomeFolder(
            id = "ordinary",
            name = "普通组",
            sourceKeys = listOf("plugin:ord-plugin", "cms:ord-site"),
            confirmedSourceKeys = listOf("plugin:ord-plugin", "cms:ord-site"),
        ),
        HomeFolder(
            id = "adult",
            name = "成人组",
            sourceKeys = listOf("plugin:adult-plugin"),
            adult = true,
            confirmedSourceKeys = listOf("plugin:adult-plugin"),
        ),
        HomeFolder(
            id = "dup-a",
            name = "重复归属 A",
            sourceKeys = listOf("plugin:dup-plugin"),
            confirmedSourceKeys = listOf("plugin:dup-plugin"),
        ),
        HomeFolder(
            id = "dup-b",
            name = "重复归属 B",
            sourceKeys = listOf("plugin:dup-plugin"),
            confirmedSourceKeys = listOf("plugin:dup-plugin"),
        ),
        HomeFolder(
            id = "unconfirmed",
            name = "未确认组",
            sourceKeys = listOf("plugin:unconf-plugin"),
            confirmedSourceKeys = emptyList(),
        ),
    )

    @Test
    fun noOriginResolverUsesExclusiveConfirmedOwnerOnly() {
        val folders = originFolders()
        assertEquals(
            HomeFolderPlaybackOrigin("ordinary", false),
            homeFolderOriginForSeriesId(folders, PluginVideo.sid("ord-plugin", "series-1")),
        )
        assertEquals(
            HomeFolderPlaybackOrigin("ordinary", false),
            homeFolderOriginForSeriesId(folders, MacCMS.sid("ord-site", "series-2")),
        )
        assertEquals(
            HomeFolderPlaybackOrigin("adult", true),
            homeFolderOriginForSeriesId(folders, PluginVideo.sid("adult-plugin", "series-3")),
        )
        // Shared ownership is ambiguous and unconfirmed membership proves nothing.
        assertNull(homeFolderOriginForSeriesId(folders, PluginVideo.sid("dup-plugin", "series-4")))
        assertNull(homeFolderOriginForSeriesId(folders, PluginVideo.sid("unconf-plugin", "series-5")))
        assertNull(homeFolderOriginForSeriesId(folders, "12345"))
        assertNull(homeFolderOriginForSeriesId(folders, "not-a-real-sid"))
    }

    @Test
    fun resolvedOriginAttributesFreshPlaybackRows() {
        val folders = originFolders()
        val ordinarySid = PluginVideo.sid("ord-plugin", "series-watched")
        val adultSid = PluginVideo.sid("adult-plugin", "series-watched")

        val ordinaryRow = WatchProgress(
            seriesId = ordinarySid, title = "剧", cover = "", episodeIndex = 0,
            episodeNumber = 1, seconds = 3.0, duration = 60.0, updatedAt = 10L,
        ).withHomeFolderOrigin(homeFolderOriginForSeriesId(folders, ordinarySid))
        assertEquals("ordinary", ordinaryRow.homeGroupId)
        assertEquals(false, ordinaryRow.homeGroupAdult)

        val adultRow = WatchProgress(
            seriesId = adultSid, title = "剧", cover = "", episodeIndex = 0,
            episodeNumber = 1, seconds = 3.0, duration = 60.0, updatedAt = 10L,
        ).withHomeFolderOrigin(homeFolderOriginForSeriesId(folders, adultSid))
        assertEquals("adult", adultRow.homeGroupId)
        assertTrue(adultRow.homeGroupAdult)
    }

    // Boss 1.0.98 verdict: the top-bar plugin name must never flash the
    // transient edge plugin during a group swipe; it switches once, at
    // settle, to the landing group's remembered plugin.
    @Test
    fun settledLabelSkipsTransientEdgePlugin() {
        val (pages, entries) = fixture()
        // From A remembered a2 (1) settling on B edge b1 (3): label is
        // B remembered b2 (4), never the transient b1.
        assertEquals(4, homeSettledLabelIndex(pages, entries, fromIndex = 1, toIndex = 3))
        // From B remembered b2 (4) settling on A edge a3 (2): label is a2 (1).
        assertEquals(1, homeSettledLabelIndex(pages, entries, fromIndex = 4, toIndex = 2))
        // Inside-group swipe settle steps to the adjacent group's
        // remembered plugin (same rule as the pager landing).
        assertEquals(4, homeSettledLabelIndex(pages, entries, fromIndex = 1, toIndex = 2))
        // Landing exactly on the remembered plugin keeps it.
        assertEquals(4, homeSettledLabelIndex(pages, entries, fromIndex = 1, toIndex = 4))
        // Standalone target keeps its own index.
        assertEquals(5, homeSettledLabelIndex(pages, entries, fromIndex = 4, toIndex = 5))
    }

    @Test
    fun settledLabelExplicitJumpAndCancelledSwipe() {
        val (pages, entries) = fixture()
        // Selector jump pre-set the pending page: label is the picked
        // plugin even where a swipe settle would have redirected.
        assertEquals(2, homeSettledLabelIndex(pages, entries, fromIndex = 4, toIndex = 2, pendingExplicitJumpPage = 2))
        // Cancelled swipe settles back on the start page: label holds it.
        assertEquals(1, homeSettledLabelIndex(pages, entries, fromIndex = 1, toIndex = 1))
        // Out-of-range settle falls back to the last settled page.
        assertEquals(4, homeSettledLabelIndex(pages, entries, fromIndex = 4, toIndex = 99))
    }

    // Entry pager (boss 2026-12-29 torn transition): the pager pages are top
    // entries, so a swipe lands directly on the target group's page, which
    // renders that group's remembered plugin from the first frame.
    @Test
    fun pagerEntriesKeepFoldersAndSourcesAndHideLockedOnes() {
        val (_, entries) = fixture()
        assertEquals(entries, homePagerEntries(entries, emptySet()))
        val lockedB = (entries[1] as HomeTopEntry.Folder).copy(
            folder = (entries[1] as HomeTopEntry.Folder).folder.copy(locked = true),
        )
        val withLocked = listOf(entries[0], lockedB, entries[2])
        assertEquals(listOf(entries[0], entries[2]), homePagerEntries(withLocked, emptySet()))
        assertEquals(withLocked, homePagerEntries(withLocked, setOf("folder-b")))
    }

    @Test
    fun pagerEntriesFallBackWhenEveryFolderLocked() {
        val (_, entries) = fixture()
        val locked = entries.map {
            if (it is HomeTopEntry.Folder) it.copy(folder = it.folder.copy(locked = true)) else it
        }
        val s1 = (entries[2] as HomeTopEntry.Source).page
        assertEquals(
            listOf(HomeTopEntry.Source(s1)),
            homePagerEntries(locked.dropLast(1), emptySet(), s1),
        )
        val fallback = page("plugin:fallback")
        assertEquals(
            listOf(HomeTopEntry.Source(fallback)),
            homePagerEntries(locked.dropLast(1), emptySet(), fallback),
        )
    }

    @Test
    fun entryIndexForPageKeyFindsOwningEntry() {
        val (_, entries) = fixture()
        assertEquals(0, homeEntryIndexForPageKey(entries, "plugin:a3"))
        assertEquals(1, homeEntryIndexForPageKey(entries, "plugin:b1"))
        assertEquals(2, homeEntryIndexForPageKey(entries, "plugin:s1"))
        assertNull(homeEntryIndexForPageKey(entries, "plugin:missing"))
        assertNull(homeEntryIndexForPageKey(entries, ""))
    }

    @Test
    fun entrySelectedPagePrefersSessionThenRememberedThenFirst() {
        val (_, entries) = fixture()
        val a = entries[0] as HomeTopEntry.Folder
        // Session pick (selector / member strip this run) wins.
        assertEquals("plugin:a3", homeEntrySelectedPage(a, "plugin:a3")?.key)
        // Stale session pick falls back to the folder's remembered source.
        assertEquals("plugin:a2", homeEntrySelectedPage(a, "plugin:gone")?.key)
        assertEquals("plugin:a2", homeEntrySelectedPage(a, null)?.key)
        // Remembered source gone -> first member.
        val stale = a.copy(folder = a.folder.copy(lastActiveKey = "plugin:gone"))
        assertEquals("plugin:a1", homeEntrySelectedPage(stale, null)?.key)
        val never = a.copy(folder = a.folder.copy(lastActiveKey = null))
        assertEquals("plugin:a1", homeEntrySelectedPage(never, null)?.key)
        // Standalone source always renders itself.
        val s = entries[2] as HomeTopEntry.Source
        assertEquals("plugin:s1", homeEntrySelectedPage(s, "plugin:a2")?.key)
    }

    // Near-top residual (boss 2026-12-29 A2511754): only resting positions at
    // the very top count; a real remembered position deeper down never snaps.
    @Test
    fun nearTopResidualOnlyMatchesTopRestingPositions() {
        assertTrue(homeNearTopResidual(0, 1, 48))
        assertFalse(homeNearTopResidual(0, 0, 48))
        assertTrue(homeNearTopResidual(1, 0, 48))
        assertTrue(homeNearTopResidual(1, 48, 48))
        assertFalse(homeNearTopResidual(1, 49, 48))
        assertFalse(homeNearTopResidual(1, 0, -1))
        assertFalse(homeNearTopResidual(2, 0, 48))
    }

    // First-frame header (boss 2026-12-29 A2520739): at the exact top the
    // list may report the hero as first visible (item 1 / offset 0, below
    // the 0dp-when-warm spacer). That renders at the very top and must not
    // count as scrolled, or the pinned light band covers the poster until
    // a light slide. Any real offset into the hero, or a deeper item,
    // still pins the header.
    @Test
    fun listScrolledPastTopTreatsExactTopHeroAsNotScrolled() {
        assertFalse(homeListScrolledPastTop(0, 0))
        assertFalse(homeListScrolledPastTop(1, 0))
        assertFalse(homeListScrolledPastTop(1, 12))
        assertTrue(homeListScrolledPastTop(0, 13))
        assertTrue(homeListScrolledPastTop(1, 13))
        assertTrue(homeListScrolledPastTop(2, 0))
        assertTrue(homeListScrolledPastTop(5, 0))
    }

    @Test
    fun normalizedRestoreCollapsesResidualToTrueTop() {
        assertEquals(0 to 0, homeNormalizedRestoreIndex(0, 1, 48))
        assertEquals(0 to 0, homeNormalizedRestoreIndex(1, 48, 48))
        assertEquals(0 to 0, homeNormalizedRestoreIndex(1, 0, 48))
        assertEquals(1 to 49, homeNormalizedRestoreIndex(1, 49, 48))
        assertEquals(2 to 0, homeNormalizedRestoreIndex(2, 0, 48))
        assertEquals(0 to 0, homeNormalizedRestoreIndex(0, 0, 48))
        // Grid mode: only item 0 with an offset collapses.
        assertEquals(0 to 0, homeNormalizedRestoreIndex(0, 12, -1))
        assertEquals(1 to 0, homeNormalizedRestoreIndex(1, 0, -1))
    }
}
