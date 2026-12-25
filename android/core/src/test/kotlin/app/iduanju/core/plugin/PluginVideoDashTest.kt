package app.iduanju.core.plugin

import app.iduanju.core.hongguo.HGEpisode
import app.iduanju.core.hongguo.HGSeries
import app.iduanju.core.hongguo.HGStreamKind
import app.iduanju.core.util.NetGuard
import app.iduanju.core.util.ProviderException
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.graalvm.polyglot.Context
import org.graalvm.polyglot.HostAccess
import org.graalvm.polyglot.proxy.ProxyExecutable
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Test
import java.nio.file.Files

class PluginVideoDashTest {
    private val manifest = """{
        "schema":1,"id":"com.cue.bilibili","name":"DASH fixture","version":"1.0.0",
        "author":{"name":"local test"},"type":"video","adult":false,"minAppVersion":"1.0","entry":"main.js",
        "permissions":{"http":["*.example.net"],"media":["*.example.net"]},
        "capabilities":["home","detail","play"]
    }"""

    @After fun resetDnsFixture() {
        NetGuard.resolverOverride = null
    }

    @Test fun playOutputUsesStructuredDualTrackDashForAllValidResolutionsAndRetainsMp4Fallback() {
        val fixture = fixture()
        val inst = instance(fixture)
        try {
            val result = PluginVideo(inst).resolve(
                HGEpisode(1, PluginVideo.epVid(inst.bundle.manifest.id, "series", "episode"), page = "default"),
            )
            assertEquals(3, result.streams.size)
            val dashStreams = result.streams.filter { it.kind == HGStreamKind.dash }
            assertEquals(2, dashStreams.size)
            assertTrue(dashStreams.all { it.dash?.video != null && it.dash?.audio != null })
            assertEquals(setOf(720, 1080), dashStreams.map { it.dash!!.video.height }.toSet())
            assertEquals("29.970", dashStreams.single { it.dash!!.video.height == 1080 }.dash!!.video.frameRate)
            assertTrue(dashStreams.single { it.dash!!.video.height == 720 }.quality!!.contains("720P HEVC"))
            assertTrue(result.streams.none {
                it.kind == HGStreamKind.mp4Clear && it.quality!!.contains("720P HEVC") && it.dash == null
            })
            assertTrue(result.streams.any { it.kind == HGStreamKind.mp4Clear && it.quality == "720P MP4 fallback" })
            assertTrue(result.streams.none { it.quality == "Missing audio track" || it.quality == "Invalid frame rate" })
        } finally {
            inst.close()
        }
    }

    @Test fun detailRecommendationsStayIndependentFromNestedListItems() {
        val output = JSONObject()
            .put("title", "当前视频详情")
            .put("mode", "list")
            .put("items", JSONArray().put(JSONObject().put("id", "nested-1").put("title", "二级列表条目")))
            .put("recommendations", JSONArray()
                .put(JSONObject().put("id", "current").put("title", "当前视频"))
                .put(JSONObject().put("id", "related-1").put("title", "相关推荐甲").put("author", "推荐作者").put("remarks", "2:05").put("playCount", 23456))
                .put(JSONObject().put("id", "related-1").put("title", "重复推荐"))
                .put(JSONObject().put("id", "related-2").put("title", "相关推荐乙")))
        val inst = instance(output)
        try {
            val currentSid = PluginVideo.sid("com.cue.bilibili", "current")
            val detail = PluginVideo(inst).detail(currentSid)
            assertEquals(listOf("二级列表条目"), detail.nestedItems.map { it.title })
            assertEquals(listOf("相关推荐甲", "相关推荐乙"), detail.recommendations.map { it.title })
            assertEquals(PluginVideo.sid("com.cue.bilibili", "related-1"), detail.recommendations.first().seriesId)
            assertEquals("推荐作者", detail.recommendations.first().author)
            assertEquals("2:05", detail.recommendations.first().subtitle)
            assertEquals(23456L, detail.recommendations.first().playCount)
        } finally {
            inst.close()
        }
    }

