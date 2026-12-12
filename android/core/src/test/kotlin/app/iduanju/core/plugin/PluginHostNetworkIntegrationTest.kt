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
            Triple("com.example.bilibili", "api.bilibili.com", "https://api.bilibili.com/x/web-interface/nav"),
            Triple("com.example.baidu", "www.baidu.com", "https://www.baidu.com/"),
        )
        for ((pluginId, hostName, url) in targets) {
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
                    .put("permissions", JSONObject().put("http", JSONArray().put(hostName)))
                    .put("capabilities", JSONArray().put("detail").put("play"))
                    .toString(),
            )
            assertTrue("manifest invalid for $pluginId: ${manifest.problems()}", manifest.problems().isEmpty())
            val host = PluginHost(manifest, Files.createTempDirectory("plugin-network-smoke").toFile())
            val response = JSONObject(
                host.handle("http.request", JSONObject().put("url", url).put("timeout", 15_000).toString())!!,
            )
            val status = response.getInt("status")
            assertTrue("$pluginId request to $hostName returned HTTP $status", status in 200..399)
            assertTrue("response must identify the requested host", response.getString("url").startsWith("https://$hostName/"))
        }
    }
}
