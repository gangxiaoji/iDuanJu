package app.iduanju.tvbox

import java.io.IOException
import java.net.InetAddress
import java.net.UnknownHostException
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TVBoxAddressGuardTest {
    @Test fun dashRequiresHttpsPort443AndNoUrlCredentials() {
        assertTrue(TVBoxDashMediaGuard.acceptsRequest("https://cdn.example.net/video.m4s".toHttpUrl()))
        assertFalse(TVBoxDashMediaGuard.acceptsRequest("http://cdn.example.net/video.m4s".toHttpUrl()))
        assertFalse(TVBoxDashMediaGuard.acceptsRequest("https://cdn.example.net:444/video.m4s".toHttpUrl()))
        assertFalse(TVBoxDashMediaGuard.acceptsRequest("https://user:pass@cdn.example.net/video.m4s".toHttpUrl()))
    }

    @Test fun ordinaryTvBoxGuardFiltersPrivateAnswersAndStillRejectsEmptyDns() {
        val mixed = object : Dns {
            override fun lookup(hostname: String) = listOf(InetAddress.getByName("8.8.8.8"), InetAddress.getByName("192.168.1.3"))
        }
        val guard = TVBoxAddressGuard({ false }, resolver = mixed, allowOwnLoopback = false)
        assertEquals(listOf("8.8.8.8"), guard.lookup("mixed.example.net").map { it.hostAddress })
        val empty = TVBoxAddressGuard({ false }, resolver = object : Dns {
            override fun lookup(hostname: String) = emptyList<InetAddress>()
        }, allowOwnLoopback = false)
        assertThrows(UnknownHostException::class.java) { empty.lookup("empty.example.net") }
    }

    @Test fun redirectToPrivateIpIsRejectedBeforeItCanBecomeAPlayerRequest() {
        val server = MockWebServer().apply { start() }
        try {
            server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "http://192.168.1.9:${server.port}/private"))
            val guard = TVBoxAddressGuard(
                lan = { false },
                resolver = Dns.SYSTEM,
                allowOwnLoopback = true,
                ownLoopbackPort = { server.port },
            )
            val client = OkHttpClient.Builder().dns(guard).addNetworkInterceptor(guard).callTimeout(2, java.util.concurrent.TimeUnit.SECONDS).build()
            assertThrows(IOException::class.java) {
                client.newCall(Request.Builder().url(server.url("/start")).build()).execute().use { it.body?.close() }
            }
        } finally {
            server.shutdown()
        }
    }

    @Test fun crossDomainRedirectToPrivateOnlyDnsIsRejectedBeforeSecondRequest() {
        val server = MockWebServer().apply { start() }
        try {
            server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "http://media-cdn.example.net:${server.port}/private"))
            val resolver = object : Dns {
                override fun lookup(hostname: String): List<InetAddress> = when (hostname) {
                    "localhost" -> Dns.SYSTEM.lookup(hostname)
                    "media-cdn.example.net" -> listOf(InetAddress.getByName("192.168.1.12"))
                    else -> Dns.SYSTEM.lookup(hostname)
                }
            }
            val guard = TVBoxAddressGuard(
                lan = { false },
                resolver = resolver,
                allowOwnLoopback = true,
                ownLoopbackPort = { server.port },
            )
            val client = OkHttpClient.Builder().dns(guard).addNetworkInterceptor(guard).callTimeout(2, java.util.concurrent.TimeUnit.SECONDS).build()
            assertThrows(IOException::class.java) {
                client.newCall(Request.Builder().url(server.url("/start")).build()).execute().use { it.body?.close() }
            }
            assertEquals(1, server.requestCount)
        } finally {
            server.shutdown()
        }
    }
}
