package dev.octave.session

import dev.octave.contract.Me
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.SocketEffect
import okhttp3.Dns
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.net.InetAddress
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SignedInServerTest {
    private val thisDevice = InetAddress.getByName("127.0.0.1")
    private val server = MockWebServer()
    private val elsewhere = MockWebServer()
    private val fake = FakeJellyscale(System::currentTimeMillis)
    private val signIns = SignIns()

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
    fun everyRequestCarriesTheCredentialToTheServerUnderItsBasePath() {
        repeat(3) { server.enqueue(json(200, "{}")) }
        val signedIn = signedIn()

        signedIn.get("/api/v1/films", mapOf("from" to "a b&c"))
        signedIn.post("/api/v1/playbacks", """{"titleId":"t"}""")
        signedIn.delete("/api/v1/playbacks/p")

        val requests = List(3) { server.takeRequest() }
        assertEquals(listOf("GET", "POST", "DELETE"), requests.map { it.method })
        assertEquals("/films/api/v1/films?from=a%20b%26c", requests[0].target)
        assertEquals("""{"titleId":"t"}""", requests[1].body?.utf8())
        requests.forEach { request -> assertEquals("Bearer ${ContractExamples.credential}", request.headers["Authorization"]) }
    }

    @Test
    fun aRedirectIsAFailureThatTakesTheCredentialNowhere() {
        server.enqueue(
            MockResponse.Builder().code(302).addHeader("Location", elsewhere.url("/").toString())
                .body("""{"service":"jellyscale","reason":"not-signed-in","action":"sign-in"}""").build(),
        )

        val answer = signedIn().get("/api/v1/films") as ServerReply.Answer

        assertEquals(302, answer.status)
        assertEquals("", answer.body)
        assertEquals(0, elsewhere.requestCount)
    }

    @Test
    fun anAnswerIsWaitedForAsLongAsTheContractAsks() {
        server.enqueue(json(200, "{}").newBuilder().headersDelay(16, TimeUnit.SECONDS).build())

        assertEquals(200, (signedIn().get("/api/v1/films") as ServerReply.Answer).status)
    }

    // The binding gate: a report the server hardly answers is given up at its own limit, inside the gate's 45 s. It is
    // the report's call limit that ends it: the answer began, so the read timeout alone would never end it, and every
    // other call keeps the whole 60 s.
    @Test
    fun aReportIsGivenUpAtItsOwnLimitInsideTheGatesFortyFiveSeconds() {
        assertEquals(30L, REPORT_LIMIT_SECONDS)
        server.enqueue(json(200, "{}").newBuilder().onResponseBody(SocketEffect.Stall).build())

        val startedAt = System.nanoTime()
        val answer = signedIn().postReport("/api/v1/playbacks/p1/reports", "{}", limitMillis = 2_000)

        val tookMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt)
        assertEquals(ServerReply.NoAnswer, answer)
        assertTrue("the report took $tookMs ms", tookMs < TimeUnit.SECONDS.toMillis(10))
    }

    @Test
    fun aBoundedGetIsGivenUpAtItsOwnLimit() {
        server.enqueue(json(200, "{}").newBuilder().onResponseBody(SocketEffect.Stall).build())

        val startedAt = System.nanoTime()
        val answer = signedIn().get("/api/v1/playbacks/p1/delivery", limitMillis = 500)

        val tookMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt)
        assertEquals(ServerReply.NoAnswer, answer)
        assertTrue("the bounded get took $tookMs ms", tookMs < TimeUnit.SECONDS.toMillis(5))
    }

    @Test
    fun reportsWithTheSameEffectiveTimeoutReuseOneClient() {
        val signedIn = signedIn()
        val first = signedIn.reportClient(2_000)
        val same = signedIn.reportClient(2_000)
        val other = signedIn.reportClient(5_000)
        val capped = signedIn.reportClient(TimeUnit.SECONDS.toMillis(REPORT_LIMIT_SECONDS))
        val overCap = signedIn.reportClient(TimeUnit.SECONDS.toMillis(REPORT_LIMIT_SECONDS + 30))

        assertSame(first, same)
        assertNotSame(first, other)
        assertSame(capped, overCap)
        assertEquals(2_000, first.callTimeoutMillis)
        assertEquals(5_000, other.callTimeoutMillis)
        assertEquals(TimeUnit.SECONDS.toMillis(REPORT_LIMIT_SECONDS).toInt(), capped.callTimeoutMillis)
    }

    @Test
    fun anAskTheCallerStopsWaitingForEndsThere() {
        server.enqueue(json(200, "{}").newBuilder().headersDelay(16, TimeUnit.SECONDS).build())
        val signedIn = signedIn()

        val startedAt = System.nanoTime()
        val answer = runBlocking { withTimeoutOrNull(500) { signedIn.ask("/api") } }

        val tookMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt)
        assertNull(answer)
        assertTrue("the ask took $tookMs ms", tookMs < TimeUnit.SECONDS.toMillis(5))
    }

    @Test
    fun anAskCarriesTheCredentialAndReadsNothingARedirectSays() {
        server.enqueue(json(200, """{"release":"1"}"""))
        server.enqueue(MockResponse.Builder().code(302).addHeader("Location", elsewhere.url("/").toString()).body("{}").build())
        val signedIn = signedIn()

        val answered = runBlocking { signedIn.ask("/api") } as ServerReply.Answer
        val redirected = runBlocking { signedIn.ask("/api") } as ServerReply.Answer

        assertEquals(200 to """{"release":"1"}""", answered.status to answered.body)
        assertEquals(302 to "", redirected.status to redirected.body)
        assertEquals("Bearer ${ContractExamples.credential}", server.takeRequest().headers["Authorization"])
        assertEquals(0, elsewhere.requestCount)
    }

    @Test
    fun anAnswerTooLargeToBeJellyscalesIsNoAnswer() {
        server.enqueue(json(200, "{}".padEnd(4 * 1024 * 1024 + 1, ' ')))

        assertEquals(ServerReply.NoAnswer, signedIn().get("/api/v1/films"))
    }

    @Test
    fun meSaysWhoThisDeviceIsSignedInAs(): Unit = runBlocking {
        server.dispatcher = fake

        assertEquals(Answered.Ok(Me(accountName = "Ada", isOperator = false)), signedIn().me())
        assertEquals(Answered.Refused("not-signed-in", "sign-in"), signedIn(credential = "Another-credential").me())
    }

    @Test
    fun signingOutEndsTheSignInOnTheServerAndSendsTheCredentialNoMore() {
        server.dispatcher = fake
        val signedIn = signedIn()

        assertEquals(Answered.Ok(Unit), signedIn.signOut())

        assertEquals(listOf(ContractExamples.credential), fake.signedOut)
        assertTrue(signIns.signedIn.value.isEmpty())
        assertEquals(ServerReply.NoAnswer, signedIn.get("/api/v1/me"))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun aSignInTheServerHadAlreadyEndedIsSignedOut() {
        server.enqueue(ContractExamples.refusal("not-signed-in"))

        assertEquals(Answered.Ok(Unit), signedIn().signOut())
    }

    @Test
    fun aSignOutTheServerDidNotHearStillForgetsTheSignIn() {
        val signedIn = signedIn()
        server.close()

        assertEquals(Answered.NoAnswer, signedIn.signOut())

        assertTrue(signIns.signedIn.value.isEmpty())
        assertEquals(ServerReply.NoAnswer, signedIn.get("/api/v1/me"))
    }

    @Test
    fun aViewersSignOutEndsTheSignInOnceTheServerHas(): Unit = runBlocking {
        server.dispatcher = fake
        val signedIn = signedIn()

        assertEquals(Answered.Ok(SignOut.Ended), signedIn.signOutOnceTheServerSaysSo())

        assertEquals(listOf(ContractExamples.credential), fake.signedOut)
        assertTrue(signIns.signedIn.value.isEmpty())
        assertEquals(ServerReply.NoAnswer, signedIn.get("/api/v1/me"))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun aViewersSignOutTheServerDidNotHearKeepsTheSignInAndSendsNothingMore(): Unit = runBlocking {
        val signedIn = signedIn()
        server.close()

        assertEquals(Answered.NoAnswer, signedIn.signOutOnceTheServerSaysSo())

        assertEquals(listOf(signedIn), signIns.signedIn.value)
        assertEquals(ServerReply.NoAnswer, signedIn.get("/api/v1/me"))
    }

    @Test
    fun aViewersSignOutTheServerRefusesKeepsTheSignIn(): Unit = runBlocking {
        server.enqueue(MockResponse.Builder().code(503).build())
        val signedIn = signedIn()

        assertEquals(Answered.Failed, signedIn.signOutOnceTheServerSaysSo())

        assertEquals(listOf(signedIn), signIns.signedIn.value)
    }

    @Test
    fun aViewersSignOutOfASignInTheServerHadAlreadyEndedForgetsIt(): Unit = runBlocking {
        server.enqueue(ContractExamples.refusal("not-signed-in"))
        val signedIn = signedIn()

        assertEquals(Answered.Ok(SignOut.HadEnded), signedIn.signOutOnceTheServerSaysSo())

        assertTrue(signIns.signedIn.value.isEmpty())
    }

    // A viewer who stops waiting stays signed in, and the server is asked no longer.
    @Test
    fun aViewersSignOutTheyStopWaitingForKeepsTheSignIn(): Unit = runBlocking {
        server.enqueue(MockResponse.Builder().code(204).headersDelay(16, TimeUnit.SECONDS).build())
        val signedIn = signedIn()

        assertNull(withTimeoutOrNull(500) { signedIn.signOutOnceTheServerSaysSo() })

        assertEquals(listOf(signedIn), signIns.signedIn.value)
    }

    // A sign-in just approved is the one in use; choosing another switches it, and only one this app holds may be
    // chosen.
    @Test
    fun theAccountInUseIsTheOneJustSignedInUntilAnotherIsChosen() {
        val first = signedIn("first-credential")
        val second = signedIn("second-credential")

        assertEquals(second, signIns.active.value)
        signIns.choose(first)
        assertEquals(first, signIns.active.value)
        signIns.choose(SignedInServer(address("https://other.example.com"), "other", Dns.SYSTEM, 0) {})
        assertEquals(first, signIns.active.value)
    }

    // A sign-in the app gives up leaves no account in use, and the rest stay held, ready to be chosen.
    @Test
    fun aSignInGoneLeavesNoAccountInUseAndKeepsTheRest() {
        val first = signedIn("first-credential")
        val second = signedIn("second-credential")
        server.enqueue(MockResponse.Builder().code(204).build())

        second.signOut()

        assertNull(signIns.active.value)
        assertEquals(listOf(first), signIns.signedIn.value)
        signIns.choose(first)
        assertEquals(first, signIns.active.value)
    }

    private fun address(url: String) = when (val parsed = ServerAddress.parse(url)) {
        is ParsedAddress.Ready -> parsed.address
        is ParsedAddress.NeedsWarning -> parsed.address
        else -> error("not a usable address")
    }

    private fun signedIn(credential: String = ContractExamples.credential): SignedInServer {
        // The address the server listens on: its URL names "localhost", which may reach another program here first.
        val typed = "http://127.0.0.1:${server.port}${FakeJellyscale.BASE_PATH}/"
        val address = (ServerAddress.parse(typed) as ParsedAddress.NeedsWarning).address
        return signIns.add(address, credential, Dns.SYSTEM)
    }
}