    @Test fun detailWithoutCoverFallsBackToCachedSeriesHint() {
        // Boss 1.1.2 report: a plugin whose detail JSON omits cover (title and
        // episodes still load) showed a blank poster after restart; the cached
        // listing series for the same sid carries the cover.
        val output = JSONObject()
            .put("title", "无封面详情剧")
            .put("episodes", JSONArray().put(JSONObject().put("id", "ep1").put("name", "第1集")))
        val inst = instance(output)
        try {
            val plugin = PluginVideo(inst)
            val sid = PluginVideo.sid("com.cue.bilibili", "hinted")
            val withHint = plugin.detail(
                HGSeries(seriesId = sid, title = "无封面详情剧", cover = "https://media.example.net/hint-cover.jpg"),
            )
            assertEquals("https://media.example.net/hint-cover.jpg", withHint.cover)
            val otherSid = PluginVideo.sid("com.cue.bilibili", "unhinted")
            assertEquals("", plugin.detail(otherSid).cover)
        } finally {
            inst.close()
        }
    }

    @Test fun realLocalCandidateExecutesAndItsDashesPassThroughHostAdapter() {
        val (result, logs) = runLocalCandidate(missingAudio = false)
        val dashes = result.streams.filter { it.kind == HGStreamKind.dash }
        assertEquals("every valid advertised representation keeps its audio track", 2, dashes.size)
        assertEquals(setOf(80, 64), dashes.map { it.dash!!.video.id }.toSet())
        assertEquals(setOf(720, 1080), dashes.map { it.dash!!.video.height }.toSet())
        assertTrue(dashes.all { it.dash!!.audio.id == 30280 })
        assertTrue("accepted candidates share a positive in-process resolve ID", dashes.map { it.dashResolveId }.distinct().single()!! > 0)
        assertTrue(dashes.any { it.dash!!.video.height == 1080 && it.dash!!.video.frameRate == "29.970" })
        assertTrue(result.streams.none { it.kind == HGStreamKind.mp4Clear && it.quality == "720P 高清" })
        assertTrue(result.streams.any { it.kind == HGStreamKind.mp4Clear && it.quality == "480P 清晰" })
        assertTrue(result.streams.none { it.quality == "32P invalid" })
        assertTrue("candidate logs must omit signed media URLs", logs.none { it.contains("signed-test-value") })
        assertTrue("the initial request must explicitly ask for DASH", logs.any {
            it.contains("play() api: endpoint=legacy") && it.contains("qn=127, fnval=16")
        })
        assertTrue("duplicate quality keeps first source and records both probes", logs.any {
            it.contains("play() stream:") && it.contains("quality=80") && it.contains("source_qn=127") && it.contains("probe_qns=127,80")
        })
        assertTrue("host logs retain the same source and representation IDs", logs.any {
            it.contains("host_candidate accepted") && it.contains("candidate_quality_id=80") && it.contains("source_qn=127") &&
                it.contains("video_rep_id=80") && it.contains("audio_rep_id=30280")
        })
        assertTrue("the old MP4/4K mask is not a DASH request", logs.none { it.contains("fnval=129") })
    }

    @Test fun realLocalCandidateDropsDashWithoutAudioAndKeepsMp4Fallback() {
        val (result, _) = runLocalCandidate(missingAudio = true)
        assertTrue(result.streams.none { it.kind == HGStreamKind.dash })
        assertTrue(result.streams.any { it.kind == HGStreamKind.mp4Clear && it.quality == "720P 高清" && it.dash == null })
        assertTrue(result.streams.any { it.kind == HGStreamKind.mp4Clear && it.quality == "480P 清晰" })
    }

