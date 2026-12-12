package app.iduanju.novel

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackstageWebViewAddressTest {
    @Test fun allowsAnyDestinationAddressWhileKeepingHttpStructureAndCredentialChecks() {
        for (url in listOf(
            "http://127.0.0.1/",
            "http://192.168.1.5:8080/page",
            "https://[fd00::9]/page",
            "https://printer.local/page",
            "https://unresolved.example.invalid/page",
        )) {
            assertTrue("destination address class is not a rejection reason: $url", isAllowedBackstageUrl(url))
        }
        assertFalse(isAllowedBackstageUrl("ftp://example.invalid/page"))
        assertFalse(isAllowedBackstageUrl("https://user:pass@example.invalid/page"))
        assertFalse(isAllowedBackstageUrl("https:///page"))
    }
}
