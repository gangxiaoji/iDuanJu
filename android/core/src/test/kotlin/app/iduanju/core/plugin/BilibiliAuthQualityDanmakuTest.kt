package app.iduanju.core.plugin

import app.iduanju.core.hongguo.HGDanmaku
import app.iduanju.core.util.NetGuard
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.graalvm.polyglot.Context
import org.graalvm.polyglot.HostAccess
import org.graalvm.polyglot.proxy.ProxyExecutable
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.nio.file.Files

class BilibiliAuthQualityDanmakuTest {
    private val qrToken = "0123456789abcdef0123456789abcdef"
    private val qrUrl = "https://account.bilibili.com/h5/account-h5/auth/scan-web?qrcode_key=fixture-only"

    @Test fun qrBeginPollMapsStatesAndRequiresVerifiedLoginAfterConfirmation() {
        var pollCode = 86101
        var accountLoggedIn = false
        val (instance, logs) = candidate { _, url ->
            when {
                url.contains("/x/passport-login/web/qrcode/generate") -> json(
                    JSONObject().put("code", 0).put("data", JSONObject().put("qrcode_key", qrToken).put("url", qrUrl)),
                )
                url.contains("/x/passport-login/web/qrcode/poll?") -> json(
                    JSONObject().put("code", 0).put("data", JSONObject().put("code", pollCode)),
                )
                url.contains("/x/web-interface/nav") -> json(
                    JSONObject().put("code", 0).put("data", nav(accountLoggedIn)),
                )
                else -> error("Unexpected QR fixture request: ${url.substringBefore('?')}")
            }
        }
        try {
            val started = instance.call("authQrStart", JSONObject()) as JSONObject
            assertEquals(qrToken, started.getString("token"))
            assertEquals(qrUrl, started.getString("qrUrl"))
            assertEquals(180, started.getInt("expiresIn"))

            assertEquals("waiting", poll(instance).getString("status"))
            pollCode = 86090
            assertEquals("scanned", poll(instance).getString("status"))
            pollCode = 86038
            assertEquals("expired", poll(instance).getString("status"))
            pollCode = 0
            assertEquals("failed", poll(instance).getString("status"))
            accountLoggedIn = true
            assertEquals("confirmed", poll(instance).getString("status"))
            assertTrue((instance.call("accountProfile", JSONObject()) as JSONObject).getBoolean("loggedIn"))
            accountLoggedIn = false
            assertFalse((instance.call("accountProfile", JSONObject()) as JSONObject).getBoolean("loggedIn"))

            val invalidToken = org.junit.Assert.assertThrows(PluginException::class.java) {
                poll(instance, "not-a-qr-token")
            }
            assertEquals("E_PARSE", invalidToken.code)
            assertTrue(logs.none { it.contains(qrToken) || it.contains("fixture-only") })
        } finally {
            instance.close()
        }
    }

    @Test fun qrLoginRejectsUntrustedHostsAndUnapprovedPaths() {
        var urlInResponse = qrUrl
        val (instance, _) = candidate { _, url ->
            if (url.contains("/x/passport-login/web/qrcode/generate")) {
                json(JSONObject().put("code", 0).put("data", JSONObject().put("qrcode_key", qrToken).put("url", urlInResponse)))
            } else error("Unexpected QR fixture request: ${url.substringBefore('?')}")
        }
        try {
            val rejectedUrls = listOf(
                "http://account.bilibili.com/h5/account-h5/auth/scan-web?qrcode_key=fixture-only",
                "https://evil.example/h5/account-h5/auth/scan-web?qrcode_key=fixture-only",
                "https://account.bilibili.com.evil.example/h5/account-h5/auth/scan-web?qrcode_key=fixture-only",
                "https://account.bilibili.com/h5/account-h5/auth/scan-web/extra?qrcode_key=fixture-only",
                "https://passport.bilibili.com/h5/account-h5/auth/scan-web?qrcode_key=fixture-only",
            )
            rejectedUrls.forEach { rejectedUrl ->
                urlInResponse = rejectedUrl
                val failure = org.junit.Assert.assertThrows(PluginException::class.java) {
                    instance.call("authQrStart", JSONObject())
                }
                assertEquals("E_PARSE", failure.code)
            }
        } finally {
            instance.close()
        }
    }