    @Test fun ordinaryStreamsAllowAnyHostIpAndDnsAnswerWhileKeepingUrlRules() {
        val playableOutput = JSONObject().put("streams", JSONArray().put(JSONObject()
            .put("url", "https://media-fakeip.production.test/video.mp4").put("format", "mp4")))
        val playable = productionInstance("com.example.ordinary", playableOutput)
        try {
            NetGuard.resolverOverride = { host ->
                assertEquals("media-fakeip.production.test", host)
                listOf("198.18.3.175")
            }
            val ep = HGEpisode(1, PluginVideo.epVid("com.example.ordinary", "series", "episode"))
            val resolved = PluginVideo(playable).resolve(ep)
            assertEquals("https://media-fakeip.production.test/video.mp4", resolved.url)
            assertEquals(1, resolved.streams.size)
        } finally {
            playable.close()
        }

        val empty = productionInstance("com.example.empty", JSONObject().put("streams", JSONArray()))
        try {
            val error = resolveError(empty, "com.example.empty")
            assertTrue(error, error.contains("play() 未返回流地址"))
        } finally {
            empty.close()
        }

        val privateDnsOutput = JSONObject().put("streams", JSONArray().put(JSONObject()
            .put("url", "https://media-private.production.test/video.mp4").put("format", "mp4")))
        val privateDns = productionInstance("com.example.private-dns", privateDnsOutput)
        try {
            NetGuard.resolverOverride = { host ->
                assertEquals("media-private.production.test", host)
                listOf("192.168.1.12")
            }
            assertEquals("https://media-private.production.test/video.mp4",
                PluginVideo(privateDns).resolve(HGEpisode(1, PluginVideo.epVid("com.example.private-dns", "series", "episode"))).url)
        } finally {
            privateDns.close()
        }

        for (url in listOf(
            "https://192.168.1.12/video.mp4",
            "https://[::1]/video.mp4",
            "https://not-declared.example/video.mp4",
        )) {
            val instance = productionInstance("com.example.address", JSONObject().put("streams", JSONArray().put(JSONObject()
                .put("url", url).put("format", "mp4"))))
            try {
                assertEquals(url, PluginVideo(instance).resolve(HGEpisode(1, PluginVideo.epVid("com.example.address", "series", "episode"))).url)
            } finally {
                instance.close()
            }
        }

        for (url in listOf("http://media.example.test/video.mp4", "https://user:pass@media.example.test/video.mp4", "https://media.example.test:8443/video.mp4")) {
            val instance = productionInstance("com.example.invalid-url", JSONObject().put("streams", JSONArray().put(JSONObject()
                .put("url", url).put("format", "mp4"))))
            try {
                assertTrue(resolveError(instance, "com.example.invalid-url").contains("流地址被宿主校验拒绝"))
            } finally {
                instance.close()
            }
        }
    }

    @Test fun structuredDashAdaptationIsAvailableToAnyPluginIdWithoutPerPluginAppRouting() {
        for (pluginId in listOf("com.example.generic-dash", "org.community.second-source")) {
            val dash = JSONObject(fixture().getJSONArray("streams").getJSONObject(0).toString())
            dash.remove("url")
            val instance = productionInstance(pluginId, JSONObject().put("streams", JSONArray().put(dash)))
            try {
                val result = PluginVideo(instance).resolve(
                    HGEpisode(1, PluginVideo.epVid(pluginId, "series", "episode")),
                )
                val stream = result.streams.single()
                assertEquals("$pluginId is recognized from the declared protocol", HGStreamKind.dash, stream.kind)
                assertNotNull("video representation is parsed", stream.dash?.video)
                assertNotNull("audio representation is parsed", stream.dash?.audio)
                assertEquals("the video track supplies the playback address", stream.dash!!.video.url, stream.url)
            } finally {
                instance.close()
            }
        }
    }

    @Test fun genericStructuredDashRejectsAnInvalidPairInsteadOfDowngradingToVideoOnly() {
        val dash = JSONObject(fixture().getJSONArray("streams").getJSONObject(0).toString())
            .put("url", "https://media.example.net/video-only-fallback.mp4")
        dash.getJSONObject("dash").remove("audio")
        val instance = productionInstance("com.example.invalid-dash", JSONObject().put("streams", JSONArray().put(dash)))
        try {
            val error = resolveError(instance, "com.example.invalid-dash")
            assertTrue("a malformed dual-track declaration must not silently become MP4", error.contains("流地址被宿主校验拒绝"))
        } finally {
            instance.close()
        }
    }

