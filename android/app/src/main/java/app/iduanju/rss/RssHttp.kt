package app.iduanju.rss

import app.iduanju.core.plugin.PluginInstallHttp
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit

/** Cookie-free, size-bounded transport for ordinary RSS feeds. Plugin RSS uses PluginHost separately. */
object RssHttp {
    private const val MAX_BYTES = 8 shl 20
    private const val MAX_REDIRECTS = 5
    private const val CALL_TIMEOUT_SECONDS = 20L

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .cookieJar(CookieJar.NO_COOKIES)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build()
    }

    /** Fetch an RSS/Atom body without cookies, following at most five fully revalidated redirects. */
    fun get(rawUrl: String): String {
        var target = checked(rawUrl.toHttpUrlOrNull())
        for (redirect in 0..MAX_REDIRECTS) {
            val request = Request.Builder()
                .url(target)
                .header("User-Agent", "iDuanJuRSS/1.0")
                .header("Accept", "application/rss+xml, application/atom+xml, application/xml, text/xml, */*;q=0.5")
                .get()
                .build()
            // Reuse the app's verified TLS fallback for HTTPS:443; plain HTTP uses a separate
            // CookieJar.NO_COOKIES client. Both clients disable automatic redirects.
            val client = if (target.isHttps) {
                PluginInstallHttp.client.newBuilder()
                    .connectTimeout(10, TimeUnit.SECONDS)
                    .readTimeout(15, TimeUnit.SECONDS)
                    .callTimeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                    .followRedirects(false)
                    .followSslRedirects(false)
                    .cookieJar(CookieJar.NO_COOKIES)
                    .build()
            } else httpClient

            client.newCall(request).execute().use { response ->
                if (response.code in 300..399) {
                    if (redirect >= MAX_REDIRECTS) throw IOException("RSS 跳转次数超过 $MAX_REDIRECTS")
                    val location = response.header("Location") ?: throw IOException("RSS 跳转缺少地址")
                    target = checkedRedirect(response.request.url, location)
                    return@use
                }
                if (!response.isSuccessful) throw IOException("RSS 请求失败：HTTP ${response.code}")
                val body = response.body ?: throw IOException("RSS 响应为空")
                val bytes = body.byteStream().use { it.readCapped(MAX_BYTES + 1) }
                if (bytes.size > MAX_BYTES) throw IOException("RSS 响应超过 8 MiB")
                return String(bytes, body.contentType()?.charset() ?: Charsets.UTF_8)
            }
        }
        throw IOException("RSS 跳转次数超过 $MAX_REDIRECTS")
    }

    internal fun checked(url: HttpUrl?): HttpUrl {
        if (url == null || (url.scheme != "http" && url.scheme != "https")) {
            throw IOException("RSS 只允许 HTTP(S) 地址")
        }
        if (url.username.isNotEmpty() || url.password.isNotEmpty()) {
            throw IOException("RSS 地址不能携带用户名或密码")
        }
        val expectedPort = if (url.isHttps) 443 else 80
        if (url.port != expectedPort) throw IOException("RSS 只允许标准端口（HTTP 80 / HTTPS 443）")
        return url
    }

    internal fun checkedRedirect(previous: HttpUrl, location: String): HttpUrl {
        val next = previous.resolve(location) ?: throw IOException("RSS 跳转地址无效")
        val checked = checked(next)
        if (previous.isHttps && !checked.isHttps) throw IOException("RSS HTTPS 跳转不能降级到 HTTP")
        return checked
    }

    internal fun InputStream.readCapped(limit: Int): ByteArray {
        val output = ByteArrayOutputStream(minOf(limit, 32 * 1024))
        val buffer = ByteArray(16 * 1024)
        while (output.size() < limit) {
            val count = read(buffer, 0, minOf(buffer.size, limit - output.size()))
            if (count < 0) break
            if (count == 0) continue
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }
}