    @Test fun loggedInRegularAccountExplicitlyGets1080pEvenWhenNotInInitialQualityList() {
        val requests = ArrayList<String>()
        val accepted = listOf(64, 16)
        val (instance, _) = candidate { _, url ->
            requests += url
            when {
                url.contains("/x/web-interface/view?") -> json(JSONObject().put("code", 0).put("data", video()))
                url.contains("/x/web-interface/nav") -> json(JSONObject().put("code", 0).put("data", nav(true)))
                url.contains("/x/player/playurl?") || url.contains("/x/player/wbi/playurl?") -> {
                    val request = url.toHttpUrlOrNull()!!
                    val requested = request.queryParameter("qn")!!.toInt()
                    val quality = when {
                        requested == 127 -> 64
                        requested == 80 -> 80 // Explicitly granted by this synthetic regular-account response.
                        requested in accepted -> requested
                        else -> 64
                    }
                    json(JSONObject().put("code", 0).put("data", mp4Quality(quality, accepted)))
                }
                else -> error("Unexpected playback fixture request: ${url.substringBefore('?')}")
            }
        }
        try {
            val result = instance.call("play", JSONObject().put("id", "BV1234567890").put("episodeId", "24680")) as JSONObject
            val streams = result.getJSONArray("streams")
            assertEquals(listOf("1080P 高清", "720P 高清", "360P 流畅"), streamNames(streams))
            assertTrue("play() should explicitly probe qn=80", requests.any { it.contains("qn=80") })
        } finally {
            instance.close()
        }
    }

    @Test fun premiumQualityLabelsFollowReturnedTwoKAndFourKTiers() {
        val requests = ArrayList<String>()
        val accepted = listOf(120, 100, 80, 64)
        val (instance, _) = candidate { _, url ->
            requests += url
            when {
                url.contains("/x/web-interface/view?") -> json(JSONObject().put("code", 0).put("data", video()))
                url.contains("/x/web-interface/nav") -> json(JSONObject().put("code", 0).put("data", nav(true)))
                url.contains("/x/player/playurl?") || url.contains("/x/player/wbi/playurl?") -> {
                    val requested = url.toHttpUrlOrNull()!!.queryParameter("qn")!!.toInt()
                    val quality = if (requested == 127) 120 else requested.takeIf { it in accepted } ?: 64
                    json(JSONObject().put("code", 0).put("data", mp4Quality(quality, accepted)))
                }
                else -> error("Unexpected premium playback fixture request: ${url.substringBefore('?')}")
            }
        }
        try {
            val result = instance.call("play", JSONObject().put("id", "BV1234567890").put("episodeId", "24680")) as JSONObject
            val streams = result.getJSONArray("streams")
            assertEquals(listOf("4K 超清", "2K 超清", "1080P 高清", "720P 高清"), streamNames(streams))
            assertTrue("The 2K tier must be requested only when returned as accepted", requests.any { it.contains("qn=100") })
            assertTrue("The 4K tier must be requested only when returned as accepted", requests.any { it.contains("qn=120") })
        } finally {
            instance.close()
        }
    }

