package dev.octave.session

import android.content.Context
import dev.octave.contract.LanguagePreferences
import dev.octave.contract.Me
import dev.octave.contract.Profile
import dev.octave.contract.ProfileName
import dev.octave.contract.ProfileSelection
import dev.octave.contract.SignedInDevice
import dev.octave.contract.decodeDeviceList
import dev.octave.contract.decodeLanguagePreferences
import dev.octave.contract.decodeMe
import dev.octave.contract.decodeProfile
import dev.octave.contract.decodeProfileList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.Dns
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

// The contract asks an app to wait at least 15 seconds for an answer.
private const val ANSWER_TIMEOUT_SECONDS = 20L

// The most one request may take, its answer read whole.
private const val CALL_LIMIT_SECONDS = 60L

// The most a playback report may take, its connection included: a slow reconnect takes from the answer, at most the
// ten-second connect timeout every call keeps, which leaves 20 s over the contract's 15 s minimum. The next report is
// due inside the binding gate's 45 s.
internal const val REPORT_LIMIT_SECONDS = 30L

private const val ME_PATH = "/api/v1/me"
private const val SIGN_OUT_PATH = "/api/v1/sign-out"
private const val DEVICES_PATH = "/api/v1/devices"
private const val PROFILES_PATH = "/api/v1/profiles"
private const val LANGUAGES_PATH = "/api/v1/preferences/languages"
private const val SELECTED_PROFILE_PATH = "/api/v1/profiles/selected"
private const val NOT_SIGNED_IN = "not-signed-in"

private const val HEX = "0123456789ABCDEF"

// Escapes a value as one path segment, leaving only RFC 3986 unreserved characters as themselves.
internal fun encodedPathSegment(value: String): String = buildString {
    for (byte in value.toByteArray(Charsets.UTF_8)) {
        val code = byte.toInt() and 0xFF
        val plain = code in 'a'.code..'z'.code || code in 'A'.code..'Z'.code || code in '0'.code..'9'.code ||
            code == '-'.code || code == '.'.code || code == '_'.code || code == '~'.code
        if (plain) {
            append(code.toChar())
            continue
        }
        append('%')
        append(HEX[code shr 4])
        append(HEX[code and 0x0F])
    }
}

/** One answer from the server: its status and body, or that there was none. */
sealed interface ServerReply {
    /**
     * A body may hold a media link, so it is never printed. A redirect's body is never kept. `endsSoon` is the value
     * of the one `Jellyscale-Ends-Soon` header the answer carried, none if it carried none or several, and
     * `deliveryRevision` that of the one `Jellyscale-Delivery-Revision` header.
     */
    class Answer(
        val status: Int,
        val body: String,
        val endsSoon: String? = null,
        val deliveryRevision: String? = null,
    ) : ServerReply {
        override fun toString(): String = "Answer($status, [redacted])"
    }

    data object NoAnswer : ServerReply
}

/** What the server answered to one of Session's own requests. */
sealed interface Answered<out T> {
    data class Ok<T>(val value: T) : Answered<T>

    /** The contract's reason and action, as the server sent them, known to Octave or not. */
    data class Refused(val reason: String, val action: String) : Answered<Nothing>

    /** The server answered as something else, or nothing was asked. */
    data object Failed : Answered<Nothing>

    /** The server couldn't be reached, or gave no answer in time. */
    data object NoAnswer : Answered<Nothing>
}

/** How a sign-in the viewer signed out of came to its end. */
enum class SignOut {
    /** The server ended it when asked. */
    Ended,

    /** The server had ended it before. */
    HadEnded,
}

/**
 * The sign-ins this app holds, oldest first. [SignIns.open] keeps them in the protected store, so they outlast the
 * app; `SignIns()` holds them in memory only. One of them is [active]: the account whose library and history show.
 */
class SignIns internal constructor(private val store: SignInStore?) {
    /** Sign-ins that last only while the app runs. */
    constructor() : this(null)

    private val held = MutableStateFlow<List<SignedInServer>>(emptyList())

    val signedIn: StateFlow<List<SignedInServer>> = held.asStateFlow()

    // Null until an account is chosen, and again when the chosen one is given up: Choose an account is shown then.
    private val chosen = MutableStateFlow<SignedInServer?>(null)

    /** The account in use, whose library and history show; null while none is chosen. */
    val active: StateFlow<SignedInServer?> = chosen.asStateFlow()

    /** Whether a sign-in outlasts the app. */
    val keepsSignIns: Boolean get() = store != null

