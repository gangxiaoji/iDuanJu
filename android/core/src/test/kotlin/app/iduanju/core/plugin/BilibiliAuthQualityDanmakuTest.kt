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

    @Test fun loggedInRegularAccountGets1080pFromWbiDashTracksNotMp4QualityMetadata() {
        val requests = ArrayList<String>()
        val lowAccepted = listOf(64, 16)
        val highAccepted = listOf(112, 80, 64, 16)
        val (instance, logs) = candidate { _, url ->
            requests += url
            when {
                url.contains("/x/web-interface/view?") -> json(JSONObject().put("code", 0).put("data", video()))
                url.contains("/x/web-interface/nav") -> json(JSONObject().put("code", 0).put("data", nav(true)))
                url.contains("/x/player/playurl?") || url.contains("/x/player/wbi/playurl?") -> {
                    val request = url.toHttpUrlOrNull()!!
                    val requested = request.queryParameter("qn")!!.toInt()
                    val fnval = request.queryParameter("fnval")!!.toInt()
                    val html5HighQuality = request.queryParameter("platform") == "html5" && request.queryParameter("high_quality") == "1"
                    assertTrue("fixture supports only mutually exclusive MP4 fnval=1 or DASH fnval=16", fnval == 1 || fnval == 16)
                    if (fnval == 16) {
                        val supportedDashRequest = request.encodedPath == "/x/player/wbi/playurl" && request.queryParameter("platform") != "html5"
                        if (!supportedDashRequest) {
                            json(JSONObject().put("code", 0).put("data", JSONObject()
                                .put("quality", 64).put("accept_quality", JSONArray().put(64).put(16)).put("format", "mp4720")))
                        } else {
                            val accepted = if (requested == 80) highAccepted else lowAccepted
                            val videoIds = if (requested == 80) listOf(80, 64) else listOf(64)
                            json(JSONObject().put("code", 0).put("data", dashQuality(64, accepted, videoIds, "mp4720")))
                        }
                    } else {
                        val accepted = if (html5HighQuality) highAccepted else lowAccepted
                        val quality = if (requested in lowAccepted) requested else 64
                        val format = if (quality == 64) "mp4720" else "mp4"
                        json(JSONObject().put("code", 0).put("data", mp4Quality(quality, accepted, format)))
                    }
                }
                else -> error("Unexpected playback fixture request: ${url.substringBefore('?')}")
            }
        }
        try {
            val result = instance.call("play", JSONObject().put("id", "BV1234567890").put("episodeId", "24680")) as JSONObject
            val streams = result.getJSONArray("streams")
            assertEquals(listOf("1080P 高清", "720P 高清", "360P 流畅"), streamNames(streams))
            val wbiDash80 = requests.mapNotNull { it.toHttpUrlOrNull() }.firstOrNull {
                it.encodedPath == "/x/player/wbi/playurl" && it.queryParameter("qn") == "80" && it.queryParameter("fnval") == "16"
            }
            assertTrue("play() must request qn=80 DASH through WBI", wbiDash80 != null)
            assertEquals(null, wbiDash80?.queryParameter("platform"))
            assertEquals(null, wbiDash80?.queryParameter("high_quality"))
            assertFalse("HTML5 must never be combined with DASH fnval=16", requests.mapNotNull { it.toHttpUrlOrNull() }.any {
                it.queryParameter("fnval") == "16" && it.queryParameter("platform") == "html5"
            })
            assertTrue("a real qn=80 DASH representation must be retained despite quality=64/format=mp4720", logs.any {
                it.contains("endpoint=wbi") && it.contains("qn=80, fnval=16") && it.contains("platform=web, high_quality=0") &&
                    it.contains("quality=64, accept_quality=112,80,64,16, format=mp4720, compatible=true")
            })
        } finally {
            instance.close()
        }
    }

    @Test fun mp4720OnlyResponseDoesNotInvent1080pFromAcceptQuality() {
        val requests = ArrayList<String>()
        val lowAccepted = listOf(64, 16)
        val highAccepted = listOf(112, 80, 64, 16)
        val (instance, logs) = candidate { _, url ->
            requests += url
            when {
                url.contains("/x/web-interface/view?") -> json(JSONObject().put("code", 0).put("data", video()))
                url.contains("/x/web-interface/nav") -> json(JSONObject().put("code", 0).put("data", nav(true)))
                url.contains("/x/player/playurl?") || url.contains("/x/player/wbi/playurl?") -> {
                    val request = url.toHttpUrlOrNull()!!
                    val requested = request.queryParameter("qn")!!.toInt()
                    val fnval = request.queryParameter("fnval")!!.toInt()
                    val html5HighQuality = request.queryParameter("platform") == "html5" && request.queryParameter("high_quality") == "1"
                    val accepted = if (html5HighQuality) highAccepted else lowAccepted
                    assertTrue("fixture supports only mutually exclusive MP4 fnval=1 or DASH fnval=16", fnval == 1 || fnval == 16)
                    if (fnval == 16) {
                        // This endpoint combination is unsupported and must not be treated as a DASH response.
                        if (request.queryParameter("platform") == "html5") {
                            return@candidate json(JSONObject().put("code", 0).put("data", JSONObject()
                                .put("quality", 64).put("accept_quality", JSONArray().put(64).put(16)).put("format", "mp4720")))
                        }
                        json(JSONObject().put("code", 0).put("data", JSONObject()
                            .put("quality", 64).put("accept_quality", JSONArray().put(112).put(80).put(64).put(16)).put("format", "mp4720")))
                    } else {
                        val quality = if (requested in lowAccepted) requested else 64
                        val format = if (quality == 64) "mp4720" else "mp4"
                        json(JSONObject().put("code", 0).put("data", mp4Quality(quality, accepted, format)))
                    }
                }
                else -> error("Unexpected playback fixture request: ${url.substringBefore('?')}")
            }
        }
        try {
            val result = instance.call("play", JSONObject().put("id", "BV1234567890").put("episodeId", "24680")) as JSONObject
            assertEquals(listOf("720P 高清", "360P 流畅"), streamNames(result.getJSONArray("streams")))
            assertFalse(streamNames(result.getJSONArray("streams")).any { it.startsWith("1080P") })
            val requestUrls = requests.mapNotNull { it.toHttpUrlOrNull() }
            val dash80Index = requestUrls.indexOfFirst { it.queryParameter("qn") == "80" && it.queryParameter("fnval") == "16" }
            val html5Mp4Index = requestUrls.indexOfFirst {
                it.queryParameter("qn") == "80" && it.queryParameter("fnval") == "1" &&
                    it.queryParameter("platform") == "html5" && it.queryParameter("high_quality") == "1"
            }
            assertTrue("the DASH probe must precede a separate HTML5 MP4 fallback", dash80Index >= 0 && html5Mp4Index > dash80Index)
            assertFalse("HTML5 must never be combined with DASH fnval=16", requestUrls.any {
                it.queryParameter("fnval") == "16" && it.queryParameter("platform") == "html5"
            })
            assertTrue("DASH qn=80 must be WBI without an HTML5 platform override", requestUrls.any {
                it.encodedPath == "/x/player/wbi/playurl" && it.queryParameter("qn") == "80" &&
                    it.queryParameter("fnval") == "16" && it.queryParameter("platform") == null
            })
            assertTrue("HTML5 fallback must request MP4 fnval=1", requestUrls.any {
                it.queryParameter("qn") == "80" && it.queryParameter("fnval") == "1" && it.queryParameter("platform") == "html5"
            })
            assertTrue("the MP4 fallback must use fnval=1 and honor returned quality=64", logs.any {
                it.contains("endpoint=wbi") && it.contains("qn=80, fnval=1") && it.contains("platform=html5, high_quality=1") &&
                    it.contains("quality=64, accept_quality=112,80,64,16, format=mp4720, compatible=true")
            })
        } finally {
            instance.close()
        }
    }

    @Test fun failedWbiDashRequestsContinueToFnval1Mp4Fallback() {
        val requests = ArrayList<String>()
        val lowAccepted = listOf(64, 16)
        val highAccepted = listOf(112, 80, 64, 16)
        val (instance, logs) = candidate { _, url ->
            requests += url
            when {
                url.contains("/x/web-interface/view?") -> json(JSONObject().put("code", 0).put("data", video()))
                url.contains("/x/web-interface/nav") -> json(JSONObject().put("code", 0).put("data", nav(true)))
                url.contains("/x/player/wbi/playurl?") -> {
                    val request = url.toHttpUrlOrNull()!!
                    val requested = request.queryParameter("qn")!!.toInt()
                    val fnval = request.queryParameter("fnval")!!.toInt()
                    if (fnval == 16) {
                        Triple(503, mapOf("content-type" to "application/json"), "DASH temporarily unavailable".toByteArray())
                    } else {
                        assertEquals("MP4 fallback must use fnval=1", 1, fnval)
                        val html5HighQuality = request.queryParameter("platform") == "html5" && request.queryParameter("high_quality") == "1"
                        val accepted = if (html5HighQuality) highAccepted else lowAccepted
                        val quality = if (requested in lowAccepted) requested else 64
                        val format = if (quality == 64) "mp4720" else "mp4"
                        json(JSONObject().put("code", 0).put("data", mp4Quality(quality, accepted, format)))
                    }
                }
                else -> error("Unexpected playback fixture request: ${url.substringBefore('?')}")
            }
        }
        try {
            val result = instance.call("play", JSONObject().put("id", "BV1234567890").put("episodeId", "24680")) as JSONObject
            assertEquals(listOf("720P 高清", "360P 流畅"), streamNames(result.getJSONArray("streams")))
            val requestUrls = requests.mapNotNull { it.toHttpUrlOrNull() }
            val dashRequests = requestUrls.filter { it.encodedPath == "/x/player/wbi/playurl" && it.queryParameter("fnval") == "16" }
            assertEquals("both the initial and qn=80 WBI DASH requests should be attempted", listOf("127", "80"), dashRequests.map { it.queryParameter("qn") })
            assertTrue("a WBI qn=80 MP4 request must follow DASH failures", requestUrls.any {
                it.encodedPath == "/x/player/wbi/playurl" && it.queryParameter("qn") == "80" && it.queryParameter("fnval") == "1"
            })
            assertTrue("HTML5 high quality fallback remains MP4-only", requestUrls.any {
                it.queryParameter("qn") == "80" && it.queryParameter("fnval") == "1" &&
                    it.queryParameter("platform") == "html5" && it.queryParameter("high_quality") == "1"
            })
            assertFalse("HTML5 must never be combined with DASH fnval=16", requestUrls.any {
                it.queryParameter("fnval") == "16" && it.queryParameter("platform") == "html5"
            })
            assertTrue("the failed qn=80 DASH probe should be followed by the logged MP4 fallback", logs.any {
                it.contains("endpoint=wbi") && it.contains("qn=80, fnval=1") && it.contains("platform=web, high_quality=0")
            })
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

    private fun mp4Quality(quality: Int, accepted: List<Int>, format: String = "mp4"): JSONObject {
        val rows = JSONArray()
        accepted.forEach(rows::put)
        return JSONObject()
            .put("quality", quality)
            .put("accept_quality", rows)
            .put("format", format)
            .put("durl", JSONArray().put(JSONObject()
                .put("url", "https://upos-sz-mirrorhw.bilivideo.com/synthetic-$quality.mp4?sig=fixture")
                .put("backup_url", JSONArray())))
    }

    private fun dashQuality(quality: Int, accepted: List<Int>, videoIds: List<Int>, format: String): JSONObject {
        val acceptedRows = JSONArray()
        accepted.forEach(acceptedRows::put)
        val videos = JSONArray()
        videoIds.forEach { id ->
            val height = if (id == 80) 1080 else 720
            val width = if (height == 1080) 1920 else 1280
            videos.put(JSONObject()
                .put("id", id)
                .put("baseUrl", "https://upos-sz-mirrorhw.bilivideo.com/dash-video-$id.m4s?sig=fixture")
                .put("backupUrl", JSONArray().put("https://upos-sz-mirrorhw.bilivideo.com/dash-video-mirror-$id.m4s?sig=fixture"))
                .put("mimeType", "video/mp4")
                .put("codecs", "avc1.640028")
                .put("bandwidth", if (height == 1080) 5_000_000 else 2_000_000)
                .put("width", width)
                .put("height", height)
                .put("frameRate", "29.970")
                .put("SegmentBase", JSONObject().put("Initialization", "0-821").put("indexRange", "822-1500")))
        }
        val audio = JSONObject()
            .put("id", 30280)
            .put("baseUrl", "https://upos-sz-mirrorhw.bilivideo.com/dash-audio.m4s?sig=fixture")
            .put("backupUrl", JSONArray().put("https://upos-sz-mirrorhw.bilivideo.com/dash-audio-mirror.m4s?sig=fixture"))
            .put("mimeType", "audio/mp4")
            .put("codecs", "mp4a.40.2")
            .put("bandwidth", 192_000)
            .put("SegmentBase", JSONObject().put("Initialization", "0-800").put("indexRange", "801-1400"))
        return JSONObject()
            .put("quality", quality)
            .put("accept_quality", acceptedRows)
            .put("accept_description", JSONArray().put("1080P 高清").put("720P 高清").put("360P 流畅"))
            .put("format", format)
            .put("dash", JSONObject().put("duration", 360.0).put("minBufferTime", 1.5)
                .put("video", videos).put("audio", JSONArray().put(audio)))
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
