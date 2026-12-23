package dev.octave.session

import dev.octave.contract.SignedInDevice
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Dns
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.InetAddress

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DeviceCallsTest {
    private val server = MockWebServer()
    private val credential = "device-test-credential"
    private val deviceId = "5eb97db7-0e14-4f7e-a883-38f7173f875f"

    @Before
    fun start() = server.start(InetAddress.getByName("127.0.0.1"), 0)

    @After
    fun stop() = server.close()

    @Test
    fun listDevicesCarriesTheCredentialAndDecodesTheList() = runBlocking {
        server.enqueue(
            json(
                200,
                """{"devices":[{"app":"android-tv","current":true,"id":"$deviceId","name":"Shield TV",""" +
                    """"signedInAt":"2026-12-04T18:04:11Z","lastUsedAt":"2026-12-04T18:04:11Z"}]}""",
            ),
        )

        assertEquals(Answered.Ok(listOf(device())), signedIn().listDevices())
        val asked = server.takeRequest()
        assertEquals("GET", asked.method)
        assertEquals("/api/v1/devices", asked.url.encodedPath)
        assertEquals("Bearer $credential", asked.headers["Authorization"])
    }

    @Test
    fun listDevicesRefusalAndMalformedAnswersAreReported() = runBlocking {
        server.enqueue(json(401, """{"action":"sign-in","reason":"not-signed-in","service":"jellyscale"}"""))
        server.enqueue(json(503, """{"action":"retry","reason":"unavailable","service":"jellyscale"}"""))
        server.enqueue(json(200, """{"devices":"no"}"""))
        server.enqueue(json(200, "{not json"))

        assertEquals(Answered.Refused("not-signed-in", "sign-in"), signedIn().listDevices())
        assertEquals(Answered.Refused("unavailable", "retry"), signedIn().listDevices())
        assertEquals(Answered.Failed, signedIn().listDevices())
        assertEquals(Answered.Failed, signedIn().listDevices())
    }

    @Test
    fun signOutDeviceDeletesOneEscapedPathSegment() = runBlocking {
        server.enqueue(MockResponse.Builder().code(204).build())

        assertEquals(Answered.Ok(Unit), signedIn().signOutDevice(deviceId))
        val asked = server.takeRequest()
        assertEquals("DELETE", asked.method)
        assertEquals("/api/v1/devices/$deviceId", asked.url.encodedPath)
        assertEquals("Bearer $credential", asked.headers["Authorization"])
        assertEquals("", asked.body?.utf8().orEmpty())
    }

    @Test
    fun signOutDeviceEscapesAnIdAsOnePathSegment() = runBlocking {
        server.enqueue(MockResponse.Builder().code(204).build())

        signedIn().signOutDevice("../other")
        val asked = server.takeRequest()
        assertEquals("/api/v1/devices/..%2Fother", asked.target)
    }

    @Test
    fun signOutDeviceSendsNothingForEmptyOrDotSegmentIds() = runBlocking {
        assertEquals(Answered.Failed, signedIn().signOutDevice(""))
        assertEquals(Answered.Failed, signedIn().signOutDevice("."))
        assertEquals(Answered.Failed, signedIn().signOutDevice(".."))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun signOutDeviceReportsNotFoundUnavailableAndNoAnswer() = runBlocking {
        server.enqueue(json(404, """{"action":"reload","reason":"device-not-found","service":"jellyscale"}"""))
        server.enqueue(json(503, """{"action":"retry","reason":"unavailable","service":"jellyscale"}"""))
        server.enqueue(MockResponse.Builder().code(302).addHeader("Location", server.url("/other")).build())

        assertEquals(Answered.Refused("device-not-found", "reload"), signedIn().signOutDevice(deviceId))
        assertEquals(Answered.Refused("unavailable", "retry"), signedIn().signOutDevice(deviceId))
        assertEquals(Answered.Failed, signedIn().signOutDevice(deviceId))
    }

    @Test
    fun aDeletedCredentialSendsNothingMore() = runBlocking {
        server.enqueue(MockResponse.Builder().code(204).build())
        val signedIn = signedIn()
        signedIn.signOut()
        val asked = server.requestCount
        assertTrue(asked >= 1)

        assertEquals(Answered.NoAnswer, signedIn.listDevices())
        assertEquals(asked, server.requestCount)
    }

    private fun signedIn(): SignedInServer {
        val address = (ServerAddress.parse("http://127.0.0.1:${server.port}/") as ParsedAddress.NeedsWarning).address
        val signIns = SignIns()
        return signIns.add(address, credential, Dns.SYSTEM)
    }

    private fun device() = SignedInDevice(
        app = "android-tv",
        current = true,
        id = deviceId,
        lastUsedAt = "2026-12-04T18:04:11Z",
        name = "Shield TV",
        signedInAt = "2026-12-04T18:04:11Z",
    )

    private fun json(status: Int, body: String): MockResponse =
        MockResponse.Builder().code(status).addHeader("Content-Type", "application/json").body(body).build()
}
