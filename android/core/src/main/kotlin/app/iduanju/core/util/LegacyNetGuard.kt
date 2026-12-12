package app.iduanju.core.util

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.UnknownHostException
import okhttp3.Dns

/**
 * The address rules used by v1.0.22-release, scoped to plugin subscription/request and Hongguo player paths.
 * The general NetGuard policy remains strict for unrelated application consumers.
 */
object LegacyNetGuard {
    class DnsResolution internal constructor(
        val addresses: List<String>,
        val lookupFailure: String? = null,
        val localName: Boolean = false,
    ) {
        val blockedAddresses: List<String> get() = addresses.filter(LegacyNetGuard::isBlockedIP)
        private val allowedAddresses: List<String> get() = addresses.filterNot(LegacyNetGuard::isBlockedIP)
        val lookupFailed: Boolean get() = !localName && (lookupFailure != null || addresses.isEmpty())
        val blocked: Boolean get() = localName || blockedAddresses.isNotEmpty()
        val diagnostic: String get() = when {
            localName -> "主机名属于本机或局域网地址"
            lookupFailure != null -> "DNS 解析失败（$lookupFailure）"
            addresses.isEmpty() -> "DNS 返回空结果"
            blockedAddresses.isNotEmpty() && allowedAddresses.isNotEmpty() ->
                "DNS 混合返回可用与受限地址（受限地址：${blockedAddresses.joinToString()}）"
            blockedAddresses.isNotEmpty() -> "DNS 返回非公网地址（${blockedAddresses.joinToString()}）"
            else -> "DNS 返回可用地址（${addresses.joinToString()}）"
        }
    }

    /** Exact v1.0.22-release blocklist; 198.18/15 is intentionally not blocked. */
    fun isBlockedIP(ip: String): Boolean {
        val address = try { InetAddress.getByName(ip) } catch (_: Exception) { return true }
        if (address.isLoopbackAddress || address.isSiteLocalAddress || address.isLinkLocalAddress ||
            address.isAnyLocalAddress || address.isMulticastAddress
        ) return true
        if (address is Inet4Address) {
            val bytes = address.address.map { it.toInt() and 0xff }
            if (bytes[0] == 100 && bytes[1] in 64..127) return true // CGNAT
            if (bytes[0] == 0) return true
        }
        if (address is Inet6Address) {
            val first = address.address[0].toInt() and 0xfe
            if (first == 0xfc) return true // IPv6 ULA
        }
        return false
    }

    fun inspectResolution(host: String): DnsResolution {
        val normalized = host.lowercase()
        if (normalized == "localhost" || normalized.endsWith(".localhost") || normalized.endsWith(".local")) {
            return DnsResolution(emptyList(), localName = true)
        }
        return try {
            val addresses = NetGuard.resolverOverride?.invoke(normalized)
                ?: InetAddress.getAllByName(normalized).map { it.hostAddress ?: "" }
            DnsResolution(addresses)
        } catch (e: Exception) {
            DnsResolution(emptyList(), lookupFailure = e.javaClass.simpleName.ifBlank { "UnknownHostException" })
        }
    }

    /** Pin only the validated hostname and its exact accepted DNS answer set. */
    fun pinnedDns(host: String, resolution: DnsResolution): Dns {
        val expectedHost = host.lowercase()
        require(expectedHost.isNotEmpty() && !resolution.lookupFailed && !resolution.blocked && resolution.addresses.isNotEmpty()) {
            "Only a validated legacy DNS result can be pinned"
        }
        val rejected = resolution.blockedAddresses.toSet()
        val pinned = resolution.addresses.map { text ->
            require(NetGuard.isIPLiteral(text) && text !in rejected) {
                "Address is blocked by the v1.0.22 network guard"
            }
            InetAddress.getByName(text)
        }
        return object : Dns {
            override fun lookup(host: String): List<InetAddress> {
                if (host.lowercase() != expectedHost) {
                    throw UnknownHostException("DNS request did not match the validated host")
                }
                return pinned
            }
        }
    }

    fun guardedDns(): Dns = object : Dns {
        override fun lookup(host: String): List<InetAddress> {
            val resolution = inspectResolution(host)
            if (resolution.lookupFailed || resolution.blocked) throw UnknownHostException(resolution.diagnostic)
            return pinnedDns(host, resolution).lookup(host)
        }
    }
}