    @Test fun missingOrNullDashObjectRejectsTheDashCandidateButKeepsAnExplicitMp4Fallback() {
        for (dashIsNull in listOf(false, true)) {
            val malformedDash = JSONObject()
                .put("name", "Malformed DASH")
                .put("format", "dash")
                .put("url", "https://media.example.net/malformed-as-mp4.mp4")
            if (dashIsNull) malformedDash.put("dash", JSONObject.NULL)
            val fallback = JSONObject()
                .put("name", "MP4 fallback")
                .put("format", "mp4")
                .put("url", "https://media.example.net/fallback.mp4")
            val hlsFallback = JSONObject()
                .put("name", "HLS fallback")
                .put("format", "hls")
                .put("url", "https://media.example.net/fallback.m3u8")
            val pluginId = "com.example.missing-dash-$dashIsNull"
            val instance = productionInstance(
                pluginId,
                JSONObject().put("streams", JSONArray().put(malformedDash).put(fallback).put(hlsFallback)),
            )
            try {
                val resolved = PluginVideo(instance).resolve(
                    HGEpisode(1, PluginVideo.epVid(pluginId, "series", "episode")),
                )
                assertEquals("malformed DASH must not be accepted as MP4", "https://media.example.net/fallback.mp4", resolved.url)
                assertEquals(listOf("MP4 fallback", "HLS fallback"), resolved.streams.map { it.quality })
                assertEquals(listOf(HGStreamKind.mp4Clear, HGStreamKind.hls), resolved.streams.map { it.kind })
            } finally {
                instance.close()
            }
        }
    }

    @Test fun genericStructuredDashDoesNotFilterHostOrIpAddressCategories() {
        val stream = bilibiliDashStream(1080).apply {
            getJSONObject("dash").getJSONObject("video").put("baseUrl", "https://192.168.1.20/video.m4s")
            getJSONObject("dash").getJSONObject("audio").put("baseUrl", "https://[::1]/audio.m4s")
        }
        val instance = productionInstance("org.community.ip-literal-source", JSONObject().put("streams", JSONArray().put(stream)))
        try {
            NetGuard.resolverOverride = { listOf("192.168.1.20") }
            val result = PluginVideo(instance).resolve(
                HGEpisode(1, PluginVideo.epVid("org.community.ip-literal-source", "series", "episode")),
            )
            assertEquals(HGStreamKind.dash, result.streams.single().kind)
            assertEquals("https://192.168.1.20/video.m4s", result.streams.single().dash!!.video.url)
            assertEquals("https://[::1]/audio.m4s", result.streams.single().dash!!.audio.url)
        } finally {
            instance.close()
        }
    }

    @Test fun everyBilibiliResolutionUsesStructuredDash() {
        for (height in listOf(720, 1080, 1440)) {
            val instance = productionInstance(
                "com.cue.bilibili",
                JSONObject().put("streams", JSONArray().put(bilibiliDashStream(height))),
            )
            try {
                NetGuard.resolverOverride = { listOf("8.8.8.8") }
                val result = PluginVideo(instance).resolve(
                    HGEpisode(1, PluginVideo.epVid("com.cue.bilibili", "series", "episode")),
                )
                assertEquals("$height must stay on structured DASH with its audio track", HGStreamKind.dash, result.streams.single().kind)
                assertEquals(height, result.streams.single().dash!!.video.height)
                assertNotNull(result.streams.single().dash!!.audio)
            } finally {
                instance.close()
            }
        }
    }

    @Test fun bilibiliDashAllowsArbitraryDnsAnswersAndIpLiteralsForEveryQuality() {
        for (height in listOf(360, 480, 720, 1440)) {
            val instance = productionInstance(
                "com.cue.bilibili",
                JSONObject().put("streams", JSONArray().put(bilibiliDashStream(height))),
            )
            try {
                NetGuard.resolverOverride = { listOf("192.168.1.20") }
                val result = PluginVideo(instance).resolve(
                    HGEpisode(1, PluginVideo.epVid("com.cue.bilibili", "series", "episode")),
                )
                assertEquals("$height accepts arbitrary DNS address categories and keeps its audio track", HGStreamKind.dash, result.streams.single().kind)
                assertEquals(height, result.streams.single().dash!!.video.height)
            } finally {
                instance.close()
            }
        }

        val strict1080 = productionInstance(
            "com.cue.bilibili",
            JSONObject().put("streams", JSONArray().put(bilibiliDashStream(1080))),
        )
        try {
            NetGuard.resolverOverride = { listOf("192.168.1.20") }
            val accepted = PluginVideo(strict1080).resolve(
                HGEpisode(1, PluginVideo.epVid("com.cue.bilibili", "series", "episode")),
            )
            assertEquals("1080p private DNS answer is accepted", 1080, accepted.streams.single().dash!!.video.height)
        } finally {
            strict1080.close()
        }

        val literal = bilibiliDashStream(1080).apply {
            getJSONObject("dash").getJSONObject("video").put("baseUrl", "https://192.168.1.20/video.m4s")
            getJSONObject("dash").getJSONObject("audio").put("baseUrl", "https://[::1]/audio.m4s")
        }
        val literalInstance = productionInstance("com.cue.bilibili", JSONObject().put("streams", JSONArray().put(literal)))
        try {
            val result = PluginVideo(literalInstance).resolve(HGEpisode(1, PluginVideo.epVid("com.cue.bilibili", "series", "episode")))
            assertEquals(1080, result.streams.single().dash!!.video.height)
            assertEquals("https://192.168.1.20/video.m4s", result.streams.single().dash!!.video.url)
        } finally {
            literalInstance.close()
        }
    }

