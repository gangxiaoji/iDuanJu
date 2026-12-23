package app.iduanju.ui.home

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeSearchPlaceholderTest {

    @Test
    fun currentPluginSourceWinsOverFolderWithoutCount() {
        assertEquals(
            "在「wabi红果」中搜索",
            homeSearchEntryPlaceholder(
                "plugin:com.gangxiaoji.wabihongguo", "wabi红果", "短剧",
            ),
        )
    }

    @Test
    fun currentCmsSourceWinsOverFolderWithoutCount() {
        assertEquals(
            "在「采集站一」中搜索",
            homeSearchEntryPlaceholder("cms:site1", "采集站一", "短剧"),
        )
    }

    @Test
    fun folderUsedWhenCurrentIsBuiltinOrMissing() {
        assertEquals(
            "在「短剧」中搜索",
            homeSearchEntryPlaceholder("hongguo", "红果", "短剧"),
        )
        assertEquals(
            "在「短剧」中搜索",
            homeSearchEntryPlaceholder(null, null, "短剧"),
        )
    }

    @Test
    fun searchableSourceWithBlankLabelFallsBackToFolder() {
        assertEquals(
            "在「短剧」中搜索",
            homeSearchEntryPlaceholder("plugin:x", "", "短剧"),
        )
    }

    @Test
    fun genericFallbackWithoutSourceOrFolder() {
        assertEquals(
            "搜索你想看的作品",
            homeSearchEntryPlaceholder("hongguo", "红果", null),
        )
        assertEquals(
            "搜索你想看的作品",
            homeSearchEntryPlaceholder(null, null, null),
        )
        assertEquals(
            "搜索你想看的作品",
            homeSearchEntryPlaceholder(null, " ", " "),
        )
    }
}
