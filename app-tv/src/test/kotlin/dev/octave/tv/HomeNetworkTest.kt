package dev.octave.tv

import dev.octave.session.ParsedAddress
import dev.octave.session.ServerAddress
import dev.octave.tv.signin.HostLookup
import dev.octave.tv.signin.Reach
import dev.octave.tv.signin.reachOf
import java.net.Inet6Address
import java.net.InetAddress
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

// Where a plain http name leads (screen 01, B5): every address it resolves to on this device or the home network.
class HomeNetworkTest {
    @After
    fun restore() {
        HostLookup.lookup = systemLookup
    }

    @Test
    fun everyAddressMustBeAtHome() {
        mapOf(
            listOf("192.168.1.20") to Reach.Home,
            listOf("10.0.0.5", "172.16.3.4", "127.0.0.1") to Reach.Home,
            listOf("169.254.10.1") to Reach.Home,
            listOf("fd12:3456::1") to Reach.Home,
            listOf("192.168.1.20", "203.0.113.5") to Reach.NotHome,
            listOf("2001:db8::1") to Reach.NotHome,
        ).forEach { (addresses, reach) ->
            namesResolveTo(*addresses.toTypedArray())
            assertEquals(addresses.toString(), reach, reachOf("http://media.home.arpa"))
        }
    }

    // An IPv6 link-local address carries its interface's scope, which never reaches the judgement.
    @Test
    fun aScopedLinkLocalAddressIsAtHome() {
        val linkLocal = InetAddress.getByName("fe80::1").address
        HostLookup.lookup = { listOf(Inet6Address.getByAddress("media.local", linkLocal, 2)) }
        assertEquals(Reach.Home, reachOf("http://media.local"))
    }

    // "localhost" is this device only, wherever else it may resolve.
    @Test
    fun localhostIsThisDeviceOnly() {
        namesResolveTo("192.168.1.20")
        assertEquals(Reach.NotHome, reachOf("http://localhost:8096"))
        namesResolveTo("127.0.0.1", "::1")
        assertEquals(Reach.Home, reachOf("http://localhost:8096"))
    }

    @Test
    fun aNameThatDoesntResolveIsUnresolved() {
        namesDontResolve()
        assertEquals(Reach.Unresolved, reachOf("http://media.home.arpa"))
    }

    private fun reachOf(typed: String): Reach {
        val address = (ServerAddress.parse(typed) as ParsedAddress.NeedsWarning).address
        return runBlocking { reachOf(address) }
    }
}
