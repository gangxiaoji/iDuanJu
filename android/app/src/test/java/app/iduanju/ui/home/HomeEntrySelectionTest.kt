package app.iduanju.ui.home

import app.iduanju.data.HomeFolder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Return-home source selection (boss 2026-12-30, C100553-T838.M1): pick the
 * 3rd plugin in a group, open it (detail/download/player), come back to the
 * outermost home — home must stay on the last picked plugin, not fall back
 * to the group's 1st. HomeScreen is disposed while away, so the recreated
 * screen seeds its session selections from persisted keys only.
 */
class HomeEntrySelectionTest {
    private fun page(key: String) = HomePageRef(key, key, Any(), HomePageKind.PLUGIN)

    private fun folderEntry(id: String, lastActiveKey: String?, vararg keys: String): HomeTopEntry.Folder =
        HomeTopEntry.Folder(
            HomeFolder(
                id = id,
                name = id,
                sourceKeys = keys.toList(),
                lastActiveKey = lastActiveKey,
                confirmedSourceKeys = keys.toList(),
            ),
            keys.map(::page),
        )

    @Test
    fun recreatedHomeStaysOnLastPickedPluginInGroup() {
        // Picked a3 last (folder memory), global key still at pre-pick a1.
        val g = folderEntry("folder-g", "plugin:a3", "plugin:a1", "plugin:a2", "plugin:a3")
        val seeds = homeEntrySeedSelections(listOf(g), "plugin:a1")
        assertEquals("plugin:a3", seeds[g.token])
        assertEquals("plugin:a3", homeEntrySelectedPage(g, seeds[g.token])?.key)
    }

    @Test
    fun everyFolderSeedsFromItsOwnLastActiveKey() {
        val a = folderEntry("folder-a", "plugin:a2", "plugin:a1", "plugin:a2")
        val b = folderEntry("folder-b", "plugin:b1", "plugin:b1", "plugin:b2")
        val seeds = homeEntrySeedSelections(listOf(a, b), "plugin:b2")
        assertEquals("plugin:a2", seeds[a.token])
        assertEquals("plugin:b1", seeds[b.token])
    }

    @Test
    fun lastHomeKeyFillsFolderWhoseRememberedSourceIsMissingOrGone() {
        val gone = folderEntry("folder-a", "plugin:gone", "plugin:a1", "plugin:a2")
        assertEquals("plugin:a2", homeEntrySeedSelections(listOf(gone), "plugin:a2")[gone.token])
        val never = folderEntry("folder-b", null, "plugin:b1", "plugin:b2")
        assertEquals("plugin:b1", homeEntrySeedSelections(listOf(never), "plugin:b1")[never.token])
    }

    @Test
    fun standaloneSourcesAndUnseededFoldersStayOutOfSeeds() {
        val s = HomeTopEntry.Source(page("plugin:s1"))
        val g = folderEntry("folder-g", null, "plugin:a1", "plugin:a2")
        val seeds = homeEntrySeedSelections(listOf(s, g), null)
        assertTrue(seeds.isEmpty())
        // No seed: the entry renders its first member, as before.
        assertEquals("plugin:a1", homeEntrySelectedPage(g, seeds[g.token])?.key)
        // A blank global key never seeds anything either.
        assertTrue(homeEntrySeedSelections(listOf(g), "  ").isEmpty())
    }
}
