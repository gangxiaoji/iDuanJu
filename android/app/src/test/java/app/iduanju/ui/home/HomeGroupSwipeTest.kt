package app.iduanju.ui.home

import app.iduanju.core.cms.MacCMS
import app.iduanju.core.plugin.PluginVideo
import app.iduanju.data.HomeFolder
import app.iduanju.data.HomeFolderPlaybackOrigin
import app.iduanju.data.WatchProgress
import app.iduanju.data.withHomeFolderOrigin
import org.junit.Assert.assertEquals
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

    // Boss 2026-12-29: switching GROUP must land at the page top (poster
    // visible), not at the category row its rememberSaveable scroll state
    // restores. Reset only when the settle lands on a different top entry.
    @Test
    fun topResetCrossGroupSwipeTargetsRememberedLandingNotTransientEdge() {
        val (pages, entries) = fixture()
        // From A remembered a2 (1) settling on B edge b1 (3): reset the
        // redirect landing b2 (4), never the transient edge page.
        assertEquals(4, homeTopResetTargetIndex(pages, entries, fromIndex = 1, toIndex = 3))
        // Mirror: from B remembered b2 (4) settling on A edge a3 (2) -> a2 (1).
        assertEquals(1, homeTopResetTargetIndex(pages, entries, fromIndex = 4, toIndex = 2))
        // Same-group swipe steps to the adjacent group: reset that landing.
        assertEquals(4, homeTopResetTargetIndex(pages, entries, fromIndex = 1, toIndex = 2))
        assertEquals(1, homeTopResetTargetIndex(pages, entries, fromIndex = 4, toIndex = 3))
    }

    @Test
    fun topResetCrossGroupLandingExactlyOnRememberedSourceResetsIt() {
        val (pages, entries) = fixture()
        assertEquals(4, homeTopResetTargetIndex(pages, entries, fromIndex = 1, toIndex = 4))
        assertEquals(1, homeTopResetTargetIndex(pages, entries, fromIndex = 4, toIndex = 1))
        // Folder -> standalone entry also resets the standalone landing page.
        assertEquals(5, homeTopResetTargetIndex(pages, entries, fromIndex = 4, toIndex = 5))
        // Standalone -> folder edge redirects to remembered source; reset it.
        assertEquals(4, homeTopResetTargetIndex(pages, entries, fromIndex = 5, toIndex = 3))
    }

    @Test
    fun topResetExplicitJumpResetsOnlyAcrossEntries() {
        val (pages, entries) = fixture()
        // Selector jump across groups: reset the picked page.
        assertEquals(4, homeTopResetTargetIndex(pages, entries, fromIndex = 1, toIndex = 4, pendingExplicitJumpPage = 4))
        // Selector jump to another plugin inside the same folder: keep its
        // remembered scroll (no reset).
        assertNull(homeTopResetTargetIndex(pages, entries, fromIndex = 0, toIndex = 2, pendingExplicitJumpPage = 2))
        // Re-picking the current page: no reset.
        assertNull(homeTopResetTargetIndex(pages, entries, fromIndex = 1, toIndex = 1, pendingExplicitJumpPage = 1))
    }

    @Test
    fun topResetBounceBackAndInvalidSettlesKeepScroll() {
        val (pages, entries) = fixture()
        // Edge bounce returns to the start page: keep position.
        assertNull(homeTopResetTargetIndex(pages, entries, fromIndex = 2, toIndex = 1))
        // A settle one page right inside a folder still steps to the next
        // GROUP (T439 ruling), so it resets that group's landing page.
        assertEquals(4, homeTopResetTargetIndex(pages, entries, fromIndex = 0, toIndex = 1))
        // Cancelled swipe settles back on the start page.
        assertNull(homeTopResetTargetIndex(pages, entries, fromIndex = 1, toIndex = 1))
        // Out-of-range / negative indices never reset.
        assertNull(homeTopResetTargetIndex(pages, entries, fromIndex = -1, toIndex = 3))
        assertNull(homeTopResetTargetIndex(pages, entries, fromIndex = 1, toIndex = 99))
        assertNull(homeTopResetTargetIndex(emptyList(), entries, fromIndex = 0, toIndex = 0))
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
}
