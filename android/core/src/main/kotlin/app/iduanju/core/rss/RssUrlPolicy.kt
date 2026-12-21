package app.iduanju.core.rss

import java.net.URI
import java.util.Locale

/** URL syntax boundary for RSS records and links; intentionally does not filter hosts or IP ranges. */
object RssUrlPolicy {
    fun isSafeHttpUrl(raw: String): Boolean = runCatching {
        val uri = URI(raw.trim())
        val scheme = uri.scheme?.lowercase(Locale.ROOT)
        if (scheme != "http" && scheme != "https") return@runCatching false
        if (uri.rawUserInfo != null || uri.host.isNullOrBlank()) return@runCatching false
        val expectedPort = if (scheme == "http") 80 else 443
        uri.port == -1 || uri.port == expectedPort
    }.getOrDefault(false)
}
