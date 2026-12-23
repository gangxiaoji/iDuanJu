package app.iduanju.ui.search

import org.junit.Assert.assertEquals
import org.junit.Test

class SearchScopeTest {

    private val sources = setOf("plugin:a", "plugin:b", "cms:c", "plugin:d")
    private val folders = listOf(
        "folder-1" to listOf("plugin:a", "plugin:b"),
        "folder-2" to listOf("cms:c"),
        "folder-3" to listOf("plugin:d", "plugin:a"),
    )

    @Test
    fun contextFolderComesFirstOthersKeepOrder() {
        assertEquals(
            listOf("folder-2", "folder-1", "folder-3"),
            searchFolderIdsContextFirst(folders, "cms:c"),
        )
    }

    @Test
    fun firstContainingFolderWinsWhenSourceInSeveralFolders() {
        // plugin:a is in folder-1 (first) and folder-3.
        assertEquals(
            listOf("folder-1", "folder-2", "folder-3"),
            searchFolderIdsContextFirst(folders, "plugin:a"),
        )
    }

    @Test
    fun noContextOrUnknownSourceKeepsFolderOrder() {
        assertEquals(listOf("folder-1", "folder-2", "folder-3"), searchFolderIdsContextFirst(folders, null))
        assertEquals(listOf("folder-1", "folder-2", "folder-3"), searchFolderIdsContextFirst(folders, "plugin:missing"))
    }

    @Test
    fun contextSourceResolutionPrefersExplicitThenJumpThenSelected() {
        assertEquals(
            "plugin:b",
            resolveSearchContextSource(listOf("plugin:b", "plugin:a", "cms:c"), sources),
        )
        assertEquals(
            "plugin:a",
            resolveSearchContextSource(listOf("", "plugin:a", "cms:c"), sources),
        )
        assertEquals(
            "cms:c",
            resolveSearchContextSource(listOf("plugin:missing", "", "cms:c"), sources),
        )
        assertEquals(null, resolveSearchContextSource(listOf("", "plugin:missing"), sources))
    }

    @Test
    fun defaultTokenSourceContextWinsOverFolder() {
        assertEquals(
            "cms:c",
            defaultSearchScopeToken("folder-2", "cms:c", sources, folders.map { it.first }.toSet()),
        )
        assertEquals(
            "folder:folder-2",
            defaultSearchScopeToken("folder-2", null, sources, folders.map { it.first }.toSet()),
        )
    }

    @Test
    fun defaultTokenSourceContextWhenNoFolder() {
        assertEquals(
            "cms:c",
            defaultSearchScopeToken(null, "cms:c", sources, folders.map { it.first }.toSet()),
        )
    }

    @Test
    fun defaultTokenGlobalWhenNoContextAndMultipleSources() {
        assertEquals(
            "__all__",
            defaultSearchScopeToken(null, null, sources, folders.map { it.first }.toSet()),
        )
        assertEquals(
            "__all__",
            defaultSearchScopeToken("folder:gone", "plugin:gone", sources, folders.map { it.first }.toSet()),
        )
    }

    @Test
    fun defaultTokenSingleSourceFallsBackToIt() {
        assertEquals(
            "plugin:a",
            defaultSearchScopeToken(null, null, setOf("plugin:a"), emptySet(), firstSourceId = "plugin:a"),
        )
        assertEquals("", defaultSearchScopeToken(null, null, emptySet(), emptySet()))
    }

    @Test
    fun placeholderSingleSourceShowsSourceNameWithoutCount() {
        assertEquals("搜索 wabi红果", searchPlaceholderText("plugin:a", "wabi红果"))
        assertEquals("搜索 多多红果", searchPlaceholderText("cms:c", "多多红果"))
    }

    @Test
    fun placeholderFolderShowsFolderLabelWithoutCount() {
        assertEquals("搜索 「短剧」组内", searchPlaceholderText("folder:folder-1", "「短剧」组内"))
    }

    @Test
    fun placeholderAllShowsAllWithoutCount() {
        assertEquals("搜索全站并发", searchPlaceholderText("__all__", "全站并发"))
        assertEquals("搜索全站并发", searchPlaceholderText("__all__", null))
    }

    @Test
    fun placeholderNoScopeFallsBackToGenericWithoutCount() {
        assertEquals("搜索", searchPlaceholderText("", null))
        assertEquals("搜索", searchPlaceholderText("", "片源"))
        assertEquals("搜索", searchPlaceholderText("plugin:gone", "片源"))
        assertEquals("搜索", searchPlaceholderText("folder:gone", null))
    }

    @Test
    fun placeholderForDefaultCurrentSourceShowsSourceNameNotFolderCount() {
        // 1.0.48 entry default: current source wins over its folder.
        val token = defaultSearchScopeToken(
            "folder-1", "plugin:a", sources, folders.map { it.first }.toSet(),
        )
        assertEquals("plugin:a", token)
        assertEquals("搜索 A源", searchPlaceholderText(token, "A源"))
    }
}
