package dev.octave.tv.library

import android.util.LruCache
import dev.octave.catalog.pictureAddress
import dev.octave.contract.Action
import dev.octave.contract.decodeRefusal
import dev.octave.contract.nextAction
import dev.octave.session.SignIns
import dev.octave.session.SignedInServer
import dev.octave.tv.pictures.Fetched
import dev.octave.tv.pictures.KeptColours
import dev.octave.tv.pictures.PictureSource
import dev.octave.tv.pictures.Pictures
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resume

private const val OK = 200

// A refusal is a few lines; anything longer is no refusal.
private const val LARGEST_REFUSAL_BYTES = 16L * 1024

// Output format requested for sized thumbnails (omits `Vary: Accept` so disk cache hits cleanly).
private const val SIZED_FORMAT = "webp"

// Bounded memory of sized requests that failed, so we fall back straight to the original without retrying forever.
private const val FAILED_TIERS_MAX = 512

// The pictures of the server the TV is latest signed in to. A picture loads without a sign-in (the contract), so its
// request goes through Session's client for that server that holds no credential: it reaches only the server's origin
// and follows no redirect, and [KeptPictures] keeps what it downloads. The credential is never sent with a picture. A
// picture's address is never logged. A picture no longer wanted stops downloading at once.
internal class ServerPictures(
    private val signIns: SignIns,
    private val kept: KeptPictures,
    // The account whose pictures these fetch ahead of its choice; null for the ones drawn, of the sign-in in use.
    private val aheadOf: SignedInServer? = null,
) : PictureSource {
    private class HeldClient(val signedIn: SignedInServer, val client: OkHttpClient)

    private var held: HeldClient? = null
    private val failedTiers = LruCache<String, Boolean>(FAILED_TIERS_MAX)

    override val server: String
        get() = signedIn()?.server?.url?.toString().orEmpty()

    private fun signedIn(): SignedInServer? = aheadOf ?: signIns.active.value

    // A picture's name is its path, as the server gave it. One wanted while it is downloading ahead is waited for, and
    // then found in the folder.
    override suspend fun fetch(name: String): Fetched = fetch(name, widthTier = null)

    override suspend fun awaitReady(name: String) {
        signedIn()?.let { kept.downloadedAhead(it, name) }
    }

    override suspend fun fetch(name: String, widthTier: Int?): Fetched {
        awaitReady(name)
        return fetchReady(name, widthTier)
    }

    override suspend fun fetchReady(name: String, widthTier: Int?): Fetched {
        val sizedTier = widthTier?.takeUnless { isSizedFailed(name, it) }
        if (aheadOf == null) return fetchWithFallback(name, sizedTier)
        return kept.downloadingAhead(aheadOf, name) { fetchWithFallback(name, sizedTier) }
    }

    override fun markSizedFailed(name: String, widthTier: Int) {
        synchronized(failedTiers) { failedTiers.put(tierKey(name, widthTier), true) }
    }

    private fun isSizedFailed(name: String, widthTier: Int): Boolean =
        synchronized(failedTiers) { failedTiers.get(tierKey(name, widthTier)) == true }

    private fun tierKey(name: String, widthTier: Int): String = "$widthTier|$name"

    private suspend fun fetchWithFallback(name: String, widthTier: Int?): Fetched {
        if (widthTier == null) return download(name, widthTier = null).toFetched()
        return when (val sized = download(name, widthTier)) {
            is DownloadAnswer.Bytes -> Fetched.Bytes(sized.bytes)
            DownloadAnswer.Later -> Fetched.Later
            // Only an actual non-retry server refusal blacklists the sized tier and falls back to the original;
            // a dropped or cut connection must neither blacklist the tier nor send a second request while down.
            DownloadAnswer.Refused -> {
                markSizedFailed(name, widthTier)
                download(name, widthTier = null).toFetched()
            }
            DownloadAnswer.ConnectionFailed -> Fetched.Missing
        }
    }

    private suspend fun download(name: String, widthTier: Int?): DownloadAnswer = suspendCancellableCoroutine { waiting ->
        if (!started(name, widthTier, waiting)) waiting.resume(DownloadAnswer.ConnectionFailed)
    }

    // Started under the lock a former client is released under, so no picture is asked of a server once it is left.
    private fun started(name: String, widthTier: Int?, waiting: CancellableContinuation<DownloadAnswer>): Boolean = synchronized(this) {
        val current = clientFor(signedIn()) ?: return false
        val format = if (widthTier != null) SIZED_FORMAT else null
        val address = pictureAddress(name, current.signedIn.server.url, widthTier, format)?.toHttpUrlOrNull() ?: return false
        current.client.newCall(Request.Builder().url(address).build()).answerTo(waiting)
        return true
    }

    // One client per sign-in, so its connections are kept between pictures. The first picture asked for once
    // another sign-in, or none, has taken its place stops the former client's pictures, closes its connections and
    // forgets the pictures drawn from it. Until then a picture drawn already can still show: posters need no sign-in.
    // Called only under the lock.
    private fun clientFor(signedIn: SignedInServer?): HeldClient? {
        held?.takeIf { it.signedIn === signedIn }?.let { return it }
        held?.let(::release)
        held = signedIn?.let { signedIn -> kept.clientFor(signedIn)?.let { HeldClient(signedIn, it) } }
        return held
    }

    private fun release(former: HeldClient) {
        former.client.dispatcher.cancelAll()
        former.client.connectionPool.evictAll()
        synchronized(failedTiers) { failedTiers.evictAll() }
        Pictures.forgetAll()
        KeptColours.forgetAll()
    }
}

