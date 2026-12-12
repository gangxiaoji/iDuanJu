package app.iduanju.music

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicOutboundAddressTest {
    @Test fun allowsHostAndIpDestinationClassesButRequiresHttpUrlStructure() {
        val allowed = listOf(
            "https://example.invalid/audio.mp3",
            "http://localhost:8080/plugin.js",
            "http://127.0.0.1:8000/plugin.js",
            "http://10.1.2.3/source.js",
            "https://172.16.0.1/source.js",
            "https://192.168.1.5:9443/source.js",
            "http://169.254.1.2/source.js",
            "http://[::1]:8080/source.js",
            "https://[2001:db8::1]:8443/source.js",
            "https://user:pass@192.168.1.5:9443/source.js?token=kept",
        )
        allowed.forEach { assertTrue("should allow $it", LXMusicRuntime.isHttpUrlWithHost(it)) }

        assertFalse(LXMusicRuntime.isHttpUrlWithHost("file:///etc/passwd"))
        assertFalse(LXMusicRuntime.isHttpUrlWithHost("ftp://example.invalid/source.js"))
        assertFalse(LXMusicRuntime.isHttpUrlWithHost("https:///source.js"))
        assertFalse(LXMusicRuntime.isHttpUrlWithHost("https://"))
    }

    @Test fun loginWebViewKeepsPathAndProtocolProtectionsButDoesNotBlockDestinationHosts() {
        for (url in listOf(
            "https://apps.apple.com/app/example",
            "https://a.app.qq.com/o/simple.jsp?pkgname=example",
            "https://durl.kugou.com/redirect?target=login",
            "https://127.0.0.1/login",
            "https://nas.local/login",
        )) {
            assertFalse("destination host/IP must not be a block reason: $url", MusicWebLoginGuard.shouldBlock(url))
        }
        for (url in listOf(
            "https://cdn.example/openapp/login",
            "https://cdn.example/download/app",
            "https://cdn.example/client/download?token=kept",
            "ftp://cdn.example/login",
        )) {
            assertTrue("non-address login protection remains: $url", MusicWebLoginGuard.shouldBlock(url))
        }
        assertFalse(MusicWebLoginGuard.shouldBlock("javascript:document.title"))
    }
}
