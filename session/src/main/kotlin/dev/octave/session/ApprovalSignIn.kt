package dev.octave.session

import dev.octave.contract.Action
import dev.octave.contract.TvSignIn as StartedCode
import dev.octave.contract.TvSignInFinish
import dev.octave.contract.TvSignInRequest
import dev.octave.contract.TvSignInWaiting
import dev.octave.contract.decodeDevice
import dev.octave.contract.decodeIdentity
import dev.octave.contract.decodeTvSignIn
import dev.octave.contract.decodeTvSignInWaiting
import dev.octave.contract.nextAction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.Dns
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

private const val APP = "android-tv"
private const val VERSION = "v1"
private const val IDENTITY_PATH = "/api"
private const val START_PATH = "/api/v1/tv-sign-ins"
private const val FINISH_PATH = "/api/v1/tv-sign-ins/finish"
private val TV_OPERATIONS = listOf("startTvSignIn", "finishTvSignIn")

private const val TOO_BUSY_STATUS = 429

// The refusals to retry the contract names for finishTvSignIn: a moment's failure, asked about again in silence. A
// reason it doesn't name is said, though it is retried the same way.
private val MOMENTS_FAILURES = setOf("request-timed-out", "too-busy", "failed", "unavailable")
private const val SIGN_IN_ENDED = "sign-in-ended"
private const val RETRY = "retry"
private const val CHECK_ADDRESS = "check-address"

// The server may hold finishTvSignIn for 20 seconds before it answers; the contract asks the TV to wait 35.
private const val ASKING_TIMEOUT_SECONDS = 40L

// The most one request may take, its answer read whole: past the 40 s wait, so a slow but real answer still arrives.
private const val ASKING_CALL_LIMIT_MILLIS = 60_000L

private const val SECOND_MILLIS = 1_000L

// A code lives 10 minutes. A server that says less than this is still asked again no sooner.
private const val CODE_LIFETIME_MILLIS = 600_000L
private const val SHORTEST_LIFETIME_MILLIS = 30_000L

// Retry-After when the server gives none, and the longest wait taken from it.
private const val BUSY_DEFAULT_SECONDS = 5L
private const val BUSY_LONGEST_SECONDS = 3_600L

// What a server may put in a code or a credential, so neither can change a page's address or a header.
private val CODE = Regex("^[A-Za-z0-9-]{4,32}$")
private val CREDENTIAL = Regex("^[A-Za-z0-9._~+/-]+=*$")

/** One code being waited on, with the verifier only this TV holds. */
private class Code(val code: String, val verifier: String, val expiresAtMillis: Long, var pollAfterMillis: Long)

/** What finishTvSignIn answered. */
private sealed interface Finish {
    class Approved(val credential: String) : Finish

    class Waiting(val pollAfterMillis: Long) : Finish

    class TooBusy(val retryMillis: Long) : Finish

    class Refused(val refused: SignInState.Refused) : Finish

    data object Ended : Finish

    data object Failed : Finish
}

/**
 * Signs a TV in by approval, as `startTvSignIn` and `finishTvSignIn` in the contract describe. It sends only to the
 * server's origin, through the same rules as [serverClient]. The credential goes straight into [signIns], and outlasts
 * the app only if they keep it.
 */
