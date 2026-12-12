package app.iduanju.core.util

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress

/** Address classification for inbound Bridge boundaries and TVBox routing only; never use to reject outbound requests. */
object NetGuard {
    /** Legacy test fixture only; no production request path reads or consults destination DNS here. */
    @Volatile var resolverOverride: ((String) -> List<String>)? = null

    fun isIPLiteral(host: String): Boolean {
        val h = host.trim('[', ']')
        if (Regex("""^\d{1,3}(\.\d{1,3}){3}$""").matches(h)) return true
        return h.contains(':') && Regex("""^[0-9a-fA-F:.]+$""").matches(h)
    }

    /** Classifies an address for inbound LAN checks or route selection, not outbound request eligibility. */
    fun isBlockedIP(ip: String): Boolean {
        val a = try { InetAddress.getByName(ip) } catch (_: Exception) { return true }
        if (a.isLoopbackAddress || a.isSiteLocalAddress || a.isLinkLocalAddress || a.isAnyLocalAddress || a.isMulticastAddress) return true
        if (a is Inet4Address) {
            val b = a.address.map { it.toInt() and 0xff }
            if (b[0] == 100 && b[1] in 64..127) return true // CGNAT
            if (b[0] == 0) return true
        }
        if (a is Inet6Address) { val b0 = a.address[0].toInt() and 0xfe; if (b0 == 0xfc) return true } // IPv6 ULA
        return false
    }
}