// Internal download outcome distinguishing a server refusal (safe to remember and fall back to original) from a
// dropped or cut connection (must not blacklist the sized tier or send a second request while down).
private sealed interface DownloadAnswer {
    class Bytes(val bytes: ByteArray) : DownloadAnswer
    data object Later : DownloadAnswer
    data object Refused : DownloadAnswer
    data object ConnectionFailed : DownloadAnswer

    fun toFetched(): Fetched = when (this) {
        is Bytes -> Fetched.Bytes(bytes)
        Later -> Fetched.Later
        Refused, ConnectionFailed -> Fetched.Missing
    }
}

// Cancelling the caller cancels the call, which closes its connection mid-answer.
private fun Call.answerTo(waiting: CancellableContinuation<DownloadAnswer>) {
    waiting.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) = waiting.resume(DownloadAnswer.ConnectionFailed)

        override fun onResponse(call: Call, response: Response) {
            val fetched = try {
                response.use { pictureIn(call, it) }
            } catch (cut: IOException) {
                DownloadAnswer.ConnectionFailed
            } catch (full: OutOfMemoryError) {
                DownloadAnswer.ConnectionFailed
            }
            waiting.resume(fetched)
        }
    })
}

// The picture, or later where the server says to try again (too busy, unavailable, failed); any other server error is
// a refusal, and a redirect is never followed. A picture too large is cut off: its connection closes rather than read
// the rest.
private fun pictureIn(call: Call, response: Response): DownloadAnswer {
    if (response.code != OK) return if (asksToRetry(response)) DownloadAnswer.Later else DownloadAnswer.Refused
    // Said too large before it is sent: no byte of it is read.
    if (response.body.contentLength() > LARGEST_PICTURE_BYTES) return tooLarge(call)
    val source = response.body.source()
    // Reads no more than one byte past the largest picture; true only when that byte has arrived.
    if (source.request(LARGEST_PICTURE_BYTES + 1)) return tooLarge(call)
    return DownloadAnswer.Bytes(source.buffer.readByteArray())
}

private fun tooLarge(call: Call): DownloadAnswer {
    call.cancel()
    return DownloadAnswer.ConnectionFailed
}

private fun asksToRetry(response: Response): Boolean {
    val source = response.body.source()
    if (source.request(LARGEST_REFUSAL_BYTES + 1)) return false
    val body = source.buffer.readUtf8()
    return runCatching { decodeRefusal(body).nextAction() == Action.RETRY }.getOrDefault(false)
}
