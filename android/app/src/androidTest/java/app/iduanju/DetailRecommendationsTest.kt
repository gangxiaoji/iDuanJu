package app.iduanju

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.iduanju.core.hongguo.HGSeries
import app.iduanju.ui.detail.RecommendationsShelf
import app.iduanju.ui.theme.IdjTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.atomic.AtomicReference

class DetailRecommendationsTest {
    @get:Rule val ui = createComposeRule()

    @Test fun recommendationsAreShownSeparatelyAndOpenTheSelectedVideo() {
        val currentId = "plugin:com.cue.bilibili:current"
        val firstId = "plugin:com.cue.bilibili:related-1"
        val secondId = "plugin:com.cue.bilibili:related-2"
        val openedId = AtomicReference<String>()
        val items = listOf(
            HGSeries(seriesId = currentId, title = "当前视频"),
            HGSeries(seriesId = firstId, title = "相关推荐甲", subtitle = "2:05", author = "推荐作者", playCount = 23_456L),
            HGSeries(seriesId = secondId, title = "相关推荐乙", author = "另一位作者", playCount = 12_000L),
            HGSeries(seriesId = firstId, title = "重复推荐"),
            HGSeries(seriesId = "plugin:com.cue.bilibili:blank", title = ""),
        )

        ui.setContent {
            IdjTheme {
                RecommendationsShelf(items, currentId, onOpen = { openedId.set(it) })
            }
        }

        ui.onNodeWithText("相关推荐").assertIsDisplayed()
        ui.onNodeWithText("2 个视频").assertIsDisplayed()
        assertEquals(0, ui.onAllNodesWithText("当前视频").fetchSemanticsNodes().size)
        assertEquals(0, ui.onAllNodesWithText("重复推荐").fetchSemanticsNodes().size)
        ui.onNodeWithText("相关推荐甲").assertIsDisplayed()
        ui.onNodeWithText("相关推荐乙").assertIsDisplayed()
        ui.onNodeWithText("推荐作者").assertIsDisplayed()
        ui.onNodeWithText("2:05 · 2.3万 播放").assertIsDisplayed()
        ui.onNodeWithText("1.2万 播放").assertIsDisplayed()
        ui.onNodeWithTag("detail.recommendation.thumbnail.$firstId").assertIsDisplayed()

        val firstBounds = ui.onNodeWithTag("detail.recommendation.$firstId").fetchSemanticsNode().boundsInRoot
        val secondBounds = ui.onNodeWithTag("detail.recommendation.$secondId").fetchSemanticsNode().boundsInRoot
        val thumbnailBounds = ui.onNodeWithTag("detail.recommendation.thumbnail.$firstId").fetchSemanticsNode().boundsInRoot
        val titleBounds = ui.onNodeWithText("相关推荐甲", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertEquals(firstBounds.left, secondBounds.left, 0.1f)
        assertTrue("Recommendations should stack vertically", secondBounds.top >= firstBounds.bottom)
        assertEquals(firstBounds.left, thumbnailBounds.left, 0.1f)
        assertTrue("Thumbnail should use roughly 46% of the row width", thumbnailBounds.width / firstBounds.width in 0.42f..0.49f)
        assertEquals("Thumbnail aspect ratio should be 16:9", 16f / 9f, thumbnailBounds.width / thumbnailBounds.height, 0.03f)
        assertTrue("Thumbnail should sit to the left of its title", thumbnailBounds.right < titleBounds.left)

        ui.onNodeWithTag("detail.recommendation.$firstId").performClick()
        assertEquals(firstId, openedId.get())
    }
}
