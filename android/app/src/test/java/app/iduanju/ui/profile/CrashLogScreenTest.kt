package app.iduanju.ui.profile

import androidx.compose.ui.test.assertCountAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import app.iduanju.IdjApp
import app.iduanju.ui.theme.IdjTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.nio.file.Files

/**
 * Diagnostic viewer guard: the page must show the persisted crash/render files
 * (including the crashed app version) and must still open when they are absent.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = IdjApp::class, sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CrashLogScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    @After
    fun cleanUpLogFiles() {
        File(IdjApp.instance.filesDir, "last_crash.txt").delete()
        File(IdjApp.instance.filesDir, "last_render_fallback.txt").delete()
    }

    @Test
    fun crashLogScreenShowsPersistedCrashAndRenderLogs() {
        val filesDir = IdjApp.instance.filesDir
        File(filesDir, "last_crash.txt").writeText(
            "time=2026-12-24 19:40:57\n" +
                "thread=main\n" +
                "app=1.0.77-android (177)\n\n" +
                "seed-crash-marker\n" +
                "java.lang.IllegalStateException: seed crash\n",
        )
        File(filesDir, "last_render_fallback.txt").writeText(
            "time=2026-12-24 19:40:57\n" +
                "version=1.0.77-android (177)\n\n" +
                "seed-render-marker\n",
        )

        composeRule.setContent {
            IdjTheme {
                CrashLogScreen(onBack = {})
            }
        }

        waitForText("seed-crash-marker")
        composeRule.onNodeWithText("崩溃日志（诊断）").assertIsDisplayed()
        // The version line appears twice by design: highlighted above the body and inside the full body.
        composeRule.onAllNodesWithText("app=1.0.77-android (177)", substring = true).assertCountAtLeast(1)
        composeRule.onNodeWithText("seed-crash-marker", substring = true).assertExists()
        composeRule.onNodeWithText("seed-render-marker", substring = true).performScrollToNode()
        composeRule.onNodeWithText("seed-render-marker", substring = true).assertExists()
    }

    @Test
    fun crashLogScreenOpensWhenLogsAreMissing() {
        File(IdjApp.instance.filesDir, "last_crash.txt").delete()
        File(IdjApp.instance.filesDir, "last_render_fallback.txt").delete()

        composeRule.setContent {
            IdjTheme {
                CrashLogScreen(onBack = {})
            }
        }

        waitForText("没有找到 last_crash.txt")
        composeRule.onNodeWithText("崩溃日志（诊断）").assertIsDisplayed()
        composeRule.onNodeWithText("没有找到 last_crash.txt", substring = true).assertExists()
        composeRule.onNodeWithText("没有找到 last_render_fallback.txt", substring = true).assertExists()
    }

    @Test
    fun readStateKeepsMissingFilesNullAndFormatsPluginSummary() {
        val dir = Files.createTempDirectory("crash-log-test").toFile()
        try {
            val state = readCrashLogUiState(
                filesDir = dir,
                plugins = listOf(CrashLogPluginSummary("com.example.tool", "tool", true)),
            )

            assertNull(state.crashText)
            assertNull(state.renderText)
            assertNull(state.readError)
            assertEquals("com.example.tool · tool · 启用", state.plugins.single().text)
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun waitForText(text: String) {
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
        }
    }
}
