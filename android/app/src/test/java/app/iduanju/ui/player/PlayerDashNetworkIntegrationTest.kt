package app.iduanju.ui.player

import app.iduanju.tvbox.TVBoxDashMediaGuard
import app.iduanju.tvbox.TVBoxMediaGuard
import app.iduanju.core.hongguo.HGNet
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.SocketAddress
import javax.net.SocketFactory
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class PlayerDashNetworkIntegrationTest {
    @After fun resetTestHooks() {
        PlayerHttp.dashBaseClientForTests = null
        TVBoxDashMediaGuard.resolverOverrideForTests = null
        TVBoxMediaGuard.resolverOverrideForTests = null
    }

    @Test fun playerSourcesStrictDashKeepsProtocolPortChecksAndAllowsPrivateDnsAnswers() {
        val url = "https://public.example.test/video.m4s"
        val client = PlayerSources.requestClient(lan = false, targetUrl = url, strictDash = true)
        assertSame("PlayerSources must select the DASH-specific DNS guard", TVBoxDashMediaGuard, client.dns)
        assertEquals("strict DASH must bypass system proxies", Proxy.NO_PROXY, client.proxy)

        var dnsCalls = 0
        TVBoxDashMediaGuard.resolverOverrideForTests = dns { dnsCalls++; listOf(InetAddress.getByName("8.8.8.8")) }
        assertThrows(IOException::class.java) { client.newCall(Request.Builder().url("http://public.example.test/segment.m4s").build()).execute() }
        assertThrows(IOException::class.java) { client.newCall(Request.Builder().url("https://public.example.test:444/segment.m4s").build()).execute() }
        assertEquals("scheme/port checks must happen before DNS or socket access", 0, dnsCalls)

        val privateAnswer = InetAddress.getByName("10.20.30.40")
        TVBoxDashMediaGuard.resolverOverrideForTests = dns { listOf(privateAnswer) }
        assertEquals(listOf(privateAnswer), client.dns.lookup("public.example.test"))

        val mixed = listOf(InetAddress.getByName("8.8.8.8"), InetAddress.getByName("192.168.1.20"))
        TVBoxDashMediaGuard.resolverOverrideForTests = dns {
            mixed
        }
        assertEquals(mixed, client.dns.lookup("public.example.test"))

        TVBoxDashMediaGuard.resolverOverrideForTests = dns { emptyList() }
        assertThrows(IOException::class.java) { client.newCall(Request.Builder().url(url).build()).execute() }
    }

    @Test fun ordinaryPlayerClientFetchesUnlistedHostResolvedToMockWebServer() {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(200).setBody("ordinary media response"))
        server.start()
        val wasUsingSystemProxy = HGNet.playerUsesSystemProxy
        try {
            HGNet.playerUsesSystemProxy = false
            TVBoxMediaGuard.resolverOverrideForTests = dns { host ->
                if (host == "unlisted-tvbox-host.invalid") listOf(InetAddress.getByName("127.0.0.1"))
                else Dns.SYSTEM.lookup(host)
            }
            val url = "http://unlisted-tvbox-host.invalid:${server.port}/ordinary.ts"
            val client = PlayerHttp.client(lan = false, targetUrl = url)
            assertSame("ordinary TVBox playback uses the address-agnostic DNS guard", TVBoxMediaGuard, client.dns)
            assertTrue("ordinary TVBox playback runs the guard as a network interceptor", client.networkInterceptors.any { it === TVBoxMediaGuard })
            client.newCall(Request.Builder().url(url).build()).execute().use { response ->
                assertEquals(200, response.code)
                assertEquals("ordinary media response", response.body!!.string())
            }
            assertEquals("the actual request reached MockWebServer", 1, server.requestCount)
            assertEquals("/ordinary.ts", server.takeRequest().path)
        } finally {
            HGNet.playerUsesSystemProxy = wasUsingSystemProxy
            TVBoxMediaGuard.resolverOverrideForTests = null
            server.shutdown()
        }
    }

    @Test fun strictDashFollowsPrivateDnsRedirectWithoutAddressPreflight() {
        val certificate = HeldCertificate.Builder()
            .commonName("dash.integration.test")
            .addSubjectAlternativeName("dash.integration.test")
            .build()
        val serverTls = HandshakeCertificates.Builder().heldCertificate(certificate).build()
        val clientTls = HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build()
        val server = MockWebServer()
        server.useHttps(serverTls.sslSocketFactory(), false)
        server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "https://private.integration.test:443/private/segment.m4s"))
        server.enqueue(MockResponse().setBody("private DASH segment"))
        server.start()
        try {
            val privateTargetLookups = AtomicInteger()
            TVBoxDashMediaGuard.resolverOverrideForTests = dns { host ->
                when (host) {
                    "dash.integration.test" -> listOf(InetAddress.getByName("127.0.0.1"))
                    "private.integration.test" -> { privateTargetLookups.incrementAndGet(); listOf(InetAddress.getByName("127.0.0.1")) }
                    else -> Dns.SYSTEM.lookup(host)
                }
            }
            // Route both synthetic names to the local TLS test server; private DNS targets remain unfiltered.
            PlayerHttp.dashBaseClientForTests = OkHttpClient.Builder()
                .socketFactory(LoopbackRoutingSocketFactory(server.port))
                .sslSocketFactory(clientTls.sslSocketFactory(), clientTls.trustManager)
                .hostnameVerifier { host, _ -> host == "dash.integration.test" || host == "private.integration.test" }
                .build()

            val playerClient = PlayerSources.requestClient(
                lan = true,
                targetUrl = "https://dash.integration.test/start.mpd",
                strictDash = true,
            )
            val body = playerClient.newCall(Request.Builder().url("https://dash.integration.test/start.mpd").build()).execute().use {
                it.body!!.string()
            }
            assertEquals("private DASH segment", body)
            assertEquals("private DNS redirect is permitted", 2, server.requestCount)
            assertEquals("the target is resolved by the connection, without policy preflight", 1, privateTargetLookups.get())
        } finally {
            server.shutdown()
        }
    }

    @Test fun strictDashStillRejectsRedirectToNonHttpsProtocolBeforeFollowing() {
        val certificate = HeldCertificate.Builder()
            .commonName("dash.integration.test")
            .addSubjectAlternativeName("dash.integration.test")
            .build()
        val serverTls = HandshakeCertificates.Builder().heldCertificate(certificate).build()
        val clientTls = HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build()
        val server = MockWebServer()
        server.useHttps(serverTls.sslSocketFactory(), false)
        server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "http://10.0.0.7:80/private/segment.m4s"))
        server.enqueue(MockResponse().setBody("must not be reached"))
        server.start()
        try {
            TVBoxDashMediaGuard.resolverOverrideForTests = dns { host ->
                if (host == "dash.integration.test") listOf(InetAddress.getByName("127.0.0.1"))
                else Dns.SYSTEM.lookup(host)
            }
            PlayerHttp.dashBaseClientForTests = OkHttpClient.Builder()
                .socketFactory(LoopbackRoutingSocketFactory(server.port))
                .sslSocketFactory(clientTls.sslSocketFactory(), clientTls.trustManager)
                .hostnameVerifier { host, _ -> host == "dash.integration.test" }
                .build()
            val playerClient = PlayerSources.requestClient(
                lan = false,
                targetUrl = "https://dash.integration.test/start.mpd",
                strictDash = true,
            )

            assertThrows(IOException::class.java) {
                playerClient.newCall(Request.Builder().url("https://dash.integration.test/start.mpd").build()).execute().use { it.close() }
            }
            assertEquals("HTTP redirect target is rejected before a second request", 1, server.requestCount)
        } finally {
            server.shutdown()
        }
    }

    @Test fun strictDashRejectsUnsafeRedirectReferencesBeforeFollowing() {
        val certificate = HeldCertificate.Builder()
            .commonName("dash.integration.test")
            .addSubjectAlternativeName("dash.integration.test")
            .build()
        val serverTls = HandshakeCertificates.Builder().heldCertificate(certificate).build()
        val clientTls = HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build()
        val locations = listOf(
            "https://@private.integration.test:443/empty-user/segment.m4s",
            "https://:@private.integration.test:443/empty-password/segment.m4s",
            "https://private.integration.test:443/fragment/segment.m4s#ignored",
        )
        val server = MockWebServer()
        server.useHttps(serverTls.sslSocketFactory(), false)
        locations.forEach { location -> server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", location)) }
        server.start()
        try {
            val targetLookups = AtomicInteger()
            TVBoxDashMediaGuard.resolverOverrideForTests = dns { host ->
                when (host) {
                    "dash.integration.test" -> listOf(InetAddress.getByName("127.0.0.1"))
                    "private.integration.test" -> { targetLookups.incrementAndGet(); listOf(InetAddress.getByName("127.0.0.1")) }
                    else -> Dns.SYSTEM.lookup(host)
                }
            }
            PlayerHttp.dashBaseClientForTests = OkHttpClient.Builder()
                .socketFactory(LoopbackRoutingSocketFactory(server.port))
                .sslSocketFactory(clientTls.sslSocketFactory(), clientTls.trustManager)
                .hostnameVerifier { host, _ -> host == "dash.integration.test" }
                .build()
            val playerClient = PlayerSources.requestClient(
                lan = false,
                targetUrl = "https://dash.integration.test/start.mpd",
                strictDash = true,
            )

            locations.indices.forEach { index ->
                assertThrows(IOException::class.java) {
                    playerClient.newCall(Request.Builder().url("https://dash.integration.test/start-$index.mpd").build())
                        .execute().use { it.close() }
                }
                assertEquals("unsafe redirect reference is rejected before a follow-up request", index + 1, server.requestCount)
            }
            assertEquals("redirect targets with normalized-away credentials are never resolved", 0, targetLookups.get())
        } finally {
            server.shutdown()
        }
    }

    private fun dns(answers: (String) -> List<InetAddress>): Dns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> = answers(hostname)
    }

    /** Route the guarded public test host to MockWebServer's ephemeral port without binding privileged port 443. */
    private class LoopbackRoutingSocketFactory(private val targetPort: Int) : SocketFactory() {
        override fun createSocket(): Socket = LoopbackRoutingSocket(targetPort)
        override fun createSocket(host: String, port: Int): Socket = createSocket().apply { connect(InetSocketAddress(host, port)) }
        override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket =
            createSocket().apply { bind(InetSocketAddress(localHost, localPort)); connect(InetSocketAddress(host, port)) }
        override fun createSocket(host: InetAddress, port: Int): Socket = createSocket().apply { connect(InetSocketAddress(host, port)) }
        override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int): Socket =
            createSocket().apply { bind(InetSocketAddress(localAddress, localPort)); connect(InetSocketAddress(address, port)) }
    }

    private class LoopbackRoutingSocket(private val targetPort: Int) : Socket() {
        private val delegate = Socket()
        override fun connect(endpoint: SocketAddress?, timeout: Int) {
            delegate.connect(InetSocketAddress(InetAddress.getByName("127.0.0.1"), targetPort), timeout)
        }
        override fun bind(bindpoint: SocketAddress?) = delegate.bind(bindpoint)
        override fun getInputStream(): InputStream = delegate.getInputStream()
        override fun getOutputStream(): OutputStream = delegate.getOutputStream()
        override fun close() = delegate.close()
        override fun shutdownInput() = delegate.shutdownInput()
        override fun shutdownOutput() = delegate.shutdownOutput()
        override fun isConnected(): Boolean = delegate.isConnected
        override fun isBound(): Boolean = delegate.isBound
        override fun isClosed(): Boolean = delegate.isClosed
        override fun isInputShutdown(): Boolean = delegate.isInputShutdown
        override fun isOutputShutdown(): Boolean = delegate.isOutputShutdown
        override fun getInetAddress(): InetAddress? = delegate.inetAddress
        override fun getLocalAddress(): InetAddress = delegate.localAddress
        override fun getPort(): Int = delegate.port
        override fun getLocalPort(): Int = delegate.localPort
        override fun getRemoteSocketAddress(): SocketAddress? = delegate.remoteSocketAddress
        override fun getLocalSocketAddress(): SocketAddress? = delegate.localSocketAddress
        override fun setSoTimeout(timeout: Int) = delegate.setSoTimeout(timeout)
        override fun getSoTimeout(): Int = delegate.soTimeout
        override fun setTcpNoDelay(on: Boolean) = delegate.setTcpNoDelay(on)
        override fun getTcpNoDelay(): Boolean = delegate.tcpNoDelay
        override fun setKeepAlive(on: Boolean) = delegate.setKeepAlive(on)
        override fun getKeepAlive(): Boolean = delegate.keepAlive
        override fun setReuseAddress(on: Boolean) = delegate.setReuseAddress(on)
        override fun getReuseAddress(): Boolean = delegate.reuseAddress
        override fun setReceiveBufferSize(size: Int) = delegate.setReceiveBufferSize(size)
        override fun getReceiveBufferSize(): Int = delegate.receiveBufferSize
        override fun setSendBufferSize(size: Int) = delegate.setSendBufferSize(size)
        override fun getSendBufferSize(): Int = delegate.sendBufferSize
        override fun setTrafficClass(tc: Int) = delegate.setTrafficClass(tc)
        override fun getTrafficClass(): Int = delegate.trafficClass
        override fun setOOBInline(on: Boolean) = delegate.setOOBInline(on)
        override fun getOOBInline(): Boolean = delegate.getOOBInline()
    }
}
