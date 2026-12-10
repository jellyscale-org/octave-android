package dev.octave.session

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress

/** Where a host is. The rules are in `spec/cases/README.md`. */
internal enum class HostClass { LOOPBACK, PRIVATE_LAN, PUBLIC }

/** [host] as OkHttp holds it, so the host judged is the host dialled. Never asks the network. */
internal fun classOfHost(host: String): HostClass {
    // Both forms are IP literals, which InetAddress reads without a lookup.
    if (':' in host || isDottedIpv4(host)) return classOfAddress(InetAddress.getByName(host))
    return classOfName(host)
}

internal fun classOfAddress(address: InetAddress): HostClass {
    if (address.isLoopbackAddress) return HostClass.LOOPBACK
    if (address.isLinkLocalAddress) return HostClass.PRIVATE_LAN
    // For IPv6, "site local" is the withdrawn fec0::/10, which is not a home range.
    if (address is Inet4Address && address.isSiteLocalAddress) return HostClass.PRIVATE_LAN
    if (address is Inet6Address && isUniqueLocal(address)) return HostClass.PRIVATE_LAN
    return HostClass.PUBLIC
}

// fc00::/7
private fun isUniqueLocal(address: Inet6Address): Boolean = address.address[0].toInt() and 0xfe == 0xfc

// Four decimal parts with no leading zero: resolvers disagree on every other way to write a number.
private fun isDottedIpv4(host: String): Boolean {
    val parts = host.split('.')
    return parts.size == 4 && parts.all { part -> part.toIntOrNull() in 0..255 && part == part.toInt().toString() }
}

private fun classOfName(name: String): HostClass {
    if (name == "localhost") return HostClass.LOOPBACK
    val labels = name.removeSuffix(".").split('.')
    if (labels.any { it.isEmpty() || it.startsWith("xn--") }) return HostClass.PUBLIC
    if (labels.size >= 2 && labels.last() == "local") return HostClass.PRIVATE_LAN
    if (labels.size >= 3 && labels.takeLast(2) == listOf("home", "arpa")) return HostClass.PRIVATE_LAN
    return HostClass.PUBLIC
}
