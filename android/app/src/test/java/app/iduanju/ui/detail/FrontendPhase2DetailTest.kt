package app.iduanju.ui.detail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Phase-2 detail header: structured stats use existing fields only, with ratingCount shown when provided. */
class FrontendPhase2DetailTest {

    @Test
    fun statItemsIncludeRatingCountHotAndFavoriteLabels() {
        assertEquals(
            listOf("评分" to "8.6 · 1.2 万", "热度" to "512 万", "收藏" to "1.2 万"),
            detailStatItems(rating = 8.6, ratingCount = "1.2万", hotText = "512万", favoriteCount = 12_000),
        )
    }

    @Test
    fun statItemsSkipEmptyFieldsAndRatingCountWhenAbsent() {
        assertTrue(detailStatItems(rating = 0.0, ratingCount = "", hotText = "", favoriteCount = 0).isEmpty())
        assertEquals(
            listOf("评分" to "9.0"),
            detailStatItems(rating = 9.0, ratingCount = "", hotText = "", favoriteCount = 0),
        )
        assertEquals(
            listOf("热度" to "9 万"),
            detailStatItems(rating = 0.0, ratingCount = "3万", hotText = "9万", favoriteCount = 0),
        )
    }
}
