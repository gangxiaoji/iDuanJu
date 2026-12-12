package app.iduanju.tvbox

import java.net.InetAddress
import java.net.UnknownHostException
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TVBoxAddressGuardTest {
    @Test fun dashKeepsHttps443AndNoUrlCredentialsButAcceptsAnyDestinationAddress() {
        assertTrue(TVBoxDashMediaGuard.acceptsRequest("https://cdn.example.net/video.m4s".toHttpUrl()))
        assertTrue(TVBoxDashMediaGuard.acceptsRequest("https://192.168.1.9/video.m4s".toHttpUrl()))
        assertTrue(TVBoxDashMediaGuard.acceptsRequest("https://[fd00::9]/video.m4s".toHttpUrl()))
        assertTrue(TVBoxDashMediaGuard.acceptsRequest("https://printer.local/video.m4s".toHttpUrl()))
        assertFalse(TVBoxDashMediaGuard.acceptsRequest("http://cdn.example.net/video.m4s".toHttpUrl()))
        assertFalse(TVBoxDashMediaGuard.acceptsRequest("https://cdn.example.net:444/video.m4s".toHttpUrl()))
        assertFalse(TVBoxDashMediaGuard.acceptsRequest("https://user:pass@cdn.example.net/video.m4s".toHttpUrl()))
    }

    @Test fun ordinaryTvBoxDnsReturnsPublicPrivateLoopbackAndSpecialUseAnswersUnfiltered() {
        val addresses = listOf("8.8.8.8", "192.168.1.3", "127.0.0.1", "169.254.1.4", "224.0.0.1")
            .map { InetAddress.getByName(it) }
        val guard = TVBoxAddressGuard({ false }, resolver = object : Dns {
            override fun lookup(hostname: String) = addresses
        }, allowOwnLoopback = false)
        assertEquals(addresses.map { it.hostAddress }, guard.lookup("mixed.example.net").map { it.hostAddress })

        val empty = TVBoxAddressGuard({ false }, resolver = object : Dns {
            override fun lookup(hostname: String) = emptyList<InetAddress>()
        }, allowOwnLoopback = false)
        assertThrows(UnknownHostException::class.java) { empty.lookup("empty.example.net") }
    }

    @Test fun redirectToLoopbackIpIsFollowedEvenWhenLanAndOwnLoopbackAreDisabled() {
        val server = MockWebServer().apply { start() }
        try {
            server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "http://127.0.0.1:${server.port}/private"))
            server.enqueue(MockResponse().setBody("private destination reached"))
            val guard = TVBoxAddressGuard(
                lan = { false }, resolver = Dns.SYSTEM, allowOwnLoopback = false,
                ownLoopbackPort = { 1 },
            )
            val client = OkHttpClient.Builder().dns(guard).addNetworkInterceptor(guard).callTimeout(2, java.util.concurrent.TimeUnit.SECONDS).build()
            val body = client.newCall(Request.Builder().url(server.url("/start")).build()).execute().use { it.body!!.string() }
            assertEquals("private destination reached", body)
            assertEquals("the redirected request is opened", 2, server.requestCount)
        } finally {
            server.shutdown()
        }
    }

    @Test fun crossDomainRedirectToPrivateOnlyDnsIsFollowedWithoutChangingHostOrPort() {
        val server = MockWebServer().apply { start() }
        try {
            server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "http://media-cdn.example.net:${server.port}/private"))
            server.enqueue(MockResponse().setBody("redirected"))
            val resolver = object : Dns {
                override fun lookup(hostname: String): List<InetAddress> = when (hostname) {
                    "localhost" -> Dns.SYSTEM.lookup(hostname)
                    "media-cdn.example.net" -> listOf(InetAddress.getByName("127.0.0.1"))
                    else -> Dns.SYSTEM.lookup(hostname)
                }
            }
            val guard = TVBoxAddressGuard(lan = { false }, resolver = resolver, allowOwnLoopback = false)
            val client = OkHttpClient.Builder().dns(guard).addNetworkInterceptor(guard).callTimeout(2, java.util.concurrent.TimeUnit.SECONDS).build()
            val body = client.newCall(Request.Builder().url(server.url("/start")).build()).execute().use { it.body!!.string() }
            assertEquals("redirected", body)
            assertEquals(2, server.requestCount)
        } finally {
            server.shutdown()
        }
    }
}
