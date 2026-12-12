package app.iduanju.tvbox

import app.iduanju.IdjApp
import app.iduanju.core.tvbox.TVBoxEngine
import app.iduanju.core.tvbox.TVBoxNet
import app.iduanju.core.tvbox.TVBoxUrl
import app.iduanju.core.util.BilibiliDashNetGuard
import app.iduanju.core.util.NetGuard
import coil.intercept.Interceptor
import coil.request.ImageResult
import java.io.IOException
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

class LanRefused(host: String) : UnknownHostException(TVBoxEngine.LAN_REFUSED + "（$host）")

/** Ordinary TVBox URL guard, matching the v1.0.22-release address filtering behavior. */
open class TVBoxAddressGuard(
    private val lan: () -> Boolean,
    private val resolver: Dns = Dns.SYSTEM,
    private val allowOwnLoopback: Boolean = true,
    private val requireHttps443: Boolean = false,
    private val ownLoopbackPort: () -> Int = { IdjApp.instance.tvbox.engine.runningPort },
    private val strictDashPolicy: Boolean = requireHttps443,
) : okhttp3.Interceptor, Dns {
    @Volatile internal var resolverOverrideForTests: Dns? = null
    @Volatile internal var resolvedAddressAllowForTests: ((InetAddress) -> Boolean)? = null

    private fun ordinaryAllowed(address: InetAddress) =
        !address.isLoopbackAddress && (!NetGuard.isBlockedIP(address.hostAddress.orEmpty()) || lan())

    private fun strictDashAllowed(address: InetAddress) = resolvedAddressAllowForTests?.invoke(address)
        ?: (!address.isLoopbackAddress && !BilibiliDashNetGuard.isBlockedIP(address.hostAddress.orEmpty()))

    internal fun acceptsRequest(url: HttpUrl): Boolean = !strictDashPolicy ||
        (url.isHttps && url.port == 443 && url.username.isEmpty() && url.password.isEmpty())

    override fun lookup(hostname: String): List<InetAddress> {
        val source = resolverOverrideForTests ?: resolver
        if (!strictDashPolicy) {
            val all = source.lookup(hostname)
            if (hostname == "localhost") return all
            return all.filter(::ordinaryAllowed).ifEmpty { throw LanRefused(hostname) }
        }
        val host = hostname.trim('[', ']').trimEnd('.').lowercase()
        val localhost = host == "localhost" || host.endsWith(".localhost")
        if (host.endsWith(".local") || (localhost && !allowOwnLoopback)) throw LanRefused(hostname)
        val answers = try { source.lookup(hostname) } catch (_: Exception) { emptyList() }
        if (answers.isEmpty()) throw LanRefused(hostname)
        if (localhost && allowOwnLoopback) {
            if (answers.any { !it.isLoopbackAddress }) throw LanRefused(hostname)
            return answers
        }
        if (answers.any { !strictDashAllowed(it) }) throw LanRefused(hostname)
        return answers
    }

    private fun validateDashTarget(url: HttpUrl, resolveDns: Boolean) {
        if (!acceptsRequest(url)) throw IOException("DASH 仅允许 HTTPS:443，且不允许 URL 凭据")
        val host = url.host
        val localhost = host.equals("localhost", true) || host.endsWith(".localhost", true)
        val literalAddress = if (NetGuard.isIPLiteral(host)) runCatching { InetAddress.getByName(host) }.getOrNull() else null
        val loopback = localhost || literalAddress?.isLoopbackAddress == true
        if (loopback) {
            if (!allowOwnLoopback || url.port != ownLoopbackPort()) throw IOException("不允许访问本机端口")
        } else if (literalAddress != null && !strictDashAllowed(literalAddress)) {
            throw LanRefused(host)
        } else if (resolveDns && literalAddress == null) {
            lookup(host)
        }
    }

    override fun intercept(chain: okhttp3.Interceptor.Chain): okhttp3.Response {
        val request = chain.request()
        if (!strictDashPolicy) {
            val url = request.url
            val host = url.host
            val loopback = host == "localhost" || host.startsWith("127.") || host == "::1"
            if (loopback && url.port != ownLoopbackPort()) throw IOException("不允许访问本机端口")
            if (!loopback && NetGuard.isIPLiteral(host) && !ordinaryAllowed(InetAddress.getByName(host))) throw LanRefused(host)
            return chain.proceed(request)
        }
        val url = request.url
        validateDashTarget(url, resolveDns = false)
        val response = chain.proceed(request)
        if (response.code in 300..399) {
            val location = response.header("Location")
            if (!location.isNullOrBlank()) {
                val target = url.resolve(location)
                if (target == null) {
                    response.close()
                    throw IOException("DASH 重定向地址无效")
                }
                try {
                    validateDashTarget(target, resolveDns = true)
                } catch (e: Exception) {
                    response.close()
                    throw e
                }
            }
        }
        return response
    }
}

/** Pictures: a source may not make the app probe the user's network. They open up together with the TVBox LAN permission. */
object TVBoxPictureGuard : TVBoxAddressGuard({ IdjApp.instance.tvbox.let { s -> s.state.allowLan || s.repos.any { TVBoxNet.isPrivateAddress(it.record.base) } } })

/** Streams, playlists, subtitles and comments of configs without the LAN permission. */
object TVBoxMediaGuard : TVBoxAddressGuard({ false })

/** Strict direct-only policy is confined to structured Bilibili DASH manifests and their segments. */
object TVBoxDashMediaGuard : TVBoxAddressGuard({ false }, allowOwnLoopback = false, requireHttps443 = true, strictDashPolicy = true)
