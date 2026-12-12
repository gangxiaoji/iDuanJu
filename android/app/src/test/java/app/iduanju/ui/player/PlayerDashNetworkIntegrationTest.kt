package app.iduanju.ui.player

import app.iduanju.tvbox.TVBoxDashMediaGuard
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

class PlayerDashNetworkIntegrationTest {
    @After fun resetTestHooks() {
        PlayerHttp.dashBaseClientForTests = null
        TVBoxDashMediaGuard.resolverOverrideForTests = null
        TVBoxDashMediaGuard.resolvedAddressAllowForTests = null
    }

    @Test fun playerSourcesStrictDashClientRejectsHttpNon443PrivateMixedAndEmptyDns() {
        val url = "https://public.example.test/video.m4s"
        val client = PlayerSources.requestClient(lan = false, targetUrl = url, strictDash = true)
        assertSame("PlayerSources must select the DASH-specific DNS guard", TVBoxDashMediaGuard, client.dns)
        assertEquals("strict DASH must bypass system proxies", Proxy.NO_PROXY, client.proxy)

        var dnsCalls = 0
        TVBoxDashMediaGuard.resolverOverrideForTests = dns { dnsCalls++; listOf(InetAddress.getByName("8.8.8.8")) }
        assertThrows(IOException::class.java) { client.newCall(Request.Builder().url("http://public.example.test/segment.m4s").build()).execute() }
        assertThrows(IOException::class.java) { client.newCall(Request.Builder().url("https://public.example.test:444/segment.m4s").build()).execute() }
        assertEquals("scheme/port checks must happen before DNS or socket access", 0, dnsCalls)

        TVBoxDashMediaGuard.resolverOverrideForTests = dns { listOf(InetAddress.getByName("10.20.30.40")) }
        assertThrows(IOException::class.java) { client.newCall(Request.Builder().url(url).build()).execute() }

        TVBoxDashMediaGuard.resolverOverrideForTests = dns {
            listOf(InetAddress.getByName("8.8.8.8"), InetAddress.getByName("192.168.1.20"))
        }
        assertThrows(IOException::class.java) { client.newCall(Request.Builder().url(url).build()).execute() }

        TVBoxDashMediaGuard.resolverOverrideForTests = dns { emptyList() }
        assertThrows(IOException::class.java) { client.newCall(Request.Builder().url(url).build()).execute() }
    }

    @Test fun strictDashRejectsPrivateIp302BeforeFollowingTheNextHop() {
        val certificate = HeldCertificate.Builder()
            .commonName("dash.integration.test")
            .addSubjectAlternativeName("dash.integration.test")
            .build()
        val serverTls = HandshakeCertificates.Builder().heldCertificate(certificate).build()
        val clientTls = HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build()
        val server = MockWebServer()
        server.useHttps(serverTls.sslSocketFactory(), false)
        server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "https://10.0.0.7:443/private/segment.m4s"))
        server.start()
        try {
            TVBoxDashMediaGuard.resolverOverrideForTests = dns { host ->
                if (host == "dash.integration.test") listOf(InetAddress.getByName("127.0.0.1"))
                else Dns.SYSTEM.lookup(host)
            }
            // The only allowed exception is routing this synthetic, public test hostname to the local test server.
            TVBoxDashMediaGuard.resolvedAddressAllowForTests = { it.isLoopbackAddress }
            PlayerHttp.dashBaseClientForTests = OkHttpClient.Builder()
                .socketFactory(LoopbackRoutingSocketFactory(server.port))
                .sslSocketFactory(clientTls.sslSocketFactory(), clientTls.trustManager)
                .hostnameVerifier { host, _ -> host == "dash.integration.test" }
                .build()

            val playerClient = PlayerSources.requestClient(
                lan = true,
                targetUrl = "https://dash.integration.test/start.mpd",
                strictDash = true,
            )
            val failure = assertThrows(IOException::class.java) {
                playerClient.newCall(Request.Builder().url("https://dash.integration.test/start.mpd").build()).execute().use { it.close() }
            }
            assertTrue("failure should identify a blocked private redirect", failure.message.orEmpty().contains("局域网") || failure.message.orEmpty().contains("不允许"))
            assertEquals("the client must reject the Location before opening a second request", 1, server.requestCount)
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
