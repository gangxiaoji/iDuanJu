package app.iduanju.ui.tool

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import app.iduanju.IdjApp
import app.iduanju.ui.theme.IdjTheme
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = IdjApp::class, sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ToolLibraryLoadingTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun skeletonOnlyWhileFirstLoadHasNoEntries() {
        assertTrue(toolLibraryShowSkeleton(loading = true, entryCount = 0))
        assertFalse(toolLibraryShowSkeleton(loading = false, entryCount = 0))
        assertFalse(toolLibraryShowSkeleton(loading = true, entryCount = 3))
        assertFalse(toolLibraryShowSkeleton(loading = false, entryCount = 3))
    }

    @Test
    fun firstOpenShowsSkeletonNotEmptyState() {
        composeRule.setContent {
            IdjTheme {
                ToolLibraryContent(
                    entries = emptyList(), favorites = emptySet(), recent = emptyList(),
                    history = emptyList(), onFavorite = {}, onOpen = {}, onMarket = {},
                    loading = true,
                )
            }
        }
        composeRule.onNodeWithTag("tool_loading").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("正在读取工具目录…").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("安装一个工具插件即可开始").assertDoesNotExist()
    }

    @Test
    fun loadedEmptyShowsEmptyState() {
        composeRule.setContent {
            IdjTheme {
                ToolLibraryContent(
                    entries = emptyList(), favorites = emptySet(), recent = emptyList(),
                    history = emptyList(), onFavorite = {}, onOpen = {}, onMarket = {},
                    loading = false,
                )
            }
        }
        composeRule.onNodeWithText("安装一个工具插件即可开始").assertIsDisplayed()
        composeRule.onNodeWithTag("tool_loading").assertDoesNotExist()
    }
}