    @Test fun sharedPluginDurationAndBufferLimitsMatchRendererBoundaries() {
        val dashTemplate = JSONObject(fixture().getJSONArray("streams").getJSONObject(0).getJSONObject("dash").toString())
        assertNotNull("renderer minimum duration is accepted", PluginVideo.parseDashInfo(JSONObject(dashTemplate.toString()).put("duration", 0.001), skipDns = true))
        assertNotNull("renderer minimum buffer time is accepted", PluginVideo.parseDashInfo(JSONObject(dashTemplate.toString()).put("minBufferTime", 0.001), skipDns = true))
        assertNotNull(PluginVideo.parseDashInfo(JSONObject(dashTemplate.toString()).put("duration", 7_200.0), skipDns = true))
        assertNotNull(PluginVideo.parseDashInfo(JSONObject(dashTemplate.toString()).put("duration", 86_400.0), skipDns = true))
        assertNull(PluginVideo.parseDashInfo(JSONObject(dashTemplate.toString()).put("duration", 86_400.001), skipDns = true))
        assertNull("sub-millisecond duration is rejected before playback", PluginVideo.parseDashInfo(JSONObject(dashTemplate.toString()).put("duration", 0.0005), skipDns = true))
        assertNull("sub-millisecond buffer time is rejected before playback", PluginVideo.parseDashInfo(JSONObject(dashTemplate.toString()).put("minBufferTime", 0.0005), skipDns = true))
    }

    @Test fun genericDashParserMatchesMpdCodecAndAddressValidation() {
        val template = fixture().getJSONArray("streams").getJSONObject(0).getJSONObject("dash")
        fun copy() = JSONObject(template.toString())

        val incompleteAvc = copy().apply { getJSONObject("video").put("codecs", "avc1") }
        assertNull("a codec rejected by the MPD renderer is rejected during plugin parsing", PluginVideo.parseDashInfo(incompleteAvc, skipDns = true))

        val opusAudio = copy().apply { getJSONObject("audio").put("codecs", "opus") }
        assertNotNull("a codec supported by the MPD renderer is accepted by plugin parsing", PluginVideo.parseDashInfo(opusAudio, skipDns = true))

        val fragmentUrl = copy().apply {
            getJSONObject("video").put("url", "https://video.example.net/video.m4s#fragment")
            getJSONObject("video").remove("backupUrl")
        }
        assertNull("fragmented media URLs cannot pass parsing and fail later during MPD generation", PluginVideo.parseDashInfo(fragmentUrl, skipDns = true))
    }

    @Test fun diagnosticsIdentifyVideoAndAudioFailuresWithoutLeakingUrls() {
        val template = fixture().getJSONArray("streams").getJSONObject(0).getJSONObject("dash")
        fun copy() = JSONObject(template.toString())

        val missingAudio = copy().apply { remove("audio") }
        val audioFailure = PluginVideo.parseDashInfoDiagnostic(missingAudio, skipDns = true)
        assertEquals("audio.track", audioFailure.stage)
        assertEquals("missing", audioFailure.reason)
        assertNull(audioFailure.info)

        val badVideo = copy().apply { getJSONObject("video").put("frameRate", "241") }
        val videoFailure = PluginVideo.parseDashInfoDiagnostic(badVideo, skipDns = true)
        assertEquals("video.track.frame_rate", videoFailure.stage)
        assertNull(videoFailure.info)

        val unsafeAudio = copy().apply { getJSONObject("audio").put("url", "http://audio.example.net/a?token=private-test-value") }
        val urlFailure = PluginVideo.parseDashInfoDiagnostic(unsafeAudio, skipDns = true)
        assertEquals("audio.url", urlFailure.stage)
        assertEquals("no_safe_candidates:scheme_not_https", urlFailure.reason)
        assertTrue(!urlFailure.toString().contains("private-test-value"))

        for ((url, reason) in listOf(
            "https://user:secret@audio.example.net/a" to "credentials_present",
            "https://@audio.example.net/a" to "credentials_present",
            "https://:@audio.example.net/a" to "credentials_present",
            "https://audio.example.net:8443/a" to "port_not_allowed",
        )) {
            val invalidUrl = copy().apply { getJSONObject("audio").put("url", url) }
            val diagnostic = PluginVideo.parseDashInfoDiagnostic(invalidUrl, skipDns = true)
            assertTrue(diagnostic.toString(), diagnostic.reason.orEmpty().contains(reason))
        }
    }

