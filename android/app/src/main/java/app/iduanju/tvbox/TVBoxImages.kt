package app.iduanju.tvbox

import app.iduanju.IdjApp
import app.iduanju.core.tvbox.TVBoxNet
import app.iduanju.core.tvbox.TVBoxUrl
import coil.intercept.Interceptor
import coil.request.ImageResult
import java.io.IOException
import java.net.URI
import java.net.InetAddress
import java.net.UnknownHostException
import okhttp3.Dns
import okhttp3.HttpUrl

/** TVBox pictures carry their request headers in the address (`…@Referer=…@User-Agent=…`): works on every screen of the app. */
object TVBoxPictureInterceptor : Interceptor {
    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val raw = chain.request.data as? String ?: return chain.proceed(chain.request)
        if (!raw.startsWith("//") && !raw.contains("@Referer=", true) && !raw.contains("@User-Agent=", true) && !raw.contains("@Headers=", true) && !raw.contains("@Cookie=", true)) return chain.proceed(chain.request)
        val p = TVBoxUrl.picture(raw)
        val request = chain.request.newBuilder().data(p.url).apply { p.headers.forEach { (k, v) -> runCatching { setHeader(k, v) } } }.build()
        return chain.proceed(request)
    }
}

/** TVBox URL guard: ordinary destinations are address-agnostic; strict DASH retains its HTTPS/443 and credential rules. */
@Suppress("UNUSED_PARAMETER")
open class TVBoxAddressGuard(
    lan: () -> Boolean,
    private val resolver: Dns = Dns.SYSTEM,
    allowOwnLoopback: Boolean = true,
    requireHttps443: Boolean = false,
    ownLoopbackPort: () -> Int = { IdjApp.instance.tvbox.engine.runningPort },
    private val strictDashPolicy: Boolean = requireHttps443,
) : okhttp3.Interceptor, Dns {
    @Volatile internal var resolverOverrideForTests: Dns? = null

    internal fun acceptsRequest(url: HttpUrl): Boolean = !strictDashPolicy ||
        (url.isHttps && url.port == 443 && url.username.isEmpty() && url.password.isEmpty() && url.fragment == null)

    private fun acceptsRedirectReference(reference: String): Boolean = runCatching {
        val uri = URI(reference)
        uri.rawUserInfo == null && uri.rawFragment == null
    }.getOrDefault(false)

    override fun lookup(hostname: String): List<InetAddress> {
        val source = resolverOverrideForTests ?: resolver
        val answers = source.lookup(hostname)
        if (answers.isEmpty()) throw UnknownHostException("无法解析域名 $hostname")
        return answers
    }

    private fun validateDashTarget(url: HttpUrl) {
        if (!acceptsRequest(url)) throw IOException("DASH 仅允许 HTTPS:443，且不允许 URL 凭据")
    }

    override fun intercept(chain: okhttp3.Interceptor.Chain): okhttp3.Response {
        val request = chain.request()
        if (!strictDashPolicy) {
            return chain.proceed(request)
        }
        val url = request.url
        validateDashTarget(url)
        val response = chain.proceed(request)
        if (response.code in 300..399) {
            val location = response.header("Location")
            if (!location.isNullOrBlank()) {
                if (!acceptsRedirectReference(location)) {
                    response.close()
                    throw IOException("DASH 重定向地址包含凭据、fragment 或格式无效")
                }
                val target = url.resolve(location)
                if (target == null) {
                    response.close()
                    throw IOException("DASH 重定向地址无效")
                }
                try {
                    validateDashTarget(target)
                } catch (e: Exception) {
                    response.close()
                    throw e
                }
            }
        }
        return response
    }
}

/** TVBox image requests retain their request headers; destination address classes are not blocked here. */
object TVBoxPictureGuard : TVBoxAddressGuard({ IdjApp.instance.tvbox.let { s -> s.state.allowLan || s.repos.any { TVBoxNet.isPrivateAddress(it.record.base) } } })

/** Streams, playlists, subtitles and comments of configs without the LAN permission. */
object TVBoxMediaGuard : TVBoxAddressGuard({ false })

/** Strict direct-only HTTPS/443 policy is confined to validated structured plugin DASH manifests and their segments. */
object TVBoxDashMediaGuard : TVBoxAddressGuard({ false }, allowOwnLoopback = false, requireHttps443 = true, strictDashPolicy = true)