    @Test fun danmakuDecodesProtobufAndFallsBackToLegacyXml() {
        var segmentBody = protobufSegment(3_500, 5, 0x33AAFF, "测试弹幕")
        val xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><i><d p=\"7.25,4,25,16755200,1700000000,0,fixture,1\">A &amp; B</d></i>"
        val (instance, _) = candidate { _, url ->
            when {
                url.contains("/x/web-interface/view?") -> json(JSONObject().put("code", 0).put("data", video()))
                url.contains("/x/v2/dm/web/seg.so?") -> Triple(200, emptyMap(), segmentBody)
                url == "https://comment.bilibili.com/24680.xml" -> Triple(200, mapOf("content-type" to "application/xml"), xml.toByteArray())
                else -> error("Unexpected danmaku fixture request: ${url.substringBefore('?')}")
            }
        }
        try {
            val provider = PluginVideo(instance)
            val episodeVid = PluginVideo.epVid("com.cue.bilibili", "BV1234567890", "24680")

            val protobufResult = provider.danmaku(episodeVid)
            assertEquals(1, protobufResult.items.size)
            assertEquals(3.5, protobufResult.items.single().time, 0.001)
            assertEquals("测试弹幕", protobufResult.items.single().text)
            assertEquals("#33AAFF", protobufResult.items.single().color)
            assertEquals(HGDanmaku.Mode.top, protobufResult.items.single().mode)
            assertFalse(protobufResult.truncated)

            segmentBody = ByteArray(0)
            val xmlResult = provider.danmaku(episodeVid)
            assertEquals(1, xmlResult.items.size)
            assertEquals(7.25, xmlResult.items.single().time, 0.001)
            assertEquals("A & B", xmlResult.items.single().text)
            assertEquals("#FFAA00", xmlResult.items.single().color)
            assertEquals(HGDanmaku.Mode.bottom, xmlResult.items.single().mode)
        } finally {
            instance.close()
        }
    }

    @Test fun malformedProtobufSegmentFallsBackToXml() {
        val segmentBody = byteArrayOf(0x0A, 0x05, 0x01) // Comment field length exceeds the segment.
        val xml = "<?xml version=\"1.0\"?><i><d p=\"2.5,1,25,16777215,1700000000,0,fixture,1\">XML fallback</d></i>"
        val (instance, logs) = candidate { _, url ->
            when {
                url.contains("/x/web-interface/view?") -> json(JSONObject().put("code", 0).put("data", video()))
                url.contains("/x/v2/dm/web/seg.so?") -> Triple(200, emptyMap(), segmentBody)
                url == "https://comment.bilibili.com/24680.xml" -> Triple(200, emptyMap(), xml.toByteArray())
                else -> error("Unexpected danmaku fixture request: ${url.substringBefore('?')}")
            }
        }
        try {
            val provider = PluginVideo(instance)
            val episodeVid = PluginVideo.epVid("com.cue.bilibili", "BV1234567890", "24680")
            val malformed = provider.danmaku(episodeVid)
            assertEquals(1, malformed.items.size)
            assertEquals("XML fallback", malformed.items.single().text)
            assertEquals("", malformed.error)
            assertEquals(1, logs.count { it.contains("segment_error=true, fallback=xml") })
        } finally {
            instance.close()
        }
    }

    @Test fun oversizedProtobufHttpResponseIsRejectedByProductionHostWithoutXmlFallback() {
        val server = MockWebServer()
        server.start()
        val previousProxySelector = ProxySelector.getDefault()
        val previousResolver = NetGuard.resolverOverride
        val localProxy = Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", server.port))
        val testProxySelector = object : ProxySelector() {
            override fun select(uri: URI): List<Proxy> = when (uri.host) {
                "api.bilibili.com", "comment.bilibili.com" -> listOf(localProxy)
                else -> previousProxySelector?.select(uri) ?: listOf(Proxy.NO_PROXY)
            }

            override fun connectFailed(uri: URI, sa: SocketAddress, ioe: IOException) {
                previousProxySelector?.connectFailed(uri, sa, ioe)
            }
        }
        try {
            ProxySelector.setDefault(testProxySelector)
            NetGuard.resolverOverride = { listOf("8.8.8.8") }
            val (instance, host) = productionHttpCandidate()
            try {
                assertTrue("fixture must be disabled so PluginHost uses its HTTP path", host.fixture == null)
                server.enqueue(MockResponse().setResponseCode(200)
                    .setHeader("Content-Type", "application/json")
                    .setBody(JSONObject().put("code", 0).put("data", video()).toString()))
                server.enqueue(MockResponse().setResponseCode(200)
                    .setHeader("Content-Type", "application/octet-stream")
                    .setBody(Buffer().write(ByteArray(PluginHost.MAX_BODY + 1))))
                // A valid queued XML reply makes an accidental fallback observable as a third request and success.
                server.enqueue(MockResponse().setResponseCode(200)
                    .setHeader("Content-Type", "application/xml")
                    .setBody("<i><d p=\"2.5,1,25,16777215,1700000000,0,fixture,1\">XML fallback</d></i>"))

                val episodeVid = PluginVideo.epVid("com.cue.bilibili", "BV1234567890", "24680")
                val result = PluginVideo(instance).danmaku(episodeVid)

                assertTrue(result.items.isEmpty())
                assertTrue("expected PluginHost's 20 MiB E_NETWORK rejection: ${result.error}", result.error.contains("响应超过 20MB"))
                assertEquals("XML fallback must not run after the host rejects the oversized segment response", 2, server.requestCount)
            } finally {
                instance.close()
            }
        } finally {
            NetGuard.resolverOverride = previousResolver
            ProxySelector.setDefault(previousProxySelector)
            server.shutdown()
        }
    }

