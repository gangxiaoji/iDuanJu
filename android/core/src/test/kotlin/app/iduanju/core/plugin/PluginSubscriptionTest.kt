package app.iduanju.core.plugin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginSubscriptionTest {
    private val url = "https://feed.example.com/subscription.json"

    @Test fun failedRefreshKeepsLastGoodPluginAndCmsDirectory() {
        val previous = PluginSubscription.apply(
            """{"name":"old feed","plugins":[{"id":"com.example.old","name":"old plugin","manifest":"old.idjplugin","version":"1.2"}],"cms":[{"name":"old cms","api":"https://old.example.com/api"}]}""",
            url,
            now = 123456L,
        )

        val result = PluginSubscription.refreshPreservingLastGood(previous) {
            throw PluginException("E_PERMISSION", "下载第一跳 DNS 被拦截")
        }

        assertEquals(previous.url, result.url)
        assertEquals(previous.name, result.name)
        assertEquals(previous.plugins, result.plugins)
        assertEquals(previous.cms, result.cms)
        assertEquals(previous.fetchedAt, result.fetchedAt)
        assertNotNull(result.error)
        assertTrue(result.error.orEmpty().contains("插件访问被拦截"))
        assertTrue(result.error.orEmpty().contains("下载第一跳 DNS 被拦截"))
    }

    @Test fun successfulRefreshReplacesDirectoryAndClearsPreviousError() {
        val previous = PluginSubscription.apply(
            """{"name":"old feed","plugins":[{"id":"com.example.old","manifest":"old.idjplugin"}]}""",
            url,
            now = 123456L,
        ).copy(error = "previous refresh error")

        val result = PluginSubscription.refreshPreservingLastGood(previous) {
            """{"name":"new feed","plugins":[{"id":"com.example.new","manifest":"new.idjplugin"}]}"""
        }

        assertEquals("new feed", result.name)
        assertEquals(listOf("com.example.new"), result.plugins.map { it.id })
        assertEquals(0, result.cms.size)
        assertNull(result.error)
    }
}