class ApprovalSignIn internal constructor(
    private val deviceName: String,
    private val signIns: SignIns,
    private val resolver: Dns,
    private val now: () -> Long,
    private val callLimitMillis: Long,
) : TvSignIn {
    /** [deviceName] is what the TV says it is, such as its model; the server shows it to whoever approves. */
    constructor(deviceName: String, signIns: SignIns) : this(deviceName, signIns, Dns.SYSTEM, System::currentTimeMillis, ASKING_CALL_LIMIT_MILLIS)

    override val keepsSignIn: Boolean get() = signIns.keepsSignIns

    override suspend fun check(address: ServerAddress): ServerCheck {
        val reply = askingClient(address).exchange(getRequest(address.at(IDENTITY_PATH))) ?: return ServerCheck.NoAnswer
        if (reply.status == 200) return checkOfIdentity(reply.body)
        if (isRetryStatus(reply.status)) return ServerCheck.NoAnswer
        return ServerCheck.NotJellyscale
    }

    override fun signIn(address: ServerAddress): Flow<SignInState> = flow {
        val client = askingClient(address)
        while (true) {
            val code = startCode(client, address) ?: return@flow
            if (approved(client, address, code)) return@flow
        }
    }

    // Emits the code, or why there is none. Null when sign-in ends without one.
    private suspend fun FlowCollector<SignInState>.startCode(client: OkHttpClient, address: ServerAddress): Code? {
        while (true) {
            // A new verifier for every code.
            val verifier = newVerifier()
            val body = Json.encodeToString(TvSignInRequest.serializer(), TvSignInRequest(APP, challengeOf(verifier), nameToSend()))
            val reply = client.exchange(postRequest(address.at(START_PATH), body))
            val started = reply?.takeIf { it.status == 201 }?.let(::startedIn)
            if (reply != null && started != null) {
                val code = Code(started.code, verifier, endOnThisClock(started.expiresAt, reply), pollAfterMillis(started.pollAfter))
                emit(SignInState.Waiting(code.code, code.expiresAtMillis, started.approveAt))
                return code
            }
            if (reply?.status != TOO_BUSY_STATUS) {
                emit(refusalOf(reply))
                return null
            }
            val wait = retryMillis(reply)
            emit(SignInState.Busy(now() + wait, waitGiven = retryAfterSeconds(reply) != null))
            delay(wait)
        }
    }

    // True once signed in; false when the code has ended and a new one is needed.
    private suspend fun FlowCollector<SignInState>.approved(client: OkHttpClient, address: ServerAddress, code: Code): Boolean {
        var wait = code.pollAfterMillis
        var lastRefusal: SignInState.Refused? = null
        while (true) {
            val left = code.expiresAtMillis - now()
            if (left <= 0) return false
            delay(minOf(wait, left))
            if (now() >= code.expiresAtMillis) return false
            val body = Json.encodeToString(TvSignInFinish.serializer(), TvSignInFinish(code.code, code.verifier))
            val answer = finishOf(client.exchange(postRequest(address.at(FINISH_PATH), body)))
            when (answer) {
                is Finish.Approved -> {
                    // Keeping it writes the disk and asks the Keystore, which the main thread must not wait on.
                    withContext(Dispatchers.IO) { signIns.add(address, answer.credential, resolver, now()) }
                    emit(SignInState.SignedIn)
                    return true
                }
                Finish.Ended -> return false
                is Finish.Waiting -> code.pollAfterMillis = answer.pollAfterMillis
                is Finish.Refused -> {
                    if (answer.refused != lastRefusal) emit(answer.refused)
                    lastRefusal = answer.refused
                }
                // A busy server's wait, or a moment's failure: the same code is asked about again.
                is Finish.TooBusy, Finish.Failed -> Unit
            }
            wait = if (answer is Finish.TooBusy) maxOf(code.pollAfterMillis, answer.retryMillis) else code.pollAfterMillis
        }
    }

    private fun finishOf(reply: Reply?): Finish {
        if (reply == null) return Finish.Failed
        if (reply.status == 201) return approvalIn(reply.body) ?: Finish.Failed
        if (reply.status == 202) return waitingIn(reply.body)?.let { Finish.Waiting(pollAfterMillis(it.pollAfter)) } ?: Finish.Failed
        if (reply.status == TOO_BUSY_STATUS) return Finish.TooBusy(retryMillis(reply))
        val refusal = refusalIn(reply) ?: return Finish.Failed
        if (refusal.reason == SIGN_IN_ENDED) return Finish.Ended
        // A refusal to try again, the action of any the app doesn't know, is a moment's failure too.
        val action = refusal.nextAction()
        if (action == Action.RETRY && refusal.reason in MOMENTS_FAILURES) return Finish.Failed
        return Finish.Refused(SignInState.Refused(refusal.reason, action.wire))
    }

    // The code's end on this device's clock. The server's clock says how long the code lives, so a TV whose clock is
    // wrong still waits its full time.
    private fun endOnThisClock(expiresAt: String, reply: Reply): Long {
        val ends = epochMillisOf(expiresAt) ?: return now() + CODE_LIFETIME_MILLIS
        val serverNow = reply.headers.getDate("Date")?.time ?: now()
        return now() + (ends - serverNow).coerceIn(SHORTEST_LIFETIME_MILLIS, CODE_LIFETIME_MILLIS)
    }

    private fun nameToSend(): String? = deviceName.trim().ifEmpty { null }

    private fun askingClient(address: ServerAddress): OkHttpClient =
        serverClient(address, resolver).newBuilder()
            // Every request is asked again on the contract's schedule, never at once by the client: a 408 waits for
            // pollAfter like any other failure.
            .retryOnConnectionFailure(false)
            .readTimeout(ASKING_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .callTimeout(callLimitMillis, TimeUnit.MILLISECONDS)
            .build()
}

private fun checkOfIdentity(body: String): ServerCheck {
    val identity = runCatching { decodeIdentity(body) }.getOrNull() ?: return ServerCheck.NotJellyscale
    val served = identity.versions.firstOrNull { it.version.equals(VERSION, ignoreCase = true) } ?: return ServerCheck.VersionNotServed
    if (!served.operations.containsAll(TV_OPERATIONS)) return ServerCheck.CantApproveTvs
    return ServerCheck.Ready
}

private fun startedIn(reply: Reply): StartedCode? {
    val started = runCatching { decodeTvSignIn(reply.body) }.getOrNull() ?: return null
    if (!CODE.matches(started.code)) return null
    return started
}

private fun approvalIn(body: String): Finish.Approved? {
    val device = runCatching { decodeDevice(body) }.getOrNull() ?: return null
    if (!CREDENTIAL.matches(device.credential)) return null
    return Finish.Approved(device.credential)
}

private fun waitingIn(body: String): TvSignInWaiting? = runCatching { decodeTvSignInWaiting(body) }.getOrNull()

// A jellyscale refusal says what to do; any other answer is judged by its status, as the contract says.
private fun refusalOf(reply: Reply?): SignInState.Refused {
    if (reply == null) return SignInState.Refused("", RETRY)
    val refusal = refusalIn(reply)
    if (refusal != null) return SignInState.Refused(refusal.reason, refusal.action)
    if (isRetryStatus(reply.status)) return SignInState.Refused("", RETRY)
    return SignInState.Refused("", CHECK_ADDRESS)
}

private fun isRetryStatus(status: Int): Boolean = status >= 500 || status == 408 || status == TOO_BUSY_STATUS

private fun pollAfterMillis(seconds: Int): Long = seconds.toLong().coerceAtLeast(1) * SECOND_MILLIS

private fun retryMillis(reply: Reply): Long {
    val seconds = retryAfterSeconds(reply) ?: BUSY_DEFAULT_SECONDS
    return seconds.coerceIn(1, BUSY_LONGEST_SECONDS) * SECOND_MILLIS
}

// The wait the server named, or null where it named none Octave can read.
private fun retryAfterSeconds(reply: Reply): Long? = reply.headers["Retry-After"]?.trim()?.toLongOrNull()