    @Test fun urlDiagnosticsKeepScanningAfterRejectedBackupsLikeTheOriginalParser() {
        val dash = JSONObject(fixture().getJSONArray("streams").getJSONObject(0).getJSONObject("dash").toString())
        val video = dash.getJSONObject("video")
        video.put("url", "http://bad.example.net/primary")
        val unsafe = JSONArray()
        repeat(20) { unsafe.put("http://bad.example.net/backup-$it") }
        video.put("backupUrls", unsafe)
        video.put("backup_urls", JSONArray().put("https://safe.example.net/valid"))
        val result = PluginVideo.parseDashInfo(dash, skipDns = true)
        assertEquals("https://safe.example.net/valid", result!!.video.url)
    }

    @Test fun hostRejectionLeavesMp4FallbackAndLogsOnlySafeDiagnosticFields() {
        val rejected = bilibiliDashStream(1080).apply {
            put("qualityId", 80)
            put("dashSourceQn", 127)
            put("dashProbeQns", JSONArray().put(127).put(80))
            getJSONObject("dash").getJSONObject("audio").put("url", "http://audio.example.net/a?sig=private-test-value")
            getJSONObject("dash").getJSONObject("audio").remove("backupUrl")
        }
        val fallback = JSONObject().put("name", "480P fallback").put("format", "mp4")
            .put("url", "https://media.example.net/fallback.mp4?sig=private-test-value")
        val logs = ArrayList<String>()
        val inst = instance(JSONObject().put("streams", JSONArray().put(rejected).put(fallback)), logs)
        try {
            val result = PluginVideo(inst).resolve(HGEpisode(1, PluginVideo.epVid("com.cue.bilibili", "series", "episode")))
            assertEquals(HGStreamKind.mp4Clear, result.streams.single().kind)
            assertTrue(logs.any { it.contains("host_candidate rejected") && it.contains("candidate_quality_id=80") &&
                it.contains("source_qn=127") && it.contains("probe_qns=127,80") && it.contains("stage=audio.url") &&
                it.contains("reason=no_safe_candidates:scheme_not_https") })
            assertTrue(logs.none { it.contains("private-test-value") || it.contains("http://") || it.contains("https://") })
        } finally {
            inst.close()
        }
    }

    @Test fun acceptedDashStreamKeepsOriginalCandidateIndexAfterEarlierHostRejection() {
        val rejected = bilibiliDashStream(1080).apply {
            getJSONObject("dash").getJSONObject("video").put("baseUrl", "http://video.example.net/rejected.m4s?sig=private-test-value")
            getJSONObject("dash").getJSONObject("video").remove("backupUrl")
        }
        val accepted = bilibiliDashStream(720)
        val logs = ArrayList<String>()
        val inst = instance(JSONObject().put("streams", JSONArray().put(rejected).put(accepted)), logs)
        try {
            NetGuard.resolverOverride = { listOf("8.8.8.8") }
            val result = PluginVideo(inst).resolve(HGEpisode(1, PluginVideo.epVid("com.cue.bilibili", "series", "episode")))
            val stream = result.streams.single()

            assertEquals(HGStreamKind.dash, stream.kind)
            assertEquals(1, stream.dashCandidateIndex)
            assertTrue(logs.any { it.contains("host_candidate rejected") && it.contains("index=0") && it.contains("stage=video.url") })
            assertTrue(logs.any { it.contains("host_candidate accepted") && it.contains("index=1") && it.contains("video_rep_id=64") })
            assertTrue(logs.none { it.contains("private-test-value") || it.contains("http://") || it.contains("https://") })
        } finally {
            inst.close()
        }
    }

