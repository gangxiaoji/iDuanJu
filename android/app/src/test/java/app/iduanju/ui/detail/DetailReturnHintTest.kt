package app.iduanju.ui.detail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 海报版返回提示回归：全屏播放器内切季后，返回其下方详情条目要停在新季。
 * 提示按详情条目 id 一次性消费，错配即清，不能漏进别的详情条目。
 */
class DetailReturnHintTest {

    @Test
    fun takeReturnsPublishedTargetOnceForMatchingEntry() {
        DetailReturnHint.publish("entry-1", "plugin:p:season-8")
        assertEquals("plugin:p:season-8", DetailReturnHint.take("entry-1"))
        assertNull(DetailReturnHint.take("entry-1"))
    }

    @Test
    fun mismatchedEntryReturnsNullAndClearsHint() {
        DetailReturnHint.publish("entry-1", "plugin:p:season-8")
        assertNull(DetailReturnHint.take("entry-2"))
        // 错配已清掉：再按正确条目取也应为空，不残留误命中。
        assertNull(DetailReturnHint.take("entry-1"))
    }

    @Test
    fun takeWithoutPublishReturnsNull() {
        assertNull(DetailReturnHint.take("entry-1"))
    }

    @Test
    fun nullEntryIdDoesNotConsumeHint() {
        DetailReturnHint.publish("entry-1", "plugin:p:season-8")
        assertNull(DetailReturnHint.take(null))
        assertEquals("plugin:p:season-8", DetailReturnHint.take("entry-1"))
    }

    @Test
    fun latestPublishWinsBeforeTake() {
        DetailReturnHint.publish("entry-1", "plugin:p:season-5")
        DetailReturnHint.publish("entry-1", "plugin:p:season-8")
        assertEquals("plugin:p:season-8", DetailReturnHint.take("entry-1"))
        assertNull(DetailReturnHint.take("entry-1"))
    }
}
