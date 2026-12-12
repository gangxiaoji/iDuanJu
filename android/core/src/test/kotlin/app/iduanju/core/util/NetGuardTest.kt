package app.iduanju.core.util

import java.net.UnknownHostException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NetGuardTest {
    @After fun resetGuardState() {
        NetGuard.resolverOverride = null
    }

    @Test fun legacyAddressRulesAreScopedAndDoNotChangeGlobalNetGuard() {
        listOf(
            "0.1.2.3", "10.1.2.3", "127.0.0.1", "169.254.1.1", "172.16.0.1", "192.168.1.1",
            "100.64.0.1", "224.0.0.1", "::", "::1", "fc00::1", "fd00::1", "fe80::1", "ff02::1",
        ).forEach { assertTrue("v1.0.22 plugin guard must block $it", LegacyNetGuard.isBlockedIP(it)) }

        listOf(
            "8.8.8.8", "198.18.3.175", "198.19.255.254", "192.0.2.1", "198.51.100.1",
            "203.0.113.1", "240.0.0.1", "2001:db8::1", "2606:4700:4700::1111",
            "64:ff9b::c0a8:101",
        ).forEach { assertFalse("v1.0.22 plugin guard must not newly block $it", LegacyNetGuard.isBlockedIP(it)) }

        assertFalse(LegacyNetGuard.isBlockedIP("198.18.3.175"))
        assertTrue("general NetGuard must retain its existing global-unicast restriction", NetGuard.isBlockedIP("198.18.3.175"))
        assertTrue(NetGuard.isBlockedIP("2001:db8::1"))
        assertFalse(NetGuard.isBlockedIP("8.8.8.8"))
    }

    @Test fun legacyDnsSemanticsAllowFakeIpAndFakePublicAnswersButBlockPrivateAnswers() {
        NetGuard.resolverOverride = { host -> when (host) {
            "fake.example" -> listOf("198.18.3.175")
            "fake-public.example" -> listOf("198.18.3.175", "8.8.8.8")
            "fake-ula.example" -> listOf("198.18.3.175", "fc00::1")
            "private.example" -> listOf("192.168.1.20")
            "mixed-private.example" -> listOf("8.8.8.8", "10.0.0.5")
            "fake-private.example" -> listOf("198.18.3.175", "192.168.1.20")
            "empty.example" -> emptyList()
            "lookup-error.example" -> throw UnknownHostException("private resolver detail")
            else -> listOf("8.8.8.8")
        } }

        val fake = LegacyNetGuard.inspectResolution("fake.example")
        assertFalse(fake.blocked)
        assertFalse(fake.lookupFailed)
        assertEquals(listOf("198.18.3.175"), LegacyNetGuard.pinnedDns("fake.example", fake)
            .lookup("fake.example").map { it.hostAddress.substringBefore('%') })

        val fakeAndPublic = LegacyNetGuard.inspectResolution("fake-public.example")
        assertFalse("a mixed Fake-IP/public DNS answer passes the scoped v1.0.22 rules", fakeAndPublic.blocked)
        assertEquals(listOf("198.18.3.175", "8.8.8.8"), LegacyNetGuard.pinnedDns("fake-public.example", fakeAndPublic)
            .lookup("fake-public.example").map { it.hostAddress.substringBefore('%') })

        val fakeAndUla = LegacyNetGuard.inspectResolution("fake-ula.example")
        assertTrue("v1.0.22 blocks ULA even when mixed with a Fake-IP", fakeAndUla.blocked)
        assertEquals(listOf("fc00::1"), fakeAndUla.blockedAddresses)

        for (host in listOf("private.example", "mixed-private.example", "fake-private.example")) {
            assertTrue("the old private-address blocklist must reject $host", LegacyNetGuard.inspectResolution(host).blocked)
        }

        val empty = LegacyNetGuard.inspectResolution("empty.example")
        assertFalse("empty DNS is a network failure, not an added address block", empty.blocked)
        assertTrue(empty.lookupFailed)
        assertEquals("DNS 返回空结果", empty.diagnostic)

        val failed = LegacyNetGuard.inspectResolution("lookup-error.example")
        assertFalse(failed.blocked)
        assertTrue(failed.lookupFailed)
        assertTrue(failed.diagnostic.contains("DNS 解析失败"))
        assertFalse(failed.diagnostic.contains("private resolver detail"))
        assertTrue(LegacyNetGuard.inspectResolution("localhost").blocked)
    }

    @Test fun legacyGuardedDnsPinsEachLookupAndRejectsPrivateRebindingWithoutVpnGate() {
        var lookups = 0
        NetGuard.resolverOverride = {
            lookups++
            if (lookups == 1) listOf("198.18.3.175") else listOf("10.0.0.9")
        }
        val guarded = LegacyNetGuard.guardedDns()
        assertEquals(listOf("198.18.3.175"), guarded.lookup("reading.snssdk.com")
            .map { it.hostAddress.substringBefore('%') })
        try {
            guarded.lookup("reading.snssdk.com")
            throw AssertionError("the legacy private blocklist still rejects a new private DNS answer")
        } catch (_: UnknownHostException) { }
        assertEquals(2, lookups)
    }

    @Test fun ipLiteralRecognitionAndPinnedDnsHostnameScopeRemainUnchanged() {
        assertTrue(NetGuard.isIPLiteral("192.0.2.1"))
        assertTrue(NetGuard.isIPLiteral("[2001:4860:4860::8888]"))
        assertFalse(NetGuard.isIPLiteral("cdn.example.net"))

        NetGuard.resolverOverride = { listOf("8.8.8.8") }
        val resolution = NetGuard.inspectResolution("public.example")
        val pinned = NetGuard.pinnedDns("public.example", resolution)
        assertEquals(listOf("8.8.8.8"), pinned.lookup("public.example").map { it.hostAddress })
        try {
            pinned.lookup("different.example")
            throw AssertionError("a pinned DNS answer must not be reused for another host")
        } catch (_: UnknownHostException) { }
    }
}
