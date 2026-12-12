package app.iduanju.core.util

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.UnknownHostException
import okhttp3.Dns

/** Plugin / media network guard: allow only global-unicast destinations, never IP literals from plugins. */
object NetGuard {
    @Volatile var resolverOverride: ((String) -> List<String>)? = null
    data class DnsResolution(
        val addresses: List<String>,
        val lookupFailure: String? = null,
        val localName: Boolean = false,
    ) {
        val blockedAddresses: List<String> get() = addresses.filter(NetGuard::isBlockedIP)
        val publicAddresses: List<String> get() = addresses.filterNot(NetGuard::isBlockedIP)
        val lookupFailed: Boolean get() = !localName && (lookupFailure != null || addresses.isEmpty())
        val blocked: Boolean get() = localName || lookupFailure != null || addresses.isEmpty() || blockedAddresses.isNotEmpty()
        val diagnostic: String get() = when {
            localName -> "主机名属于本机或局域网地址"
            lookupFailure != null -> "DNS 解析失败（$lookupFailure）"
            addresses.isEmpty() -> "DNS 返回空结果"
            blockedAddresses.isNotEmpty() && publicAddresses.isNotEmpty() -> "DNS 混合返回公网与非公网地址（受限地址：${blockedAddresses.joinToString()}）"
            blockedAddresses.isNotEmpty() -> "DNS 返回非公网地址（${blockedAddresses.joinToString()}）"
            else -> "DNS 返回公网地址（${addresses.joinToString()}）"
        }
    }
    private val cache = HashMap<String, Pair<Long, DnsResolution>>()

    private data class Cidr(val network: ByteArray, val prefixBits: Int) {
        fun contains(address: ByteArray): Boolean {
            if (address.size != network.size) return false
            val fullBytes = prefixBits / 8
            val remainingBits = prefixBits % 8
            for (i in 0 until fullBytes) if (address[i] != network[i]) return false
            if (remainingBits != 0) {
                val mask = (0xff shl (8 - remainingBits)) and 0xff
                if (((address[fullBytes].toInt() and 0xff) and mask) != ((network[fullBytes].toInt() and 0xff) and mask)) return false
            }
            return true
        }
    }

    private fun cidr(value: String): Cidr {
        val addressText = value.substringBefore('/')
        val resolved = InetAddress.getByName(addressText).address
        // Some JVMs canonicalize an IPv4-mapped IPv6 literal to Inet4Address; restore the 16-byte form for the registry.
        val bytes = if (addressText.contains(':') && resolved.size == 4) {
            ByteArray(16).apply {
                this[10] = 0xff.toByte()
                this[11] = 0xff.toByte()
                resolved.copyInto(this, 12)
            }
        } else resolved
        val bits = value.substringAfter('/').toInt()
        require(bits in 0..bytes.size * 8) { "invalid CIDR: $value" }
        return Cidr(bytes, bits)
    }

    // Every prefix in the IANA IPv4 Special-Purpose Address Registry (including globally reachable
    // anycast allocations) is deliberately excluded. IPv4 multicast is not in this registry table.
    internal val ipv4SpecialPrefixes = listOf(
        "0.0.0.0/8", "0.0.0.0/32", "10.0.0.0/8", "100.64.0.0/10", "127.0.0.0/8",
        "169.254.0.0/16", "172.16.0.0/12", "192.0.0.0/24", "192.0.0.0/29", "192.0.0.8/32",
        "192.0.0.9/32", "192.0.0.10/32", "192.0.0.170/32", "192.0.0.171/32", "192.0.2.0/24",
        "192.31.196.0/24", "192.52.193.0/24", "192.88.99.0/24", "192.88.99.2/32", "192.168.0.0/16",
        "192.175.48.0/24", "198.18.0.0/15", "198.51.100.0/24", "203.0.113.0/24", "240.0.0.0/4",
        "255.255.255.255/32", "224.0.0.0/4",
    )
    private val ipv4Special = ipv4SpecialPrefixes.map(::cidr)

