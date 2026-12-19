package app.iduanju.plugin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class VerifiedCookieSourcesTest {
    @Test
    fun `cookies stay associated with their source url across hosts`() {
        val challengeUrl = "https://cdn.example/verify"
        val authUrl = "https://auth.example/login"
        val probeUrl = "https://auth.example/"
        val unauthorizedUrl = "https://tracker.example/"
        val webCookies = mapOf(
            challengeUrl to "cf_clearance=cdn-token",
            authUrl to "session=auth-token",
            probeUrl to "session=auth-token; preferred=yes",
            unauthorizedUrl to "track=should-not-import",
        )

        val snapshot = VerifiedCookieSources.collect(
            challengeUrl = challengeUrl,
            currentUrl = authUrl,
            extraCookieUrls = listOf(probeUrl, unauthorizedUrl),
            getCookie = { webCookies[it] },
        )

        assertEquals("cf_clearance=cdn-token", snapshot.challengeCookies)
        assertEquals("session=auth-token", snapshot.bySourceUrl[authUrl])
        assertEquals("session=auth-token; preferred=yes", snapshot.bySourceUrl[probeUrl])

        val imported = linkedMapOf<String, String>()
        VerifiedCookieSources.importAllowedCookies(
            bySourceUrl = snapshot.bySourceUrl,
            isAllowed = { it.startsWith("https://cdn.example/") || it.startsWith("https://auth.example/") },
        ) { sourceUrl, raw -> imported[sourceUrl] = raw }

        assertEquals("cf_clearance=cdn-token", imported[challengeUrl])
        assertEquals("session=auth-token", imported[authUrl])
        assertEquals("session=auth-token; preferred=yes", imported[probeUrl])
        assertFalse(imported.containsKey(unauthorizedUrl))
        assertFalse(imported.getValue(challengeUrl).contains("session="))
    }

    @Test
    fun `challenge cookies remain empty when only a probe page has cookies`() {
        val challengeUrl = "https://cdn.example/verify"
        val probeUrl = "https://auth.example/"
        val snapshot = VerifiedCookieSources.collect(
            challengeUrl = challengeUrl,
            currentUrl = null,
            extraCookieUrls = listOf(probeUrl),
            getCookie = { if (it == probeUrl) "session=auth-token" else null },
        )

        assertEquals("", snapshot.challengeCookies)
        assertEquals(mapOf(probeUrl to "session=auth-token"), snapshot.bySourceUrl)
    }
}
