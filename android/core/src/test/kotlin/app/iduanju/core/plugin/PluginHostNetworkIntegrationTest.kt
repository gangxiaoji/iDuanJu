package app.iduanju.core.plugin

import app.iduanju.core.util.NetGuard
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.nio.file.Files

/** Real HTTPS smoke test for the shared plugin host; opt in with -Plive=true. */
class PluginHostNetworkIntegrationTest {
    @Test fun multiplePluginHostsCanReachPublicHttpsEndpointsThroughPinnedGuard() {
        assumeTrue("run with -Plive=true to access public endpoints", System.getProperty("idj.live") == "true")
        NetGuard.resolverOverride = null
        val targets = listOf(
            Triple("com.example.bilibili", setOf("api.bilibili.com", "m.bilibili.com"), "https://api.bilibili.com/x/web-interface/nav"),
            Triple("com.example.bilibili.home", setOf("www.bilibili.com", "m.bilibili.com"), "https://www.bilibili.com/"),
            Triple("com.example.baidu", setOf("www.baidu.com"), "https://www.baidu.com/"),
        )
        for ((pluginId, allowedHosts, url) in targets) {
            val manifest = PluginManifest.decode(
                JSONObject()
                    .put("schema", 1)
                    .put("id", pluginId)
                    .put("name", "Network smoke test")
                    .put("version", "1.0.0")
                    .put("author", JSONObject().put("name", "test"))
                    .put("type", "video")
                    .put("adult", false)
                    .put("minAppVersion", "1.0")
                    .put("entry", "main.js")
                    .put("permissions", JSONObject().put("http", JSONArray().apply { allowedHosts.forEach(::put) }))
                    .put("capabilities", JSONArray().put("detail").put("play"))
                    .toString(),
            )
            assertTrue("manifest invalid for $pluginId: ${manifest.problems()}", manifest.problems().isEmpty())
            val host = PluginHost(manifest, Files.createTempDirectory("plugin-network-smoke").toFile())
            val response = JSONObject(
                host.handle("http.request", JSONObject().put("url", url).put("timeout", 15_000).toString())!!,
            )
            val status = response.getInt("status")
            assertTrue("$pluginId request to $allowedHosts returned HTTP $status", status in 200..399)
            val responseHost = response.getString("url").removePrefix("https://").substringBefore('/')
            assertTrue("response host $responseHost must be explicitly allowed", responseHost in allowedHosts)
        }
    }

    @Test fun readingSnssdkHttpsTransportPassesPluginHostGuard() {
        assumeTrue("run with -Plive=true to access public endpoints", System.getProperty("idj.live") == "true")
        NetGuard.resolverOverride = null
        val hostName = "reading.snssdk.com"
        val manifest = PluginManifest.decode(
            JSONObject()
                .put("schema", 1)
                .put("id", "com.example.reading-network")
                .put("name", "Reading network smoke test")
                .put("version", "1.0.0")
                .put("author", JSONObject().put("name", "test"))
                .put("type", "video")
                .put("adult", false)
                .put("minAppVersion", "1.0")
                .put("entry", "main.js")
                .put("permissions", JSONObject().put("http", JSONArray().put(hostName)))
                .put("capabilities", JSONArray().put("detail").put("play"))
                .toString(),
        )
        assertTrue("manifest invalid: ${manifest.problems()}", manifest.problems().isEmpty())
        val pluginHost = PluginHost(manifest, Files.createTempDirectory("reading-network-smoke").toFile())
        // This is the repository's real Hongguo preload route. It may return an application-level
        // 4xx without its signed device profile; the smoke assertion is successful HTTPS transport
        // through PluginHost's production DNS validation and per-hop pinning.
        val url = "https://reading.snssdk.com/novel/player/multi_video_model/preload/v1?drScene=preload&deviceLevel=4"
        val result = JSONObject(
            pluginHost.handle("http.request", JSONObject().put("url", url).put("timeout", 15_000).toString())!!,
        )
        assertTrue("remote HTTPS response should be returned, status=${result.optInt("status", -1)}", result.optInt("status", -1) in 200..599)
        assertTrue("response must identify reading.snssdk.com", result.getString("url").startsWith("https://$hostName/"))
    }
}
