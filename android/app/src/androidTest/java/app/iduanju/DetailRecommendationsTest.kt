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
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.atomic.AtomicReference

class DetailRecommendationsTest {
    @get:Rule val ui = createComposeRule()

    @Test fun recommendationsAreShownSeparatelyAndOpenTheSelectedVideo() {
        val currentId = "plugin:com.cue.bilibili:current"
        val firstId = "plugin:com.cue.bilibili:related-1"
        val openedId = AtomicReference<String>()
        val items = listOf(
            HGSeries(seriesId = currentId, title = "当前视频"),
            HGSeries(seriesId = firstId, title = "相关推荐甲", subtitle = "2:05", author = "推荐作者", playCount = 23_456L),
            HGSeries(seriesId = firstId, title = "重复推荐"),
            HGSeries(seriesId = "plugin:com.cue.bilibili:blank", title = ""),
        )

        ui.setContent {
            IdjTheme {
                RecommendationsShelf(items, currentId, onOpen = { openedId.set(it) })
            }
        }

        ui.onNodeWithText("相关推荐").assertIsDisplayed()
        ui.onNodeWithText("1 个视频").assertIsDisplayed()
        assertEquals(0, ui.onAllNodesWithText("当前视频").fetchSemanticsNodes().size)
        assertEquals(0, ui.onAllNodesWithText("重复推荐").fetchSemanticsNodes().size)
        ui.onNodeWithText("相关推荐甲").assertIsDisplayed()
        ui.onNodeWithTag("detail.recommendation.$firstId").performClick()
        assertEquals(firstId, openedId.get())
    }
}