    // Every prefix in the IANA IPv6 Special-Purpose Address Registry is excluded. The base IPv6
    // allowlist is 2000::/3; this also blocks multicast, link-local, ULA and other non-GUA space.
    internal val ipv6SpecialPrefixes = listOf(
        "::1/128", "::/128", "::ffff:0:0/96", "64:ff9b::/96", "64:ff9b:1::/48", "100::/64",
        "100:0:0:1::/64", "2001::/23", "2001::/32", "2001:1::1/128", "2001:1::2/128",
        "2001:1::3/128", "2001:2::/48", "2001:3::/32", "2001:4:112::/48", "2001:10::/28",
        "2001:20::/28", "2001:30::/28", "2001:db8::/32", "2002::/16", "2620:4f:8000::/48",
        "3fff::/20", "5f00::/16", "fc00::/7", "fe80::/10",
    )
    private val ipv6Special = ipv6SpecialPrefixes.map(::cidr)

    fun isIPLiteral(host: String): Boolean {
        val h = host.trim('[', ']')
        if (Regex("""^\d{1,3}(\.\d{1,3}){3}$""").matches(h)) return true
        return h.contains(':') && Regex("""^[0-9a-fA-F:.]+$""").matches(h)
    }

    /** True unless [ip] is a valid global-unicast address outside every registered special-purpose range. */
    fun isBlockedIP(ip: String): Boolean {
        val text = ip.trim().trim('[', ']')
        if (text.isEmpty() || '%' in text) return true // scoped literals are local-interface addresses
        val address = try { InetAddress.getByName(text) } catch (_: Exception) { return true }
        // Java may unmap ::ffff:x.y.z.w to Inet4Address. Do not treat an IPv6-mapped literal as IPv4.
        if (':' in text && address !is Inet6Address) return true
        val bytes = address.address
        return when {
            address is Inet4Address && bytes.size == 4 -> {
                val first = bytes[0].toInt() and 0xff
                first !in 1..223 || ipv4Special.any { it.contains(bytes) }
            }
            address is Inet6Address && bytes.size == 16 -> {
                val first = bytes[0].toInt() and 0xff
                (first and 0xe0) != 0x20 || ipv6Special.any { it.contains(bytes) }
            }
            else -> true
        }
    }

    fun inspectResolution(host: String): DnsResolution {
        val h = host.trimEnd('.').lowercase()
        if (h == "localhost" || h.endsWith(".localhost") || h.endsWith(".local")) {
            return DnsResolution(emptyList(), localName = true)
        }
        synchronized(cache) {
            cache[h]?.let { (t, result) ->
                if (!result.blocked && System.currentTimeMillis() - t < 300_000) return result
            }
        }
        // Preserve every DNS answer: mixed public/non-public results fail closed and are never filtered down.
        val result = try {
            DnsResolution(resolverOverride?.invoke(h) ?: InetAddress.getAllByName(h).map { it.hostAddress ?: "" })
        } catch (e: Exception) {
            DnsResolution(emptyList(), lookupFailure = e.javaClass.simpleName.ifBlank { "UnknownHostException" })
        }
        if (!result.blocked) synchronized(cache) { cache[h] = System.currentTimeMillis() to result }
        return result
    }

    /**
     * Pins OkHttp to the exact DNS answers that passed the global-unicast check. The guarded host
     * cannot be re-resolved to a private address between validation and socket connection.
     */
    fun pinnedDns(host: String, resolution: DnsResolution): Dns {
        val expectedHost = host.trimEnd('.').lowercase()
        require(expectedHost.isNotEmpty() && !resolution.blocked && resolution.addresses.isNotEmpty()) {
            "Only a validated public DNS result can be pinned"
        }
        val pinned = resolution.addresses.map { text ->
            require(isIPLiteral(text) && !isBlockedIP(text)) { "Invalid address in validated DNS result" }
            InetAddress.getByName(text)
        }
        return object : Dns {
            override fun lookup(host: String): List<InetAddress> {
                if (host.trimEnd('.').lowercase() != expectedHost) {
                    throw UnknownHostException("DNS request did not match the validated host")
                }
                return pinned
            }
        }
    }

    fun resolvesToBlocked(host: String): Boolean = inspectResolution(host).blocked
}