    /**
     * Adds a sign-in the server has approved, on this device's clock [signedInOnMillis], and makes it the account in
     * use: Home opens for it, with nothing left to choose.
     */
    fun add(
        server: ServerAddress,
        credential: String,
        resolver: Dns,
        signedInOnMillis: Long = System.currentTimeMillis(),
    ): SignedInServer {
        val signedIn = SignedInServer(server, credential, resolver, signedInOnMillis, ::forget)
        change { it + signedIn }
        synchronized(this) { chosen.value = signedIn }
        return signedIn
    }

    /** Makes [signedIn] the account in use; one no longer held is ignored. */
    fun choose(signedIn: SignedInServer): Unit = synchronized(this) {
        if (signedIn in held.value) chosen.value = signedIn
    }

    // A sign-in gone from memory must not stay readable on disk. When the rest cannot be saved without it, every
    // kept sign-in is made unreadable; the others last until the app ends, or are kept again by the next change.
    // The lock covers the clear too, so a sign-in kept meanwhile is not wiped with the rest.
    private fun forget(gone: SignedInServer): Unit = synchronized(this) {
        if (chosen.value === gone) chosen.value = null
        if (change { it - gone }) return
        try {
            store?.clear()
        } catch (_: Exception) {
            // shortcut: a Keystore that can delete no key may bring the sign-in back after a restart, where the server
            // refuses it if it heard the sign-out; tell the viewer once a screen can say so.
            Unit
        }
    }

    // True once the change is kept. When it is not, memory still changes: this run goes on with it.
    private fun change(update: (List<SignedInServer>) -> List<SignedInServer>): Boolean = synchronized(this) {
        held.update(update)
        val store = store ?: return true
        try {
            store.save(held.value.mapNotNull(SignedInServer::kept))
            true
        } catch (_: Exception) {
            // The Keystore fails with checked and unchecked exceptions alike, differing by device.
            false
        }
    }

    companion object {
        /** Sign-ins kept in the protected store, with those it held already. Reads the disk and the Keystore. */
        suspend fun open(context: Context): SignIns = withContext(Dispatchers.IO) { opened(SignInStore(context)) }

        internal fun opened(store: SignInStore): SignIns {
            val signIns = SignIns(store)
            signIns.held.value = store.load().map { kept ->
                SignedInServer(kept.server, kept.credential, Dns.SYSTEM, kept.signedInOnMillis, signIns::forget)
            }
            return signIns
        }
    }
}

/**
 * The one signed-in client: every request that needs the sign-in goes through one of these. It sends the credential
 * as a Bearer only to [server]'s origin, follows no redirect, and gives no way to read the credential.
 *
 * Every call that doesn't suspend blocks: make none on the main thread. Each path is the server's own, already
 * percent-encoded, and goes after the address's base path.
 */