    @Test fun malformedAndOversizedXmlDanmakuReturnParseErrors() {
        var xmlBody = "<i><d p=\"1,1,25,16777215,1700000000,0,fixture,1\">missing root close</d>"
        val (instance, _) = candidate { _, url ->
            when {
                url.contains("/x/web-interface/view?") -> json(JSONObject().put("code", 0).put("data", video()))
                url.contains("/x/v2/dm/web/seg.so?") -> Triple(200, emptyMap(), ByteArray(0))
                url == "https://comment.bilibili.com/24680.xml" -> Triple(200, emptyMap(), xmlBody.toByteArray())
                else -> error("Unexpected danmaku fixture request: ${url.substringBefore('?')}")
            }
        }
        try {
            val provider = PluginVideo(instance)
            val episodeVid = PluginVideo.epVid("com.cue.bilibili", "BV1234567890", "24680")
            val malformed = provider.danmaku(episodeVid)
            assertTrue(malformed.items.isEmpty())
            assertTrue(malformed.error.isNotEmpty())

            xmlBody = "<i>" + " ".repeat(8 * 1024 * 1024 + 1) + "</i>"
            val oversized = provider.danmaku(episodeVid)
            assertTrue(oversized.items.isEmpty())
            assertTrue(oversized.error.isNotEmpty())
        } finally {
            instance.close()
        }
    }

    private fun poll(instance: PluginInstance, token: String = qrToken): JSONObject =
        instance.call("authQrPoll", JSONObject().put("token", token)) as JSONObject

    private fun candidate(
        fixture: (String, String) -> Triple<Int, Map<String, String>, ByteArray>,
    ): Pair<PluginInstance, MutableList<String>> {
        val source = javaClass.getResourceAsStream("/bilibili-public-dash/main.js")!!.bufferedReader().use { it.readText() }
        val manifest = JSONObject(javaClass.getResourceAsStream("/bilibili-public-dash/manifest.json")!!.bufferedReader().use { it.readText() })
        val bundle = PluginBundle.parse(JSONObject().put("manifest", manifest).put("files", JSONObject().put("main.js", source)).toString())
        assertEquals(emptyList<String>(), bundle.manifest.problems())
        val logs = ArrayList<String>()
        val host = PluginHost(bundle.manifest, Files.createTempDirectory("bilibili-auth-quality-danmaku").toFile(), log = { logs += it })
        host.fixture = fixture
        return PluginInstance(bundle, host, ::GraalPluginEngine) to logs
    }

    private fun productionHttpCandidate(): Pair<PluginInstance, PluginHost> {
        val source = javaClass.getResourceAsStream("/bilibili-public-dash/main.js")!!.bufferedReader().use { it.readText() }
            .replace("https://api.bilibili.com", "http://api.bilibili.com")
            .replace("https://comment.bilibili.com", "http://comment.bilibili.com")
        val manifest = JSONObject(javaClass.getResourceAsStream("/bilibili-public-dash/manifest.json")!!.bufferedReader().use { it.readText() })
        manifest.getJSONObject("integrity").getJSONObject("files")
            .put("main.js", PluginManifest.fileHash(source.toByteArray(Charsets.UTF_8)))
        val bundle = PluginBundle.parse(JSONObject().put("manifest", manifest).put("files", JSONObject().put("main.js", source)).toString())
        assertEquals(emptyList<String>(), bundle.manifest.problems())
        val host = PluginHost(bundle.manifest, Files.createTempDirectory("bilibili-production-http").toFile())
        return PluginInstance(bundle, host, ::GraalPluginEngine) to host
    }

