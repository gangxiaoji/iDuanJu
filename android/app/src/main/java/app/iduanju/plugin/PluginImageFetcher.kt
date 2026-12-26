package app.iduanju.plugin

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import coil.ImageLoader
import coil.decode.DataSource
import coil.decode.ImageSource
import coil.fetch.DrawableResult
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.fetch.SourceResult
import coil.request.Options
import app.iduanju.IdjApp
import app.iduanju.data.readCoverBytes
import app.iduanju.core.plugin.PluginImageHttp
import app.iduanju.core.plugin.PluginMedia
import okio.Buffer
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal fun validatePluginImageUrl(url: okhttp3.HttpUrl) {
    if ((url.scheme != "https" && url.scheme != "http") ||
        url.encodedUsername.isNotEmpty() || url.encodedPassword.isNotEmpty()) {
        error("图片地址不符合 HTTP(S)/凭据约束：${url.host}")
    }
}

/** Coil fetcher for `idjimg://` plugin image refs: any host/IP, allowed headers only, no cookies, ≤30 MB, manual redirects and transforms. */
class PluginImageFetcher(private val ref: String, private val options: Options) : Fetcher {
    override suspend fun fetch(): FetchResult {
        val r = PluginMedia.parse(ref) ?: error("图片地址无效")
        val store = IdjApp.instance.plugins
        store.mediaPolicy(r.plugin) ?: error("插件未启用")
        var url = r.url.toHttpUrlOrNull() ?: error("图片地址无效")
        var bytes: ByteArray? = null
        for (hop in 0..5) {
            validatePluginImageUrl(url)
            val http = PluginImageHttp.clientForAuthorizedUrl(url)
            var next: String? = null
            var lastError: Exception? = null
            for (attempt in 0..2) {
                bytes = null
                try {
                    val b = okhttp3.Request.Builder().url(url)
                        .header("User-Agent", "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36")
                        .header("Accept", app.iduanju.data.CoverImageFormat.accept())
                    r.headers.forEach { (k, v) -> if (k.lowercase() in app.iduanju.core.plugin.PluginOut.allowedHeaders) b.header(k, v) }
                    var challenge = false
                    http.newCall(b.build()).execute().use { resp ->
                        if (resp.isRedirect) {
                            next = resp.header("Location")?.let { url.resolve(it)?.toString() } ?: error("跳转地址无效")
                            return@use
                        }
                        if (!resp.isSuccessful) error("图片 HTTP ${resp.code} · ${url.host}")
                        val body = resp.body ?: error("图片响应为空")
                        val data = body.readCoverBytes()
                        val type = resp.header("Content-Type").orEmpty().lowercase()
                        val head = data.take(64).toByteArray().toString(Charsets.UTF_8).lowercase()
                        challenge = type.contains("text/html") || head.contains("<!doctype") || head.contains("<html")
                        if (!challenge) bytes = data
                    }
                    if (next != null || bytes != null) break
                    if (challenge && attempt == 2) error("图片源返回验证页 · ${url.host}")
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    lastError = e
                    if (attempt == 2) throw e
                }
            }
            if (next != null) {
                url = next!!.toHttpUrlOrNull() ?: error("跳转地址无效")
                continue
            }
            if (bytes != null) break
            throw lastError ?: error("图片加载失败 · ${url.host}")
        }
        val raw = bytes ?: error("跳转过多")
        var data = raw
        val t = r.transform
        if (t != null) {
            when (t.optString("type")) {
                "aes" -> data = runCatching { PluginMedia.aes(t, raw) }.getOrDefault(raw)
                "xor" -> data = runCatching { PluginMedia.xor(t, raw) }.getOrDefault(raw)
                "stripes" -> {
                    val bmp = runCatching { unscrambleBitmap(raw, t.optInt("segments")) }.getOrNull()
                    if (bmp != null) {
                        return DrawableResult(BitmapDrawable(options.context.resources, bmp), false, DataSource.NETWORK)
                    }
                }
            }
        }
        // Fallback segment: a declared transform that fails (e.g. PKCS7 padding declared for
        // NoPadding ciphertext) or yields non-image bytes must not blank the poster when the
        // site's own cover rule (CoverCrypto) can still decode the raw body. Likewise a plain
        // image already in hand is never re-decrypted.
        val ck = app.iduanju.core.huangguo.CoverCrypto.kind(r.url)
        if (ck != app.iduanju.core.huangguo.CoverCrypto.Kind.plain && !app.iduanju.core.huangguo.CoverCrypto.looksLikeImage(data)) {
            val resolved = runCatching { app.iduanju.core.huangguo.CoverCrypto.decrypt(raw, ck) }.getOrNull()
            if (resolved != null && app.iduanju.core.huangguo.CoverCrypto.looksLikeImage(resolved)) data = resolved
        }
        return SourceResult(ImageSource(Buffer().write(data), options.context), null, DataSource.NETWORK)
    }

    private fun unscrambleBitmap(data: ByteArray, n: Int): Bitmap? {
        if (n <= 1) return null
        val src = BitmapFactory.decodeByteArray(data, 0, data.size) ?: error("图片无法解码")
        val plan = PluginMedia.stripes(src.height, n)
        if (plan.isEmpty()) return src
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        for ((sy, dy, h) in plan) c.drawBitmap(src, Rect(0, sy, src.width, sy + h), Rect(0, dy, src.width, dy + h), null)
        src.recycle()
        return out
    }

    class Factory : Fetcher.Factory<android.net.Uri> {
        override fun create(data: android.net.Uri, options: Options, imageLoader: ImageLoader): Fetcher? =
            if (data.scheme == "idjimg") PluginImageFetcher(data.toString(), options) else null
    }
}
