package app.iduanju.tvbox

import app.iduanju.IdjApp
import app.iduanju.core.tvbox.TVBoxEngine
import app.iduanju.core.tvbox.TVBoxNet
import app.iduanju.core.tvbox.TVBoxUrl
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

/**
 * DNS/address policy for TVBox traffic. A DNS answer is accepted only when every address is allowed;
 * this prevents mixed public/private responses from being partially filtered and then used.
 */
open class TVBoxAddressGuard(
    private val lan: () -> Boolean,
    private val resolver: Dns = Dns.SYSTEM,
    private val allowOwnLoopback: Boolean = true,
    private val requireHttps443: Boolean = false,
    private val ownLoopbackPort: () -> Int = { IdjApp.instance.tvbox.engine.runningPort },
) : okhttp3.Interceptor, Dns {
    /** Internal integration-test seam; null in production. */
    @Volatile internal var resolverOverrideForTests: Dns? = null
    /** Lets the 302 integration test route its public test hostname to loopback; null in production. */
    @Volatile internal var resolvedAddressAllowForTests: ((InetAddress) -> Boolean)? = null
    private fun allowed(address: InetAddress) = resolvedAddressAllowForTests?.invoke(address)
        ?: (!address.isLoopbackAddress && (!NetGuard.isBlockedIP(address.hostAddress.orEmpty()) || lan()))

    internal fun acceptsRequest(url: HttpUrl): Boolean = !requireHttps443 ||
        (url.isHttps && url.port == 443 && url.username.isEmpty() && url.password.isEmpty())

    override fun lookup(hostname: String): List<InetAddress> {
        val host = hostname.trim('[', ']').trimEnd('.').lowercase()
        val localhost = host == "localhost" || host.endsWith(".localhost")
        if (host.endsWith(".local") || (localhost && !allowOwnLoopback)) throw LanRefused(hostname)
        val answers = try { (resolverOverrideForTests ?: resolver).lookup(hostname) } catch (_: Exception) { emptyList() }
        if (answers.isEmpty()) throw LanRefused(hostname)
        if (localhost && allowOwnLoopback) {
            if (answers.any { !it.isLoopbackAddress }) throw LanRefused(hostname)
            return answers
        }
        // Fail closed on any blocked answer, including one mixed into an otherwise public DNS response.
        if (answers.any { !allowed(it) }) throw LanRefused(hostname)
        return answers
    }

    private fun validateTarget(url: HttpUrl, resolveDns: Boolean) {
        if (!acceptsRequest(url)) throw IOException("DASH 仅允许 HTTPS:443，且不允许 URL 凭据")
        val host = url.host
        val localhost = host.equals("localhost", true) || host.endsWith(".localhost", true)
        val literalAddress = if (NetGuard.isIPLiteral(host)) runCatching { InetAddress.getByName(host) }.getOrNull() else null
        val loopback = localhost || literalAddress?.isLoopbackAddress == true
        if (loopback) {
            if (!allowOwnLoopback || url.port != ownLoopbackPort()) throw IOException("不允许访问本机端口")
        } else if (literalAddress != null && !allowed(literalAddress)) {
            throw LanRefused(host)
        } else if (resolveDns && literalAddress == null) {
            // Resolve the initial host before connecting; OkHttp resolves again for the route and the Dns guard fails closed there too.
            lookup(host)
        }
    }

    override fun intercept(chain: okhttp3.Interceptor.Chain): okhttp3.Response {
        val request = chain.request()
        val url = request.url
        validateTarget(url, resolveDns = false)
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
                    // Check before OkHttp follows the redirect, including literal private IPs that bypass Dns.lookup().
                    validateTarget(target, resolveDns = true)
                } catch (e: Exception) {
                    response.close()
                    throw e
                }
            }
        }
        // Network interceptors run on every redirect hop; the Location check above blocks an unsafe next connection first.
        return response
    }
}

/** Pictures: a source may not make the app probe the user's network. They open up together with the TVBox LAN permission (or a config that lives there). */
object TVBoxPictureGuard : TVBoxAddressGuard({ IdjApp.instance.tvbox.let { s -> s.state.allowLan || s.repos.any { TVBoxNet.isPrivateAddress(it.record.base) } } })

/** Streams, playlists, subtitles and comments of configs without the LAN permission. */
object TVBoxMediaGuard : TVBoxAddressGuard({ false })

/** Host-generated DASH MPDs always use this direct strict policy, independent of a plugin's `lan` flag or system proxy. */
object TVBoxDashMediaGuard : TVBoxAddressGuard({ false }, allowOwnLoopback = false, requireHttps443 = true)
