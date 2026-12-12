package app.iduanju.core.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NetGuardTest {
    @Test fun addressClassifierRemainsAvailableForInboundBridgeAndRouteSelection() {
        listOf(
            "0.1.2.3", "10.1.2.3", "127.0.0.1", "169.254.1.1", "172.16.0.1", "192.168.1.1",
            "100.64.0.1", "224.0.0.1", "::", "::1", "fc00::1", "fd00::1", "fe80::1", "ff02::1",
        ).forEach { assertTrue("private/special address classifier: $it", NetGuard.isBlockedIP(it)) }

        listOf(
            "8.8.8.8", "198.18.3.175", "198.19.255.254", "192.0.2.1", "198.51.100.1",
            "203.0.113.1", "240.0.0.1", "2001:db8::1", "2606:4700:4700::1111",
            "64:ff9b::c0a8:101",
        ).forEach { assertFalse("address remains available for route classification: $it", NetGuard.isBlockedIP(it)) }
    }

    @Test fun identifiesAddressLiteralsWithoutApplyingAnEgressPolicy() {
        listOf("127.0.0.1", "192.168.1.4", "[::1]", "2001:db8::1").forEach {
            assertTrue(NetGuard.isIPLiteral(it))
        }
        listOf("example.invalid", "nas.local").forEach {
            assertFalse(NetGuard.isIPLiteral(it))
        }
    }
}
