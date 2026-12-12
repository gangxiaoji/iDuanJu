package app.iduanju.core.util

import java.net.UnknownHostException
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NetGuardTest {
    @After fun resetGuardState() {
        NetGuard.resolverOverride = null
    }

    @Test fun ordinaryAddressBlocklistMatchesV1022() {
        listOf(
            "0.1.2.3", "10.1.2.3", "127.0.0.1", "169.254.1.1", "172.16.0.1", "192.168.1.1",
            "100.64.0.1", "224.0.0.1", "::", "::1", "fc00::1", "fd00::1", "fe80::1", "ff02::1",
        ).forEach { assertTrue("v1.0.22 guard blocks $it", NetGuard.isBlockedIP(it)) }

        listOf(
            "8.8.8.8", "198.18.3.175", "198.19.255.254", "192.0.2.1", "198.51.100.1",
            "203.0.113.1", "240.0.0.1", "2001:db8::1", "2606:4700:4700::1111",
            "64:ff9b::c0a8:101",
        ).forEach { assertFalse("v1.0.22 guard allows $it", NetGuard.isBlockedIP(it)) }
    }

    @Test fun ordinaryDnsSemanticsAllowFakeIpAndEmptyOrFailedDnsButBlockOldPrivateRanges() {
        NetGuard.resolverOverride = { host -> when (host) {
            "fake.example" -> listOf("198.18.3.175")
            "fake-public.example" -> listOf("198.18.3.175", "8.8.8.8")
            "fake-ula.example" -> listOf("198.18.3.175", "fc00::1")
            "private.example" -> listOf("192.168.1.20")
            "mixed-private.example" -> listOf("8.8.8.8", "10.0.0.5")
            "fake-private.example" -> listOf("198.18.3.175", "192.168.1.20")
            "empty.example" -> emptyList()
            // The production resolver converts lookup failures to an empty list before this test hook.
            "lookup-error.example" -> emptyList()
            else -> listOf("8.8.8.8")
        } }

        assertFalse(NetGuard.resolvesToBlocked("fake.example"))
        assertFalse(NetGuard.resolvesToBlocked("fake-public.example"))
        assertFalse("v1.0.22 allows the Fake-IP/ULA pair through its existing mixed-answer rule", NetGuard.resolvesToBlocked("fake-ula.example"))
        listOf("private.example", "mixed-private.example", "fake-private.example")
            .forEach { assertTrue("old private blocklist still rejects $it", NetGuard.resolvesToBlocked(it)) }
        assertFalse("empty DNS is not a newly added address block", NetGuard.resolvesToBlocked("empty.example"))
        assertFalse("DNS lookup failure is left to the request path", NetGuard.resolvesToBlocked("lookup-error.example"))
        assertTrue(NetGuard.resolvesToBlocked("localhost"))
    }

    @Test fun strictAddressRulesAreIsolatedToBilibiliDash() {
        assertTrue(BilibiliDashNetGuard.isBlockedIP("198.18.3.175"))
        assertTrue(BilibiliDashNetGuard.isBlockedIP("192.168.1.20"))
        assertFalse(NetGuard.isBlockedIP("198.18.3.175"))

        NetGuard.resolverOverride = { host -> when (host) {
            "dash-fake.example" -> listOf("198.18.3.175")
            "ordinary-fake.example" -> listOf("198.18.3.175")
            "dash-public.example" -> listOf("8.8.8.8")
            "dash-empty.example" -> emptyList()
            else -> throw UnknownHostException("resolver detail")
        } }
        assertTrue(BilibiliDashNetGuard.resolvesToBlocked("dash-fake.example"))
        assertFalse(BilibiliDashNetGuard.resolvesToBlocked("dash-public.example"))
        assertTrue(BilibiliDashNetGuard.resolvesToBlocked("dash-empty.example"))
        assertTrue(BilibiliDashNetGuard.resolvesToBlocked("dash-error.example"))
        assertFalse("the ordinary plugin flow keeps the v1.0.22 Fake-IP behavior", NetGuard.resolvesToBlocked("ordinary-fake.example"))
    }
}
