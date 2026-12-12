package app.iduanju.plugin

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test

class PluginEgressAddressTest {
    @Test fun imageUrlValidationAllowsArbitraryHostsAndIpLiterals() {
        for (raw in listOf(
            "https://unlisted.example/image.jpg",
            "http://192.168.1.4/image.jpg",
            "https://[::1]:8443/image.jpg",
        )) {
            val url = raw.toHttpUrl()
            validatePluginImageUrl(url)
            assertEquals(raw, url.toString())
        }
    }

    @Test fun imageUrlStillRequiresHttpSchemeAndRejectsUrlCredentials() {
        assertNull("non-HTTP(S) URL cannot be represented as an HttpUrl", "ftp://images.example/image.jpg".toHttpUrlOrNull())
        for (raw in listOf("https://user:secret@images.example/image.jpg")) {
            try {
                validatePluginImageUrl(raw.toHttpUrl())
                fail("image URL constraints must remain enforced: $raw")
            } catch (_: IllegalStateException) {
                // Expected; destination host, IP class and port are not the rejection reason.
            }
        }
    }

}
