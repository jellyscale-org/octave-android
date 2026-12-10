package dev.octave.tv.signin

import dev.octave.session.ParsedAddress
import dev.octave.session.ServerAddress
import java.io.IOException
import java.net.Inet6Address
import java.net.InetAddress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Where a plain http address's name leads (screen 01, B5): Octave judges the addresses the name resolves to before
// sending anything.
internal enum class Reach { Home, NotHome, Unresolved }

// How names are resolved; the tests name their own answers.
internal object HostLookup {
    @Volatile
    var lookup: (String) -> List<InetAddress> = { host -> InetAddress.getAllByName(host).toList() }
}

// Every address the name resolves to must be on this device or the home network; "localhost" only on this device.
// Each is judged by the Session library's own rules, by reading it back as a plain http address.
internal suspend fun reachOf(address: ServerAddress): Reach = withContext(Dispatchers.IO) {
    val host = address.url.host
    val found = try {
        HostLookup.lookup(host)
    } catch (_: IOException) {
        emptyList()
    } catch (_: SecurityException) {
        emptyList()
    }
    if (found.isEmpty()) return@withContext Reach.Unresolved
    val onlyThisDevice = host == "localhost"
    if (found.all { isHome(it, onlyThisDevice) }) Reach.Home else Reach.NotHome
}

private fun isHome(address: InetAddress, onlyThisDevice: Boolean): Boolean {
    if (onlyThisDevice) return address.isLoopbackAddress
    // Read from its bytes, so an IPv6 scope never reaches the literal.
    val literal = InetAddress.getByAddress(address.address).hostAddress ?: return false
    val written = if (address is Inet6Address) "[$literal]" else literal
    return ServerAddress.parse("http://$written") is ParsedAddress.NeedsWarning
}