class SignedInServer internal constructor(
    val server: ServerAddress,
    credential: String,
    resolver: Dns,
    /** When the server approved this sign-in, on this device's clock: Choose an account shows the day. */
    val signedInOnMillis: Long,
    private val forget: (SignedInServer) -> Unit,
) {
    // Null once signed out, so nothing more is sent with it.
    @Volatile
    private var credential: String? = credential

    // What the store keeps for this sign-in, or null once signed out.
    internal val kept: SignIn? get() = credential?.let { SignIn(server, it, signedInOnMillis) }

    // Refuses any other origin; only sign-out sets the credential itself.
    private val bare = serverClient(server, resolver).newBuilder()
        .readTimeout(ANSWER_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .callTimeout(CALL_LIMIT_SECONDS, TimeUnit.SECONDS)
        .build()

    // The base client refuses any other origin before this adds the credential.
    private val http = bare.newBuilder()
        .addInterceptor(Interceptor { chain -> chain.proceed(withCredential(chain.request())) })
        .build()

    // Reuses one derived client per report timeout so repeated reports share the pool without rebuilding a client.
    private val reportClients = ConcurrentHashMap<Long, OkHttpClient>()

    /**
     * A playback's report: given up at [limitMillis], and never later than [REPORT_LIMIT_SECONDS], so a report the
     * server hardly answers holds the next one for no longer. Every other call keeps the whole [CALL_LIMIT_SECONDS].
     */
    fun postReport(path: String, json: String, limitMillis: Long): ServerReply =
        send(reportClient(limitMillis), postRequest(server.at(path), json))

    internal fun reportClient(limitMillis: Long): OkHttpClient {
        val limit = limitMillis.coerceAtMost(TimeUnit.SECONDS.toMillis(REPORT_LIMIT_SECONDS))
        return reportClients.computeIfAbsent(limit) { timeout ->
            http.newBuilder().callTimeout(timeout, TimeUnit.MILLISECONDS).build()
        }
    }

    /** As [get] with no query, given up at [limitMillis] at most, and never later than [REPORT_LIMIT_SECONDS]. */
    fun get(path: String, limitMillis: Long): ServerReply =
        send(reportClient(limitMillis), getRequest(server.at(path)))

    /** [query]'s values are not encoded yet. */
    fun get(path: String, query: Map<String, String> = emptyMap()): ServerReply {
        val url = server.at(path).newBuilder()
        query.forEach { (name, value) -> url.addQueryParameter(name, value) }
        return send(getRequest(url.build()))
    }

    /** As [get] with no query, but suspends rather than blocks: cancelling the caller cancels the request. */
    suspend fun ask(path: String): ServerReply = replyOf(http.exchange(getRequest(server.at(path))))

    /** Sends [json], a JSON object. */
    fun post(path: String, json: String): ServerReply = send(postRequest(server.at(path), json))

    /** As [post], but suspends as [ask] does, so cancelling the caller cancels the request. */
    suspend fun ask(path: String, json: String): ServerReply =
        replyOf(http.exchange(postRequest(server.at(path), json)))

    fun put(path: String, json: String): ServerReply = send(putRequest(server.at(path), json))

    fun delete(path: String): ServerReply = send(deleteRequest(server.at(path)))

    /** The devices signed in as this person, newest sign-in first; a malformed answer is a failure. */
    suspend fun listDevices(): Answered<List<SignedInDevice>> {
        val reply = http.exchange(getRequest(server.at(DEVICES_PATH)))
        return decoded(reply) { decodeDeviceList(it).devices }
    }

    /** The profiles of this account; the one marked current is the one this device is signed in as. */
    suspend fun listProfiles(): Answered<List<Profile>> {
        val reply = http.exchange(getRequest(server.at(PROFILES_PATH)))
        return decoded(reply) { decodeProfileList(it).profiles }
    }

    /**
     * Adds a profile to this account, and answers it with its name as the server keeps it. This device goes on as the
     * profile it was: [selectProfile] changes that. [Answered.Failed] and [Answered.NoAnswer] may follow a profile the
     * server did add: [listProfiles] says.
     */
    suspend fun createProfile(name: String): Answered<Profile> {
        val json = Json.encodeToString(ProfileName.serializer(), ProfileName(name))
        val reply = http.exchange(postRequest(server.at(PROFILES_PATH), json))
        return decoded(reply, success = 201, ::decodeProfile)
    }

    /** Renames the profile [id] from [listProfiles], and answers it with its name as the server keeps it. */
    suspend fun renameProfile(id: String, name: String): Answered<Profile> {
        if (!isOneSegment(id)) return Answered.Failed
        val json = Json.encodeToString(ProfileName.serializer(), ProfileName(name))
        val path = "$PROFILES_PATH/${encodedPathSegment(id)}/name"
        return decoded(http.exchange(putRequest(server.at(path), json)), ::decodeProfile)
    }

    // One language call at a time: a read during a save would answer what the save is about to replace.
    private val languageCalls = Mutex()

    /** The languages the current profile keeps, on every device it is chosen on, once any save on its way is done. */
    suspend fun languagePreferences(): Answered<LanguagePreferences> = languageCalls.withLock {
        val reply = http.exchange(getRequest(server.at(LANGUAGES_PATH)))
        decoded(reply, ::decodeLanguagePreferences)
    }

    /** Keeps the whole of [languages] for the current profile, and answers what was kept. */
    suspend fun keepLanguagePreferences(
        languages: LanguagePreferences,
    ): Answered<LanguagePreferences> = languageCalls.withLock {
        val json = Json.encodeToString(LanguagePreferences.serializer(), languages)
        val reply = http.exchange(putRequest(server.at(LANGUAGES_PATH), json))
        decoded(reply, ::decodeLanguagePreferences)
    }

    private val profileChanges = Mutex()

    /**
     * Runs [saves] whole before any [selectProfile] asked for later: the server keeps a save for whichever profile is
     * current, so none may still be on its way as that changes.
     */
    suspend fun <Kept> asTheCurrentProfile(saves: suspend () -> Kept): Kept = profileChanges.withLock { saves() }

    /**
     * Makes this device act as the profile [id] from [listProfiles], sent as the server gave it, once every save in
     * [asTheCurrentProfile] is done. The credential stays the same. [Answered.Failed] and [Answered.NoAnswer] may
     * follow a selection the server did make: [listProfiles] says which is current.
     */
    suspend fun selectProfile(id: String): Answered<Unit> {
        val json = Json.encodeToString(ProfileSelection.serializer(), ProfileSelection(id))
        val reply = profileChanges.withLock { http.exchange(putRequest(server.at(SELECTED_PROFILE_PATH), json)) }
        if (reply?.status == 204) return Answered.Ok(Unit)
        return failureOf(reply)
    }

    /** Ends the sign-in of [deviceId], escaped as one path segment. */
    suspend fun signOutDevice(deviceId: String): Answered<Unit> {
        if (!isOneSegment(deviceId)) return Answered.Failed
        val path = "$DEVICES_PATH/${encodedPathSegment(deviceId)}"
        val reply = http.exchange(deleteRequest(server.at(path)))
        if (reply?.status == 204) return Answered.Ok(Unit)
        return failureOf(reply)
    }

    /** Who this device is signed in as. */
    suspend fun me(): Answered<Me> {
        val reply = http.exchange(getRequest(server.at(ME_PATH)))
        return decoded(reply, ::decodeMe)
    }

    /**
     * Ends this sign-in on the server and forgets it here, in memory and on disk, whatever the server answers:
     * nothing is sent with it again. [Answered.Ok] means the server has ended it, or had already; otherwise it may
     * still be in the person's list of devices, where they can sign it out. A second call sends nothing and fails.
     */
    fun signOut(): Answered<Unit> {
        val taken = synchronized(this) { credential.also { credential = null } } ?: return Answered.Failed
        // Forgotten before the server is asked, which can take a minute: a restart meanwhile must not bring it back.
        forget(this)
        val request = postRequest(server.at(SIGN_OUT_PATH), "{}").newBuilder().header("Authorization", "Bearer $taken").build()
        val reply = bare.exchangeNow(request)
        if (reply?.status == 204) return Answered.Ok(Unit)
        val failure = failureOf(reply)
        if (failure is Answered.Refused && failure.reason == NOT_SIGNED_IN) return Answered.Ok(Unit)
        return failure
    }

    /**
     * Ends this sign-in on the server, and forgets it here only once the server says it has ended: a sign-out the
     * viewer asked for, so a TV that can't reach the server keeps the account and can ask again. [signOut] stays for
     * a server that has refused the credential, which nothing can be played with again. Cancelling the caller stops the
     * wait and keeps the account.
     */
    suspend fun signOutOnceTheServerSaysSo(): Answered<SignOut> {
        val taken = synchronized(this) { credential } ?: return Answered.Failed
        val request = postRequest(server.at(SIGN_OUT_PATH), "{}").newBuilder().header("Authorization", "Bearer $taken").build()
        val reply = bare.exchange(request)
        val hadEnded = (failureOf(reply) as? Answered.Refused)?.reason == NOT_SIGNED_IN
        if (reply?.status != 204 && !hadEnded) return failureOf(reply)
        val endedNow = synchronized(this) {
            if (credential != taken) return@synchronized false
            credential = null
            true
        }
        // Forgotten to the end even if the viewer stops waiting now, so no sign-in without its credential stays held.
        if (endedNow) withContext(NonCancellable + Dispatchers.IO) { forget(this@SignedInServer) }
        return Answered.Ok(if (hadEnded) SignOut.HadEnded else SignOut.Ended)
    }

    override fun toString(): String = "SignedInServer([redacted])"

    private fun send(request: Request): ServerReply = send(http, request)

    private fun send(client: OkHttpClient, request: Request): ServerReply = replyOf(client.exchangeNow(request))

    private fun replyOf(reply: Reply?): ServerReply {
        if (reply == null) return ServerReply.NoAnswer
        // A redirect is a failure, and nothing it says is read.
        if (reply.isRedirect) return ServerReply.Answer(reply.status, "")
        return ServerReply.Answer(
            reply.status,
            reply.body,
            endsSoon = reply.headers.values("Jellyscale-Ends-Soon").singleOrNull(),
            deliveryRevision = reply.headers.values("Jellyscale-Delivery-Revision").singleOrNull(),
        )
    }

    private fun withCredential(request: Request): Request {
        val held = credential ?: throw IOException("Signed out")
        return request.newBuilder().header("Authorization", "Bearer $held").build()
    }
}

// An empty id or a dot segment would resolve to another path, not to the one thing it names.
private fun isOneSegment(id: String) = id.isNotEmpty() && id != "." && id != ".."

private fun <T : Any> decoded(reply: Reply?, decode: (String) -> T): Answered<T> = decoded(reply, success = 200, decode)

// A malformed answer is a failure.
private fun <T : Any> decoded(reply: Reply?, success: Int, decode: (String) -> T): Answered<T> {
    if (reply?.status != success) return failureOf(reply)
    return runCatching { decode(reply.body) }.getOrNull()?.let { Answered.Ok(it) } ?: Answered.Failed
}

private fun failureOf(reply: Reply?): Answered<Nothing> {
    if (reply == null) return Answered.NoAnswer
    val refusal = refusalIn(reply) ?: return Answered.Failed
    return Answered.Refused(refusal.reason, refusal.action)
}
