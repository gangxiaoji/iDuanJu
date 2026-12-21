package app.iduanju.core.rss

import app.iduanju.core.util.Base64Codec

object RssIds {
    fun feed(url: String): String = "rss:" + Base64Codec.encodeUrlNoPadding(url.trim().toByteArray())

    fun localArticle(feedId: String, id: String): String =
        "$feedId:" + Base64Codec.encodeUrlNoPadding(id.toByteArray())

    fun pluginFeed(pluginId: String, id: String): String =
        "plugin:$pluginId:" + Base64Codec.encodeUrlNoPadding(id.toByteArray())

    fun pluginArticle(pluginId: String, feedId: String, id: String): String =
        "plugin:$pluginId:article:" + Base64Codec.encodeUrlNoPadding(feedId.toByteArray()) + ":" +
            Base64Codec.encodeUrlNoPadding(id.toByteArray())

    fun decodePluginArticleId(pluginId: String, feedId: String, value: String): String? {
        val prefix = "plugin:$pluginId:article:" + Base64Codec.encodeUrlNoPadding(feedId.toByteArray()) + ":"
        if (!value.startsWith(prefix)) return null
        val encodedId = value.removePrefix(prefix)
        if (encodedId.isEmpty() || ':' in encodedId) return null
        return runCatching { String(Base64Codec.decode(encodedId), Charsets.UTF_8) }
            .getOrNull()?.takeIf { it.isNotEmpty() }
    }

    fun decodePluginId(pluginId: String, value: String): String? {
        val prefix = "plugin:$pluginId:"
        if (!value.startsWith(prefix)) return null
        return runCatching { String(Base64Codec.decode(value.removePrefix(prefix))) }.getOrNull()
    }
}
