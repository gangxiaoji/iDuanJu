package app.iduanju.core.util

import java.net.InetAddress
import java.net.UnknownHostException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NetGuardTest {
    // Snapshot of every IPv4 and IPv6 row in the official IANA special-purpose registries used for this patch.
    // IPv4 multicast is also denied by policy, though it is not a special-purpose registry row.
    private val ianaIpv4 = listOf(
        "0.0.0.0/8", "0.0.0.0/32", "10.0.0.0/8", "100.64.0.0/10", "127.0.0.0/8",
        "169.254.0.0/16", "172.16.0.0/12", "192.0.0.0/24", "192.0.0.0/29", "192.0.0.8/32",
        "192.0.0.9/32", "192.0.0.10/32", "192.0.0.170/32", "192.0.0.171/32", "192.0.2.0/24",
        "192.31.196.0/24", "192.52.193.0/24", "192.88.99.0/24", "192.88.99.2/32", "192.168.0.0/16",
        "192.175.48.0/24", "198.18.0.0/15", "198.51.100.0/24", "203.0.113.0/24", "240.0.0.0/4",
        "255.255.255.255/32",
    )
    private val ianaIpv6 = listOf(
        "::1/128", "::/128", "::ffff:0:0/96", "64:ff9b::/96", "64:ff9b:1::/48", "100::/64",
        "100:0:0:1::/64", "2001::/23", "2001::/32", "2001:1::1/128", "2001:1::2/128",
        "2001:1::3/128", "2001:2::/48", "2001:3::/32", "2001:4:112::/48", "2001:10::/28",
        "2001:20::/28", "2001:30::/28", "2001:db8::/32", "2002::/16", "2620:4f:8000::/48",
        "3fff::/20", "5f00::/16", "fc00::/7", "fe80::/10",
    )

    @Test fun everyRegistryPrefixAndIPv4MulticastArePresentAndBlocked() {
        val expected = ianaIpv4 + "224.0.0.0/4"
        assertEquals(expected.toSet(), NetGuard.ipv4SpecialPrefixes.toSet())
        expected.forEach { prefix ->
            val (first, last) = boundaries(prefix)
            assertTrue("IPv4 prefix start $prefix -> $first", NetGuard.isBlockedIP(first))
            assertTrue("IPv4 prefix end $prefix -> $last", NetGuard.isBlockedIP(last))
        }
    }

    @Test fun everyIpv6RegistryPrefixIsPresentAndBlocked() {
        assertEquals(ianaIpv6.toSet(), NetGuard.ipv6SpecialPrefixes.toSet())
        ianaIpv6.forEach { prefix ->
            val (first, last) = boundaries(prefix)
            assertTrue("IPv6 prefix start $prefix -> $first", NetGuard.isBlockedIP(first))
            assertTrue("IPv6 prefix end $prefix -> $last", NetGuard.isBlockedIP(last))
        }
    }

    @Test fun onlyGlobalUnicastExamplesPassAndTransitionOrReservedRangesFail() {
        assertFalse(NetGuard.isBlockedIP("8.8.8.8"))
        assertFalse(NetGuard.isBlockedIP("2606:4700:4700::1111"))
        listOf(
            "10.1.2.3", "172.16.0.1", "192.168.1.1", "100.64.0.1", "127.0.0.1",
            "169.254.1.1", "192.0.2.1", "198.18.0.1", "198.51.100.1", "203.0.113.1",
            "224.0.0.1", "240.0.0.1", "255.255.255.255", "::", "::1", "::ffff:192.168.1.1",
            "64:ff9b::c0a8:101", "2001:db8::1", "2002::1", "fc00::1", "fe80::1", "ff02::1",
            "2001:2::1", "3fff::1", "5f00::1",
        ).forEach { assertTrue("must be blocked: $it", NetGuard.isBlockedIP(it)) }
    }

    @Test fun mixedOrEmptyDnsAnswersFailClosedAndAllPublicAnswersPass() {
        try {
            NetGuard.resolverOverride = { host -> when (host) {
                "mixed-dash-test.example" -> listOf("8.8.8.8", "192.168.1.20")
                "empty-dash-test.example" -> emptyList()
                "public-dash-test.example" -> listOf("8.8.8.8", "2606:4700:4700::1111")
                else -> emptyList()
            } }
            assertTrue(NetGuard.resolvesToBlocked("mixed-dash-test.example"))
            assertTrue(NetGuard.resolvesToBlocked("empty-dash-test.example"))
            assertFalse(NetGuard.resolvesToBlocked("public-dash-test.example"))
        } finally {
            NetGuard.resolverOverride = null
        }
    }

    @Test fun ipv4AndIpv6LiteralsAreRecognizedBeforeHostPermission() {
        assertTrue(NetGuard.isIPLiteral("192.0.2.1"))
        assertTrue(NetGuard.isIPLiteral("[2001:4860:4860::8888]"))
        assertFalse(NetGuard.isIPLiteral("cdn.example.net"))
    }

    @Test fun dnsDiagnosticsDistinguishFailureEmptyAndNonPublicAnswersWithoutAllowingThem() {
        try {
            NetGuard.resolverOverride = { host -> when (host) {
                "lookup-error.example" -> throw UnknownHostException("private resolver details")
                "empty-answer.example" -> emptyList()
                "private-answer.example" -> listOf("192.168.1.20")
                "mixed-answer.example" -> listOf("8.8.8.8", "10.0.0.4")
                else -> listOf("8.8.8.8")
            } }
            val lookupError = NetGuard.inspectResolution("lookup-error.example")
            assertTrue(lookupError.blocked)
            assertTrue(lookupError.diagnostic.contains("DNS 解析失败"))
            assertTrue(lookupError.diagnostic.contains("UnknownHostException"))
            assertFalse(lookupError.diagnostic.contains("private resolver details"))
            assertFalse(lookupError.diagnostic.contains("非公网地址"))

            val empty = NetGuard.inspectResolution("empty-answer.example")
            assertTrue(empty.blocked)
            assertEquals("DNS 返回空结果", empty.diagnostic)

            val private = NetGuard.inspectResolution("private-answer.example")
            assertTrue(private.blocked)
            assertEquals(listOf("192.168.1.20"), private.blockedAddresses)
            assertTrue(private.diagnostic.contains("非公网地址"))

            val mixed = NetGuard.inspectResolution("mixed-answer.example")
            assertTrue(mixed.blocked)
            assertEquals(listOf("8.8.8.8", "10.0.0.4"), mixed.addresses)
            assertEquals(listOf("10.0.0.4"), mixed.blockedAddresses)
            assertTrue(mixed.diagnostic.contains("混合返回"))
            assertTrue(mixed.diagnostic.contains("10.0.0.4"))
            assertFalse(NetGuard.inspectResolution("public-answer.example").blocked)

            val public = NetGuard.inspectResolution("public-answer.example")
            val pinned = NetGuard.pinnedDns("public-answer.example", public)
            assertEquals(listOf("8.8.8.8"), pinned.lookup("public-answer.example").map { it.hostAddress })
            try {
                pinned.lookup("different.example")
                throw AssertionError("a pinned DNS answer must not be reused for another host")
            } catch (_: UnknownHostException) { }
        } finally {
            NetGuard.resolverOverride = null
        }
    }

    private fun boundaries(prefix: String): Pair<String, String> {
        val addressText = prefix.substringBefore('/')
        val bits = prefix.substringAfter('/').toInt()
        val parsed = InetAddress.getByName(addressText).address
        val network = if (addressText.contains(':') && parsed.size == 4) {
            ByteArray(16).apply {
                this[10] = 0xff.toByte()
                this[11] = 0xff.toByte()
                parsed.copyInto(this, 12)
            }
        } else parsed.copyOf()
        val last = network.copyOf()
        for (bit in bits until last.size * 8) {
            val index = bit / 8
            last[index] = (last[index].toInt() or (1 shl (7 - bit % 8))).toByte()
        }
        return InetAddress.getByAddress(network).hostAddress to InetAddress.getByAddress(last).hostAddress
    }
}