    private fun nav(loggedIn: Boolean): JSONObject = JSONObject()
        .put("isLogin", loggedIn)
        .put("mid", if (loggedIn) 24680 else JSONObject.NULL)
        .put("uname", if (loggedIn) "synthetic account" else JSONObject.NULL)
        .put("wbi_img", JSONObject()
            .put("img_url", "https://i0.hdslb.com/bfs/wbi/0123456789abcdef0123456789abcdef.png")
            .put("sub_url", "https://i0.hdslb.com/bfs/wbi/fedcba9876543210fedcba9876543210.png"))

    private fun video(): JSONObject = JSONObject()
        .put("bvid", "BV1234567890")
        .put("title", "synthetic test video")
        .put("rights", JSONObject())
        .put("duration", 360)
        .put("pages", JSONArray().put(JSONObject().put("cid", 24680).put("page", 1).put("from", "vupload").put("duration", 360)))

    private fun mp4Quality(quality: Int, accepted: List<Int>): JSONObject {
        val rows = JSONArray()
        accepted.forEach(rows::put)
        return JSONObject()
            .put("quality", quality)
            .put("accept_quality", rows)
            .put("format", "mp4")
            .put("durl", JSONArray().put(JSONObject()
                .put("url", "https://upos-sz-mirrorhw.bilivideo.com/synthetic-$quality.mp4?sig=fixture")
                .put("backup_url", JSONArray())))
    }

    private fun streamNames(streams: JSONArray): List<String> =
        (0 until streams.length()).map { streams.getJSONObject(it).getString("name") }

    private fun json(body: JSONObject): Triple<Int, Map<String, String>, ByteArray> =
        Triple(200, mapOf("content-type" to "application/json"), body.toString().toByteArray())

    private fun protobufSegment(progressMs: Long, mode: Long, color: Long, text: String): ByteArray {
        val element = bytes(
            protoVarint(2, progressMs),
            protoVarint(3, mode),
            protoVarint(5, color),
            protoBytes(7, text.toByteArray(Charsets.UTF_8)),
        )
        return protoBytes(1, element)
    }

    private fun protoVarint(field: Long, value: Long): ByteArray =
        bytes(varint((field shl 3)), varint(value))

    private fun protoBytes(field: Long, payload: ByteArray): ByteArray =
        bytes(varint((field shl 3) or 2L), varint(payload.size.toLong()), payload)

    private fun varint(value: Long): ByteArray {
        var remaining = value
        val output = ByteArrayOutputStream()
        while (remaining >= 128) {
            output.write(((remaining and 127) or 128).toInt())
            remaining = remaining ushr 7
        }
        output.write(remaining.toInt())
        return output.toByteArray()
    }

    private fun bytes(vararg parts: ByteArray): ByteArray = ByteArrayOutputStream().apply {
        parts.forEach(::write)
    }.toByteArray()

    private class GraalPluginEngine : PluginEngine {
        private val context = Context.newBuilder("js")
            .option("engine.WarnInterpreterOnly", "false")
            .allowHostAccess(HostAccess.ALL)
            .allowHostClassLookup { false }
            .build()

        override fun install(hostRaw: (String, String) -> String?) {
            context.getBindings("js").putMember("__hostRaw", ProxyExecutable { args ->
                hostRaw(args[0].asString(), args[1].asString())
            })
        }

        override fun eval(src: String, name: String): Any? {
            val value = context.eval("js", src)
            return when {
                value.isNull -> null
                value.isString -> value.asString()
                value.isBoolean -> value.asBoolean()
                value.fitsInInt() -> value.asInt()
                value.fitsInLong() -> value.asLong()
                value.fitsInDouble() -> value.asDouble()
                else -> value.toString()
            }
        }

        override fun close() = context.close()
    }
}