    private fun runLocalCandidate(missingAudio: Boolean): Pair<app.iduanju.core.hongguo.HGResolvedVideo, List<String>> {
        val source = javaClass.getResourceAsStream("/bilibili-public-dash/main.js")!!.bufferedReader().use { it.readText() }
        val manifestObject = JSONObject(javaClass.getResourceAsStream("/bilibili-public-dash/manifest.json")!!.bufferedReader().use { it.readText() })
        val bundle = PluginBundle.parse(JSONObject().put("manifest", manifestObject).put("files", JSONObject().put("main.js", source)).toString())
        assertEquals(emptyList<String>(), bundle.manifest.problems())
        val logs = ArrayList<String>()
        val host = PluginHost(bundle.manifest, Files.createTempDirectory("bili-dash-candidate").toFile(), log = { logs += it })
        host.fixture = { _, url ->
            val response = when {
                url.contains("/x/web-interface/view?") -> JSONObject().put("code", 0).put("data", JSONObject()
                    .put("bvid", "BV1234567890").put("title", "synthetic DASH test").put("rights", JSONObject())
                    .put("pages", JSONArray().put(JSONObject().put("cid", 24680).put("from", "vupload"))).put("duration", 180))
                url.contains("/x/web-interface/nav") -> JSONObject().put("code", 0).put("data", JSONObject().put("isLogin", false))
                url.contains("/x/player/playurl?") || url.contains("/x/player/wbi/playurl?") -> playbackResponse(url, missingAudio)
                else -> error("Unexpected candidate API request: ${url.substringBefore('?')}")
            }
            Triple(200, mapOf("content-type" to "application/json"), response.toString().toByteArray())
        }
        val instance = PluginInstance(bundle, host, ::GraalPluginEngine)
        try {
            val episode = HGEpisode(1, PluginVideo.epVid(bundle.manifest.id, "BV1234567890", "24680"), page = "Bilibili")
            return PluginVideo(instance).resolve(episode) to logs.toList()
        } finally {
            instance.close()
        }
    }

    private fun playbackResponse(url: String, missingAudio: Boolean): JSONObject {
        val query = url.toHttpUrlOrNull()!!
        val qn = query.queryParameter("qn")!!.toInt()
        val fnval = query.queryParameter("fnval")!!.toInt()
        val accepted = JSONArray().put(80).put(64).put(32)
        if (fnval == 16 && query.queryParameter("platform") == "html5") {
            return JSONObject().put("code", 0).put("data", JSONObject()
                .put("quality", 64).put("accept_quality", accepted).put("format", "mp4720"))
        }
        if (fnval == 16) {
            val video80 = dashVideo(80, 1920, 1080, "29.970")
            val video64 = dashVideo(64, 1280, 720, "30000/1001")
            val invalidVideo32 = dashVideo(32, 852, 480, "0").put("id", 32)
            val audio = if (missingAudio) JSONArray() else JSONArray()
                .put(JSONObject().put("id", 30279).put("baseUrl", "https://upos-sz-mirrorhw.bilivideo.com/unsupported.m4s")
                    .put("mimeType", "text/plain").put("codecs", "unknown").put("bandwidth", 64000)
                    .put("SegmentBase", JSONObject().put("Initialization", "0-800").put("indexRange", "801-1400")))
                .put(dashAudio())
            val dash = JSONObject().put("duration", 180.0).put("minBufferTime", 1.5)
                .put("video", JSONArray().put(video80).put(video64).put(invalidVideo32)).put("audio", audio)
            return JSONObject().put("code", 0).put("data", JSONObject().put("quality", 64).put("accept_quality", accepted)
                .put("accept_description", JSONArray().put("1080P 高清").put("720P 高清").put("480P 清晰"))
                .put("format", "mp4720").put("dash", dash))
        }
        val mp4 = JSONObject().put("url", "https://upos-sz-mirrorhw.bilivideo.com/fallback-$qn.mp4?sig=signed-test-value")
            .put("backup_url", JSONArray().put("https://upos-sz-mirrorhw.bilivideo.com/fallback-mirror-$qn.mp4?sig=signed-test-value"))
        val returnedQuality = if (qn == 80) 64 else qn
        val format = if (returnedQuality == 64) "mp4720" else "mp4"
        return JSONObject().put("code", 0).put("data", JSONObject().put("quality", returnedQuality).put("accept_quality", accepted)
            .put("accept_description", JSONArray().put("1080P 高清").put("720P 高清").put("480P 清晰"))
            .put("format", format).put("durl", JSONArray().put(mp4)))
    }

