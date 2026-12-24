package app.iduanju.tool

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import app.iduanju.IdjApp
import app.iduanju.ui.theme.IdjTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Regression guard for the 1.0.76 report "我的 → 工具点一下就闪退":
 * the tools page must compose and stay alive with no tool plugin installed,
 * and also when the on-disk tools store state is unreadable.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = IdjApp::class, sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RecipeToolScreenEntryTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun toolsPageOpensWithNoToolPluginInstalled() {
        composeRule.setContent {
            IdjTheme {
                RecipeToolScreen(onBack = {})
            }
        }
        composeRule.onNodeWithText("工具").assertIsDisplayed()
        composeRule.onNodeWithText("没有已启用的工具插件", substring = true).assertExists()
    }

    @Test
    fun toolsPageOpensWhenStoredToolStateIsCorrupt() {
        val context: Context = IdjApp.instance
        context.getSharedPreferences("tools", Context.MODE_PRIVATE)
            .edit()
            .putString("state", "not-json{{{")
            .commit()
        composeRule.setContent {
            IdjTheme {
                RecipeToolScreen(onBack = {})
            }
        }
        composeRule.onNodeWithText("工具").assertIsDisplayed()
    }
}
