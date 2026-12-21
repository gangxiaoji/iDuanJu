package app.iduanju.core.plugin

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray

/** Manual login-cookie import is intentionally scoped to the plugin's declared HTTPS login host. */
object PluginManualCookieImporter {
    fun import(host: PluginHost, manifest: PluginManifest, rawCookie: String): Int {
        val raw = rawCookie.trim()
        if (raw.isEmpty()) return 0

        val loginUrl = manifest.loginUrl?.trim()?.toHttpUrlOrNull()
            ?.takeIf { it.isHttps && it.username.isEmpty() && it.password.isEmpty() && it.port == 443 }
            ?: throw PluginException(
                "E_LOGIN_REQUIRED",
                "插件未声明无凭据且使用 443 端口的 HTTPS loginUrl，无法安全导入 Cookie",
            )

        if (raw.startsWith("[")) {
            val cookies = runCatching { JSONArray(raw) }.getOrNull()
            if (cookies != null && cookies.length() > 0) {
                return host.importCookiesJson(cookies, loginUrl.host)
            }
        }

        val normalized = raw.replace("\r\n", ";").replace("\n", ";")
        val skipKeys = setOf("path", "domain", "expires", "max-age", "samesite", "secure", "httponly")
        val pairs = normalized.split(';').mapNotNull { segment ->
            val part = segment.trim()
            val eq = part.indexOf('=')
            if (eq <= 0) return@mapNotNull null
            val name = part.substring(0, eq).trim()
            val value = part.substring(eq + 1).trim()
            if (name.isEmpty() || name.lowercase() in skipKeys) null else "$name=$value"
        }
        if (pairs.isEmpty()) return 0

        host.importCookies(loginUrl.toString(), pairs.joinToString("; "))
        return pairs.size
    }
}