    private fun dashVideo(id: Int, width: Int, height: Int, frameRate: String) = JSONObject()
        .put("id", id).put("baseUrl", "https://upos-sz-mirrorhw.bilivideo.com/video-$id.m4s?sig=signed-test-value")
        .put("backupUrl", JSONArray().put("https://upos-sz-mirrorhw.bilivideo.com/video-mirror-$id.m4s?sig=signed-test-value"))
        .put("mimeType", "video/mp4").put("codecs", "avc1.640028").put("bandwidth", 1_800_000)
        .put("width", width).put("height", height).put("frameRate", frameRate)
        .put("SegmentBase", JSONObject().put("Initialization", "0-821").put("indexRange", "822-1500"))

    private fun dashAudio() = JSONObject()
        .put("id", 30280).put("baseUrl", "https://upos-sz-mirrorhw.bilivideo.com/audio.m4s?sig=signed-test-value")
        .put("backupUrl", JSONArray().put("https://upos-sz-mirrorhw.bilivideo.com/audio-mirror.m4s?sig=signed-test-value"))
        .put("mimeType", "audio/mp4").put("codecs", "mp4a.40.2").put("bandwidth", 192_000)
        .put("SegmentBase", JSONObject().put("Initialization", "0-800").put("indexRange", "801-1400"))

    private fun bilibiliDashStream(height: Int): JSONObject {
        val width = when (height) {
            720 -> 1280
            1080 -> 1920
            1440 -> 2560
            else -> 1920
        }
        val id = if (height == 1080) 80 else 64
        return JSONObject()
            .put("name", "${height}P DASH")
            .put("url", "https://upos-sz-mirrorhw.bilivideo.com/direct-$height.m4s?sig=signed-test-value")
            .put("format", "dash")
            .put("dash", JSONObject()
                .put("duration", 180.0)
                .put("minBufferTime", 1.5)
                .put("video", dashVideo(id, width, height, "30"))
                .put("audio", dashAudio()))
    }

    private fun fixture(): JSONObject = JSONObject(
        javaClass.getResourceAsStream("/plugin-video/dash-dual-track-play.json")!!.bufferedReader().use { it.readText() },
    )

    private fun instance(output: JSONObject, logs: MutableList<String> = ArrayList()): PluginInstance {
        val bundle = PluginBundle.parse(
            JSONObject()
                .put("manifest", JSONObject(manifest))
                .put("files", JSONObject().put("main.js", "export default { play() {} }"))
                .toString(),
        )
        val host = PluginHost(bundle.manifest, Files.createTempDirectory("dash-plugin-test").toFile(), log = { logs += it })
        // The fixture is local and has no external DNS dependency; production resolve paths remain strict.
        host.fixture = { _, _ -> Triple(200, emptyMap(), ByteArray(0)) }
        return PluginInstance(bundle, host) { FixedOutputEngine(output.toString()) }
    }

    private fun productionInstance(id: String, output: JSONObject): PluginInstance {
        val bundle = PluginBundle.parse(
            JSONObject()
                .put("manifest", JSONObject(manifest).put("id", id))
                .put("files", JSONObject().put("main.js", "export default { play() {} }"))
                .toString(),
        )
        val host = PluginHost(bundle.manifest, Files.createTempDirectory("plugin-resolve-test").toFile())
        return PluginInstance(bundle, host) { FixedOutputEngine(output.toString()) }
    }

    private fun resolveError(instance: PluginInstance, pluginId: String): String = try {
        PluginVideo(instance).resolve(HGEpisode(1, PluginVideo.epVid(pluginId, "series", "episode")))
        throw AssertionError("expected PluginVideo.resolve() to reject the synthetic response")
    } catch (e: ProviderException) {
        e.message.orEmpty()
    }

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

    private class FixedOutputEngine(private val output: String) : PluginEngine {
        override fun install(hostRaw: (String, String) -> String?) = Unit
        override fun eval(src: String, name: String): Any? = when (name) {
            "st.js" -> "ok"
            "r.js" -> output
            else -> null
        }
        override fun close() = Unit
    }
}
