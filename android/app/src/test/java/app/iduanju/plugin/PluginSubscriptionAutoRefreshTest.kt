package app.iduanju.plugin

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginSubscriptionAutoRefreshTest {
    private fun shouldRefresh(
        enabled: Boolean = true,
        hasSubscriptions: Boolean = true,
        nowMs: Long,
        lastRefreshMs: Long = 0L,
        inFlight: Boolean = false,
    ): Boolean = PluginStore.shouldAutoRefreshSubscriptions(
        enabled = enabled,
        hasSubscriptions = hasSubscriptions,
        nowMs = nowMs,
        lastRefreshMs = lastRefreshMs,
        inFlight = inFlight,
    )

    @Test
    fun `first run refreshes when enabled and subscriptions exist`() {
        assertTrue(shouldRefresh(nowMs = 1_000L))
    }

    @Test
    fun `six hour interval is enforced exactly`() {
        val last = 10_000L
        val interval = PluginStore.AUTO_REFRESH_SUBS_INTERVAL_MS
        assertFalse(shouldRefresh(nowMs = last + interval - 1L, lastRefreshMs = last))
        assertTrue(shouldRefresh(nowMs = last + interval, lastRefreshMs = last))
    }

    @Test
    fun `disabled empty or in-flight refresh is skipped`() {
        assertFalse(shouldRefresh(enabled = false, nowMs = 1_000L))
        assertFalse(shouldRefresh(hasSubscriptions = false, nowMs = 1_000L))
        assertFalse(shouldRefresh(inFlight = true, nowMs = 1_000L))
    }

    @Test
    fun `clock moving backwards does not bypass interval`() {
        assertFalse(shouldRefresh(nowMs = 9_000L, lastRefreshMs = 10_000L))
    }
}
