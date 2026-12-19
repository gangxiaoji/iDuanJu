package app.iduanju.plugin

/** Cookie headers captured from WebView, kept associated with the URL that produced each header. */
internal data class VerifiedCookieSnapshot(
    val challengeCookies: String,
    val bySourceUrl: Map<String, String>,
)

internal object VerifiedCookieSources {
    fun collect(
        challengeUrl: String,
        currentUrl: String?,
        extraCookieUrls: List<String>,
        getCookie: (String) -> String?,
    ): VerifiedCookieSnapshot {
        val perUrl = LinkedHashMap<String, String>()
        val seen = HashSet<String>()

        fun collectOne(url: String?) {
            if (url.isNullOrBlank() || !seen.add(url)) return
            val raw = runCatching { getCookie(url) }.getOrNull().orEmpty()
            if (raw.isNotBlank()) perUrl[url] = raw
        }

        collectOne(challengeUrl)
        collectOne(currentUrl)
        extraCookieUrls.forEach(::collectOne)
        return VerifiedCookieSnapshot(
            challengeCookies = perUrl[challengeUrl].orEmpty(),
            bySourceUrl = perUrl,
        )
    }

    /** Import each header only against its original URL; callers retain their own URL authorization check. */
    fun importAllowedCookies(
        bySourceUrl: Map<String, String>,
        isAllowed: (String) -> Boolean,
        importCookies: (url: String, rawCookies: String) -> Unit,
    ) {
        for ((url, raw) in bySourceUrl) {
            if (raw.isNotBlank() && isAllowed(url)) importCookies(url, raw)
        }
    }
}
