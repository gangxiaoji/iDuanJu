package app.iduanju.core.plugin

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class PluginManualCookieImporterTest {
    private val manifestJson = """{
        "schema":1,"id":"com.example.manualcookies","name":"ManualCookieTest","version":"1.0.0",
        "author":{"name":"test"},"type":"shortdrama","adult":false,"minAppVersion":"1.0",
        "entry":"main.js","loginUrl":"https://auth.example.com/login",
        "permissions":{"http":["auth.example.com","api.example.com","other.example.com"],"login":true,
          "cookieShare":[{"from":"auth.example.com","to":["api.example.com"],"names":["sessionid"]}]},
        "capabilities":["home","detail","play"]
    }"""

    private fun host(manifestJson: String = this.manifestJson): PluginHost = PluginHost(
        PluginManifest.decode(manifestJson),
        Files.createTempDirectory("manual-cookie-test").toFile(),
    )

    @Test fun textImportWritesOnlyToLoginOriginAndSharesOnlyDeclaredNameAndTarget() {
        val manifest = PluginManifest.decode(manifestJson)
        val host = host()

        assertEquals(2, PluginManualCookieImporter.import(host, manifest, "sessionid=S1; private_only=P1"))

        assertEquals(
            mapOf("sessionid" to "S1", "private_only" to "P1"),
            host.cookiesForUrl("https://auth.example.com/").associate { it.name to it.value },
        )
        assertEquals(
            "only the exact declared cookie name may reach the exact declared HTTPS target",
            mapOf("sessionid" to "S1"),
            host.cookiesForUrl("https://api.example.com/").associate { it.name to it.value },
        )
        assertTrue("another permissions.http host must not receive the import", host.cookiesForUrl("https://other.example.com/").isEmpty())
        assertTrue("cookieShare does not forward to HTTP", host.cookiesForUrl("http://api.example.com/").isEmpty())
    }

    @Test fun jsonImportKeepsCookieAttributesAndRejectsUnrelatedDomainAndUnlistedShare() {
        val manifest = PluginManifest.decode(manifestJson)
        val host = host()
        val expiry = System.currentTimeMillis() + 60_000L
        val cookies = JSONArray()
            .put(JSONObject()
                .put("name", "sessionid").put("value", "S2").put("domain", ".auth.example.com")
                .put("path", "/secure").put("expiresMs", expiry).put("secure", true)
                .put("httpOnly", true).put("hostOnly", true))
            .put(JSONObject()
                .put("name", "private_only").put("value", "P2").put("domain", "auth.example.com")
                .put("path", "/secure").put("expiresMs", expiry).put("hostOnly", true))
            .put(JSONObject()
                .put("name", "domain_cookie").put("value", "D2").put("domain", "auth.example.com")
                .put("path", "/secure").put("expiresMs", expiry).put("hostOnly", false))
            .put(JSONObject()
                .put("name", "injected").put("value", "BAD").put("domain", "evil.example.net")
                .put("path", "/").put("expiresMs", expiry))

        assertEquals(3, PluginManualCookieImporter.import(host, manifest, cookies.toString()))

        val loginCookies = host.cookiesForUrl("https://auth.example.com/secure/page").associateBy { it.name }
        assertEquals(setOf("sessionid", "private_only", "domain_cookie"), loginCookies.keys)
        assertEquals("S2", loginCookies.getValue("sessionid").value)
        assertTrue(loginCookies.getValue("sessionid").hostOnly)
        assertTrue(loginCookies.getValue("sessionid").secure)
        assertTrue(loginCookies.getValue("sessionid").httpOnly)
        assertEquals("/secure", loginCookies.getValue("sessionid").path)
        assertEquals(expiry, loginCookies.getValue("sessionid").expiresAt)
        assertFalse("the domain-cookie flag must remain non-host-only", loginCookies.getValue("domain_cookie").hostOnly)
        assertFalse(loginCookies.containsKey("injected"))

        assertEquals(
            "an unlisted cookie name must not be shared to the listed target",
            mapOf("sessionid" to "S2"),
            host.cookiesForUrl("https://api.example.com/secure/page").associate { it.name to it.value },
        )
        assertTrue("another declared HTTP host must not receive the JSON import", host.cookiesForUrl("https://other.example.com/secure/page").isEmpty())
    }

    @Test fun unrelatedJsonDomainIsRejectedAndMissingLoginUrlFailsSafely() {
        val manifest = PluginManifest.decode(manifestJson)
        val host = host()
        val unrelated = JSONArray().put(JSONObject()
            .put("name", "sessionid").put("value", "BAD").put("domain", "evil.example.net")
            .put("path", "/").put("expiresMs", System.currentTimeMillis() + 60_000L))

        assertEquals(0, PluginManualCookieImporter.import(host, manifest, unrelated.toString()))
        assertTrue(host.cookiesForUrl("https://auth.example.com/").isEmpty())
        assertTrue(host.cookiesForUrl("https://evil.example.net/").isEmpty())

        val noLoginUrl = PluginManifest.decode(manifestJson.replace("\"loginUrl\":\"https://auth.example.com/login\",", ""))
        try {
            PluginManualCookieImporter.import(host, noLoginUrl, "sessionid=SHOULD_NOT_STORE")
            throw AssertionError("manual imports without an HTTPS loginUrl must fail")
        } catch (e: PluginException) {
            assertEquals("E_LOGIN_REQUIRED", e.code)
            assertTrue(e.message.orEmpty().contains("HTTPS loginUrl"))
        }
        assertTrue(host.cookiesForUrl("https://auth.example.com/").isEmpty())
    }

    @Test fun loginUrlMustUseCredentialFreeHttps443() {
        val host = host()
        val invalidUrls = listOf(
            "https://auth.example.com:8443/login",
            "https://user:pass@auth.example.com/login",
            "http://auth.example.com/login",
        )
        for (url in invalidUrls) {
            val manifest = PluginManifest.decode(manifestJson.replace("https://auth.example.com/login", url))
            assertTrue("manifest should flag invalid loginUrl: $url", manifest.problems().any { it.contains("loginUrl") })
            val error = runCatching {
                PluginManualCookieImporter.import(host, manifest, "sessionid=SHOULD_NOT_STORE")
            }.exceptionOrNull() as? PluginException
            assertEquals("invalid loginUrl must fail manual import: $url", "E_LOGIN_REQUIRED", error?.code)
        }
        assertTrue(host.cookiesForUrl("https://auth.example.com/").isEmpty())
    }
}
