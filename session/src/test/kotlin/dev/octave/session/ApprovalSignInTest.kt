package dev.octave.session

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.SocketEffect
import okhttp3.Dns
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.InetAddress
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ApprovalSignInTest {
    private val scheduler = TestCoroutineScheduler()
    private val thisDevice = InetAddress.getByName("127.0.0.1")
    private val server = MockWebServer()
    private val elsewhere = MockWebServer()

    // Whole seconds, as the server's dates are written.
    private val startedAt = 1_796_400_000_000L
    private var serverClockAhead = 0L
    private val fake = FakeJellyscale { localNow() + serverClockAhead }
    private val signIns = SignIns()
    private val signIn = ApprovalSignIn(DEVICE_NAME, signIns, Dns.SYSTEM, ::localNow, callLimitMillis = 60_000)

    private fun localNow() = startedAt + scheduler.currentTime

    @Before
    fun start() {
        server.dispatcher = fake
        server.start(thisDevice, 0)
        elsewhere.start(thisDevice, 0)
    }

    @After
    fun stop() {
        server.close()
        elsewhere.close()
    }

    @Test
    fun aServerIsCheckedForWhatItCanDo() = runTest(StandardTestDispatcher(scheduler)) {
        assertEquals(ServerCheck.Ready, signIn.check(address()))

        fake.identity = json(200, ContractExamples.answer("identity", 200))
        assertEquals(ServerCheck.CantApproveTvs, signIn.check(address()))

        fake.identity = json(200, FakeJellyscale.identityServing(ContractExamples.operationIds(), version = "v2"))
        assertEquals(ServerCheck.VersionNotServed, signIn.check(address()))

        fake.identity = MockResponse.Builder().body("<html>A web page</html>").build()
        assertEquals(ServerCheck.NotJellyscale, signIn.check(address()))

        fake.identity = MockResponse.Builder().code(302).addHeader("Location", elsewhere.url("/api").toString()).build()
        assertEquals(ServerCheck.NotJellyscale, signIn.check(address()))
        assertEquals(0, elsewhere.requestCount)

        fake.identity = ContractExamples.refusal("unavailable")
        assertEquals(ServerCheck.NoAnswer, signIn.check(address()))

        server.close()
        assertEquals(ServerCheck.NoAnswer, signIn.check(address()))
    }

    @Test
    fun anAnswerTooLargeToBeJellyscalesIsNoAnswer() = runTest(StandardTestDispatcher(scheduler)) {
        fake.identity = json(200, paddedIdentity(LARGEST_BODY_BYTES + 1))

        assertEquals(ServerCheck.NoAnswer, signIn.check(address()))
    }

    @Test
    fun anAnswerThatNeverEndsIsNoAnswer() = runTest(StandardTestDispatcher(scheduler)) {
        // Each part comes well inside the wait for the next, so only a limit on the whole request ends it.
        fake.identity = json(200, paddedIdentity(100_000)).newBuilder().throttleBody(100, 100, TimeUnit.MILLISECONDS).build()
        val limited = ApprovalSignIn(DEVICE_NAME, signIns, Dns.SYSTEM, ::localNow, callLimitMillis = 2_000)

        assertEquals(ServerCheck.NoAnswer, limited.check(address()))
    }

    @Test
    fun anApprovedTvIsSignedInAndOnlyTheLibraryHoldsTheCredential() = runTest(StandardTestDispatcher(scheduler)) {
        fake.pollsBeforeApproval = 2

        val states = signIn.signIn(address()).toList()

        val started = JSONObject(ContractExamples.answer("startTvSignIn", 201))
        val expected = SignInState.Waiting(FakeJellyscale.CODES[1], startedAt + FakeJellyscale.CODE_LIFETIME_MILLIS, started.getString("approveAt"))
        assertEquals(listOf(expected, SignInState.SignedIn), states)

        val asked = fake.starts.single()
        assertEquals("android-tv", asked.getString("app"))
        assertEquals(DEVICE_NAME, asked.getString("name"))
        // Asked every pollAfter seconds, with the verifier behind the challenge.
        val pollAfter = started.getLong("pollAfter") * 1_000
        assertEquals(listOf(1, 2, 3).map { startedAt + it * pollAfter }, fake.finishedAt)
        fake.finishes.forEach { finish -> assertEquals(asked.getString("challenge"), FakeJellyscale.sha256(finish.getString("verifier"))) }

        val signedIn = signIns.signedIn.value.single()
        assertEquals(dev.octave.contract.Me(accountName = "Ada", isOperator = false), (signedIn.me() as Answered.Ok).value)
        (states + signedIn + signIns.signedIn.value).forEach { shown -> assertFalse(ContractExamples.credential in shown.toString()) }
    }

    @Test
    fun theCodeLivesItsTimeWhenTheTvsClockIsWrong() = runTest(StandardTestDispatcher(scheduler)) {
        serverClockAhead = 3_600_000L
        fake.pollsBeforeApproval = -1

        val waiting = signIn.signIn(address()).take(1).toList().single() as SignInState.Waiting

        assertEquals(startedAt + FakeJellyscale.CODE_LIFETIME_MILLIS, waiting.expiresAtMillis)
    }

    @Test
    fun aCodeTheServerEndsIsReplacedByANewOneWithItsOwnVerifier() = runTest(StandardTestDispatcher(scheduler)) {
        fake.finishAnswers.add(ContractExamples.refusal("sign-in-ended"))

        val states = signIn.signIn(address()).toList()

        assertEquals(listOf(FakeJellyscale.CODES[1], FakeJellyscale.CODES[2]), states.filterIsInstance<SignInState.Waiting>().map { it.code })
        assertEquals(SignInState.SignedIn, states.last())
        assertNotEquals(fake.starts[0].getString("challenge"), fake.starts[1].getString("challenge"))
        assertNotEquals(fake.finishes[0].getString("verifier"), fake.finishes[1].getString("verifier"))
    }

    @Test
    fun aCodeThatRunsOutIsReplacedByANewOne() = runTest(StandardTestDispatcher(scheduler)) {
        fake.pollsBeforeApproval = -1

        val states = signIn.signIn(address()).take(2).toList()

        val second = states[1] as SignInState.Waiting
        assertEquals(FakeJellyscale.CODES[2], second.code)
        assertEquals(startedAt + 2 * FakeJellyscale.CODE_LIFETIME_MILLIS, second.expiresAtMillis)
        assertTrue(fake.finishedAt.all { it < startedAt + FakeJellyscale.CODE_LIFETIME_MILLIS })
    }

    @Test
    fun theSameCodeIsAskedAboutAgainThroughFailuresAndRefusals() = runTest(StandardTestDispatcher(scheduler)) {
        fake.finishAnswers.addAll(
            listOf(
                ContractExamples.refusal("unavailable"),
                MockResponse.Builder().onResponseStart(SocketEffect.ShutdownConnection).build(),
                MockResponse.Builder().code(502).body("<html>Bad gateway</html>").build(),
                ContractExamples.refusal("account-off"),
                ContractExamples.refusal("account-off"),
            ),
        )

        val states = signIn.signIn(address()).toList()

        assertEquals(listOf(SignInState.Refused("account-off", "ask-operator"), SignInState.SignedIn), states.drop(1))
        assertEquals(1, fake.starts.size)
        assertEquals(setOf(FakeJellyscale.CODES[1]), fake.finishes.map { it.getString("code") }.toSet())
    }

    @Test
    fun aBusyServersWaitIsTaken() = runTest(StandardTestDispatcher(scheduler)) {
        fake.startAnswers.add(busy(seconds = 60))
        fake.finishAnswers.add(busy(seconds = 20))

        val states = signIn.signIn(address()).toList()

        assertEquals(SignInState.Busy(startedAt + 60_000), states.first())
        assertEquals(startedAt + 60_000 + FakeJellyscale.CODE_LIFETIME_MILLIS, (states[1] as SignInState.Waiting).expiresAtMillis)
        // The first poll after its pollAfter, the next after the busy server's 20 seconds.
        assertEquals(listOf(startedAt + 65_000, startedAt + 85_000), fake.finishedAt)
    }

    // Without a wait from the server, Octave waits its own and says the server named none.
    @Test
    fun aBusyServerWithoutAWaitIsSaid() = runTest(StandardTestDispatcher(scheduler)) {
        fake.startAnswers.add(busy(seconds = 60).newBuilder().removeHeader("Retry-After").build())

        val states = signIn.signIn(address()).toList()

        assertEquals(SignInState.Busy(startedAt + 5_000, waitGiven = false), states.first())
    }

    // A reason the contract doesn't name is said, by the action it carries or retry, and the same code is asked about
    // on the same schedule.
    @Test
    fun anUnknownRefusalToRetryIsSaidAndAskedAgainInTime() = runTest(StandardTestDispatcher(scheduler)) {
        fake.finishAnswers.addAll(
            listOf(
                json(400, """{"service":"jellyscale","reason":"later-reason","action":"retry"}"""),
                json(400, """{"service":"jellyscale","reason":"other-reason","action":"later-action"}"""),
            ),
        )

        val states = signIn.signIn(address()).toList()

        val expected = listOf(SignInState.Refused("later-reason", "retry"), SignInState.Refused("other-reason", "retry"), SignInState.SignedIn)
        assertEquals(expected, states.drop(1))
        assertEquals(listOf(1, 2, 3).map { startedAt + it * POLL_AFTER_MILLIS }, fake.finishedAt)
    }

    // A 408 is asked again after pollAfter, as every other failure is, never sent again at once.
    @Test
    fun aTimedOutFinishIsAskedAgainAfterPollAfter() = runTest(StandardTestDispatcher(scheduler)) {
        fake.finishAnswers.add(ContractExamples.refusal("request-timed-out"))

        val states = signIn.signIn(address()).toList()

        assertEquals(SignInState.SignedIn, states.last())
        assertEquals(listOf(1, 2).map { startedAt + it * POLL_AFTER_MILLIS }, fake.finishedAt)
    }

    @Test
    fun aRefusalBeforeACodeEndsSignIn() = runTest(StandardTestDispatcher(scheduler)) {
        fake.startAnswers.add(ContractExamples.refusal("invalid-request"))
        assertEquals(listOf(SignInState.Refused("invalid-request", "update-app")), signIn.signIn(address()).toList())

        fake.startAnswers.add(MockResponse.Builder().code(307).addHeader("Location", elsewhere.url("/").toString()).build())
        assertEquals(listOf(SignInState.Refused("", "check-address")), signIn.signIn(address()).toList())
        assertEquals(0, elsewhere.requestCount)

        server.close()
        assertEquals(listOf(SignInState.Refused("", "retry")), signIn.signIn(address()).toList())
    }

    @Test
    fun anAnswerTheServerHoldsIsWaitedFor() = runTest(StandardTestDispatcher(scheduler)) {
        fake.finishAnswers.add(
            json(201, ContractExamples.answer("finishTvSignIn", 201)).newBuilder().headersDelay(12, TimeUnit.SECONDS).build(),
        )

        assertEquals(SignInState.SignedIn, signIn.signIn(address()).toList().last())
        // Approved by the held answer, not a later one.
        assertEquals(1, fake.finishes.size)
    }

    // A jellyscale identity that would be Ready, padded to [bytes].
    private fun paddedIdentity(bytes: Long): String {
        val identity = FakeJellyscale.identityServing(ContractExamples.operationIds())
        return identity.padEnd(bytes.toInt(), ' ')
    }

    private fun busy(seconds: Int): MockResponse =
        ContractExamples.refusal("too-busy").newBuilder().setHeader("Retry-After", seconds).build()

    private fun address(): ServerAddress {
        // The address the server listens on: its URL names "localhost", which may reach another program here first.
        val typed = "http://127.0.0.1:${server.port}${FakeJellyscale.BASE_PATH}/"
        return (ServerAddress.parse(typed) as ParsedAddress.NeedsWarning).address
    }

    private companion object {
        const val DEVICE_NAME = "Living room TV"
        const val LARGEST_BODY_BYTES = 4L * 1024 * 1024
    }
}

// The pollAfter of the contract's example code, in milliseconds.
private val POLL_AFTER_MILLIS = JSONObject(ContractExamples.answer("startTvSignIn", 201)).getLong("pollAfter") * 1_000
