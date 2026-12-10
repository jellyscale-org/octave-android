package dev.octave.session

import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.net.InetAddress
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.net.UnknownHostException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ServerClientTest {
    private val server = MockWebServer()
    private val elsewhere = MockWebServer()
    private val thisDevice = InetAddress.getByName("127.0.0.1")

    @Before
    fun start() {
        server.start(thisDevice, 0)
        elsewhere.start(thisDevice, 0)
    }

    @After
    fun stop() {
        server.close()
        elsewhere.close()
    }

    @Test
    fun aPictureIsFetchedWithNoCredentialAndNoCookie() {
        repeat(2) {
            server.enqueue(MockResponse.Builder().addHeader("Set-Cookie", "kept=1").addHeader("Cache-Control", "max-age=60").body("picture").build())
        }
        val client = serverClient(address("127.0.0.1"))

        repeat(2) { client.get(url("127.0.0.1")).use { assertEquals("picture", it.body.string()) } }

        server.takeRequest()
        val second = server.takeRequest()
        assertNull(second.headers["Cookie"])
        assertNull(second.headers["Authorization"])
        assertEquals(2, server.requestCount)
    }

    @Test
    fun aRedirectIsNotFollowedAndCountsAsAFailure() {
        val client = serverClient(address("127.0.0.1"))

        listOf(301, 302, 303, 307, 308).forEach { status ->
            server.enqueue(MockResponse.Builder().code(status).addHeader("Location", elsewhere.url("/taken").toString()).build())
            client.get(url("127.0.0.1")).use {
                assertEquals(status, it.code)
                assertFalse(it.isSuccessful)
            }
        }

        assertEquals(0, elsewhere.requestCount)
    }

    @Test
    fun aStatusOfZeroCountsAsAFailure() {
        server.enqueue(MockResponse.Builder().status("HTTP/1.1 000 Nothing").build())

        val succeeded = runCatching { serverClient(address("127.0.0.1")).get(url("127.0.0.1")).use { it.isSuccessful } }

        assertFalse(succeeded.getOrDefault(false))
    }

    @Test
    fun aChallengeIsNotAnswered() {
        server.enqueue(MockResponse.Builder().code(401).addHeader("WWW-Authenticate", "Basic").build())

        serverClient(address("127.0.0.1")).get(url("127.0.0.1")).use { assertEquals(401, it.code) }

        assertEquals(1, server.requestCount)
    }

    @Test
    fun anotherOriginIsNeverReached() {
        val client = serverClient(address("127.0.0.1"))
        val others = listOf(elsewhere.url("/"), url("localhost"), url("127.0.0.1").newBuilder().scheme("https").build())

        others.forEach { other -> assertThrows(IOException::class.java) { client.get(other) } }

        assertEquals(0, server.requestCount)
        assertEquals(0, elsewhere.requestCount)
    }

    @Test
    fun aHomeNameIsReachedAtItsHomeAddressOnly() {
        server.enqueue(MockResponse.Builder().body("home").build())
        val resolver = Dns { listOf(InetAddress.getByName("203.0.113.7"), thisDevice) }

        val client = serverClient(address("films.local"), resolver)

        // A public address listed first would be tried first if it were let through.
        client.get(url("films.local")).use { assertEquals("home", it.body.string()) }
    }

    @Test
    fun aHomeNameThatResolvesElsewhereIsNotReached() {
        val resolver = Dns { listOf(InetAddress.getByName("203.0.113.7")) }
        val client = serverClient(address("films.local"), resolver)

        assertThrows(UnknownHostException::class.java) { client.get(url("films.local")) }
    }

    @Test
    fun localhostMayOnlyBeThisDevice() {
        val resolver = Dns { listOf(InetAddress.getByName("192.168.1.5")) }
        val client = serverClient(address("localhost"), resolver)

        assertThrows(UnknownHostException::class.java) { client.get(url("localhost")) }
    }

    @Test
    fun theDevicesProxyIsNotUsed() {
        server.enqueue(MockResponse.Builder().body("direct").build())
        val before = ProxySelector.getDefault()
        ProxySelector.setDefault(object : ProxySelector() {
            override fun select(uri: URI) = listOf(java.net.Proxy(java.net.Proxy.Type.HTTP, elsewhere.socketAddress()))

            override fun connectFailed(uri: URI, address: SocketAddress, failure: IOException) = Unit
        })
        try {
            val client = serverClient(address("films.local"), { listOf(thisDevice) })

            client.get(url("films.local")).use { assertEquals("direct", it.body.string()) }

            assertEquals(0, elsewhere.requestCount)
        } finally {
            ProxySelector.setDefault(before)
        }
    }

    @Test
    fun leavesAPublicServerOverHttpsFreeToResolveOutsideHome() {
        val outside = InetAddress.getByName("203.0.113.7")
        val address = (ServerAddress.parse("https://media.example") as ParsedAddress.Ready).address

        assertEquals(listOf(outside), serverClient(address) { listOf(outside) }.dns.lookup("media.example"))
    }

    private fun MockWebServer.socketAddress() = java.net.InetSocketAddress(thisDevice, port)

    private fun url(host: String): HttpUrl = server.url("/picture").newBuilder().host(host).build()

    private fun address(host: String): ServerAddress {
        val typed = url(host).newBuilder().encodedPath("/").build().toString()
        return (ServerAddress.parse(typed) as ParsedAddress.NeedsWarning).address
    }

    private fun OkHttpClient.get(url: HttpUrl): Response = newCall(Request.Builder().url(url).build()).execute()
}
