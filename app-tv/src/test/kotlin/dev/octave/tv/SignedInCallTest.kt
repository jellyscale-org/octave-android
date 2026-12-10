package dev.octave.tv

import dev.octave.catalog.ServerAnswer
import dev.octave.contract.decodeRefusal
import dev.octave.session.ApprovalSignIn
import dev.octave.session.ParsedAddress
import dev.octave.session.ServerAddress
import dev.octave.session.SignIns
import dev.octave.session.SignInState
import dev.octave.tv.library.SignedInCall
import java.net.InetAddress
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val FILMS = "/api/v1/films"
private const val NOT_SIGNED_IN = """{"action":"sign-in","reason":"not-signed-in","service":"jellyscale"}"""
private const val UNAVAILABLE = """{"action":"retry","reason":"unavailable","service":"jellyscale"}"""
private const val NO_FILMS = """{"films":[],"next":null}"""
private const val WAIT_SECONDS = 10L

// The Catalog library's requests through a real sign-in: the TV signs in by approval to a server on this computer,
// which approves at once and then answers the lists as each test needs. Robolectric gives Session the Android it uses.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SignedInCallTest {
    private val server = MockWebServer()
    private val jellyscale = Jellyscale()
    private val signIns = SignIns()
    private val call = SignedInCall(signIns)

    @Before
    fun start() {
        server.dispatcher = jellyscale
        server.start(InetAddress.getByName("127.0.0.1"), 0)
    }

    @After
    fun stop() = server.close()

    @Test
    fun notSignedInForgetsTheSignInAndNothingMoreIsSent() {
        signIn()
        jellyscale.films = { json(401, NOT_SIGNED_IN) }

        assertEquals(401, status(call.get(FILMS, emptyMap())))
        assertTrue(signIns.signedIn.value.isEmpty())
        val asked = jellyscale.requests.size

        val next = call.get(FILMS, emptyMap())
        assertEquals("not-signed-in", reasonOf(next))
        // Nothing reaches the server, so no request carries the ended credential.
        assertEquals(asked, jellyscale.requests.size)
    }

    @Test
    fun anyRefusalWhoseActionIsSignInForgetsTheSignIn() {
        signIn()
        jellyscale.films = { json(403, """{"action":"sign-in","reason":"a-new-reason","service":"jellyscale"}""") }

        call.get(FILMS, emptyMap())

        assertTrue(signIns.signedIn.value.isEmpty())
    }

    @Test
    fun otherAnswersKeepTheSignIn() {
        signIn()
        val answers = listOf(json(503, UNAVAILABLE), json(401, "Unauthorized"), json(200, NO_FILMS))
        for (answer in answers) {
            jellyscale.films = { answer }
            call.get(FILMS, emptyMap())
        }

        assertEquals(1, signIns.signedIn.value.size)
        val sent = jellyscale.requests.filter { it.path == FILMS }.map { it.authorization }
        assertEquals(List(answers.size) { "Bearer credential-1" }, sent)
    }

    // The TV signed in again while a request with its ended sign-in was still out: that refusal forgets only the
    // sign-in it was sent with.
    @Test
    fun aLateRefusalForAnOlderSignInLeavesTheNewerOne() {
        signIn()
        val oldAsked = CountDownLatch(1)
        val refuseOld = CountDownLatch(1)
        jellyscale.films = { request ->
            if (request.authorization == "Bearer credential-1") {
                oldAsked.countDown()
                refuseOld.await(WAIT_SECONDS, TimeUnit.SECONDS)
                json(401, NOT_SIGNED_IN)
            } else {
                json(200, NO_FILMS)
            }
        }
        val lateAnswer = AtomicReference<ServerAnswer>()
        val late = thread { lateAnswer.set(call.get(FILMS, emptyMap())) }
        assertTrue(oldAsked.await(WAIT_SECONDS, TimeUnit.SECONDS))

        signIn()
        refuseOld.countDown()
        late.join(TimeUnit.SECONDS.toMillis(WAIT_SECONDS))

        assertEquals(401, status(lateAnswer.get()))
        assertEquals(1, signIns.signedIn.value.size)
        assertEquals(200, status(call.get(FILMS, emptyMap())))
        assertEquals("Bearer credential-2", jellyscale.requests.last { it.path == FILMS }.authorization)
    }

    @Test
    fun withNoSignInHeldNothingIsSentAndItReadsAsSignedOut() {
        val answer = call.get(FILMS, emptyMap())

        assertEquals(401, status(answer))
        assertEquals("not-signed-in", reasonOf(answer))
        assertTrue(jellyscale.requests.isEmpty())
    }

    // Signs the TV in by approval; the server approves the first time it is asked.
    private fun signIn() {
        // The address the server listens on: its URL names "localhost", which may reach another program here first.
        val address = (ServerAddress.parse("http://127.0.0.1:${server.port}/") as ParsedAddress.NeedsWarning).address
        val held = signIns.signedIn.value.size
        runBlocking {
            withTimeout(TimeUnit.SECONDS.toMillis(WAIT_SECONDS)) {
                ApprovalSignIn("Test TV", signIns).signIn(address).first { it == SignInState.SignedIn }
            }
        }
        assertEquals(held + 1, signIns.signedIn.value.size)
    }
}

private class Asked(val path: String, val authorization: String?)

// Starts a code, approves it at once with a new credential each time, ends any sign-in on sign-out as it was already
// ended, and answers the films as the test says.
private class Jellyscale : Dispatcher() {
    val requests = CopyOnWriteArrayList<Asked>()

    @Volatile var films: (Asked) -> MockResponse = { json(200, NO_FILMS) }

    private val credentials = AtomicInteger()

    override fun dispatch(request: RecordedRequest): MockResponse {
        val asked = Asked(request.url.encodedPath, request.headers["Authorization"])
        return when (asked.path) {
            "/api/v1/tv-sign-ins" -> json(201, started())
            "/api/v1/tv-sign-ins/finish" -> json(201, approved("credential-${credentials.incrementAndGet()}"))
            FILMS -> films(asked.also(requests::add))
            "/api/v1/sign-out" -> json(401, NOT_SIGNED_IN).also { requests.add(asked) }
            else -> json(404, """{"action":"check-address","reason":"unknown-address","service":"jellyscale"}""")
        }
    }

    private fun started(): String {
        val format = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val expires = format.format(Date(System.currentTimeMillis() + TimeUnit.MINUTES.toMillis(10)))
        return """{"approveAt":"http://127.0.0.1/tv","code":"BDFG-HJKL","expiresAt":"$expires","pollAfter":1}"""
    }

    private fun approved(credential: String) =
        """{"credential":"$credential","device":{"app":"android-tv","current":true,""" +
            """"id":"5eb97db7-0e14-4f7e-a883-38f7173f875f","lastUsedAt":"2026-12-04T18:04:11Z","name":"Test TV",""" +
            """"signedInAt":"2026-12-04T18:04:11Z"}}"""
}

private fun json(status: Int, body: String): MockResponse =
    MockResponse.Builder().code(status).addHeader("Content-Type", "application/json").body(body).build()

private fun status(answer: ServerAnswer): Int = (answer as ServerAnswer.Answer).status

private fun reasonOf(answer: ServerAnswer): String = decodeRefusal((answer as ServerAnswer.Answer).body).reason
