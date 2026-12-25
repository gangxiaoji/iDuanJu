package app.iduanju.ui.home

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Cold-start restore (boss 15:19): reopening the app must return to the
 * group/source last settled on, falling back to the first visible page when
 * the saved page is hidden, locked (incl. locked adult) or deleted. The
 * [pages] lists here simulate the already-filtered output of homePages(),
 * which excludes hidden-on-home sources and locked/locked-adult members.
 */
class HomeInitialPageTest {
    private fun page(key: String) = HomePageRef(key, key, Any(), HomePageKind.PLUGIN)

    private val pages = listOf(
        page("plugin:a1"), page("plugin:a2"), page("plugin:a3"),
        page("plugin:b1"), page("plugin:b2"), page("plugin:s1"),
    )

    @Test
    fun secondGroupSecondSourceRestoresItsIndex() {
        assertEquals(4, homeInitialPageIndex(pages, "plugin:b2"))
    }

    @Test
    fun firstGroupFirstSourceStaysAtZero() {
        assertEquals(0, homeInitialPageIndex(pages, "plugin:a1"))
    }

    @Test
    fun intraGroupSwitchRestoresSwitchedSource() {
        assertEquals(2, homeInitialPageIndex(pages, "plugin:a3"))
    }

    @Test
    fun missingOrBlankKeyFallsBackToFirstPage() {
        assertEquals(0, homeInitialPageIndex(pages, null))
        assertEquals(0, homeInitialPageIndex(pages, ""))
        assertEquals(0, homeInitialPageIndex(pages, "   "))
        assertEquals(0, homeInitialPageIndex(emptyList(), "plugin:b2"))
    }

    @Test
    fun hiddenDeletedOrLockedKeyAbsentFromPagesFallsBackToFirstVisible() {
        assertEquals(0, homeInitialPageIndex(pages, "plugin:b-gone"))
        assertEquals(0, homeInitialPageIndex(pages, "plugin:adult-hidden"))
        // Saved page was hidden/locked after exit: it is absent from the
        // filtered pages list, so restore lands on the first visible page
        // instead of resurrecting it.
        val withoutB2 = pages.filterNot { it.key == "plugin:b2" }
        assertEquals(0, homeInitialPageIndex(withoutB2, "plugin:b2"))
    }

    @Test
    fun unnormalizedRawIdStillMatchesPluginPage() {
        assertEquals(4, homeInitialPageIndex(pages, "b2"))
        assertEquals(4, homeInitialPageIndex(pages, "plugin:b2"))
    }
}
