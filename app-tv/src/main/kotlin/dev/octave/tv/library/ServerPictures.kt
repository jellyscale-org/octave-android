package dev.octave.tv.library

import dev.octave.catalog.pictureAddress
import dev.octave.contract.Action
import dev.octave.contract.decodeRefusal
import dev.octave.contract.nextAction
import dev.octave.session.SignIns
import dev.octave.session.SignedInServer
import dev.octave.session.serverClient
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
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

private const val OK = 200

// The server may hold a picture's request up to 10 seconds at each step before it answers.
private const val ANSWER_TIMEOUT_SECONDS = 20L
private const val CALL_LIMIT_SECONDS = 60L

// A picture larger than this is not drawn, and stops downloading as soon as that is known. The server sends a picture
// as stored, up to 10 MiB; three are fetched at once, so this keeps their bytes to 12 MiB of a low-memory TV's 280 MB.
// shortcut: a picture between 4 and 10 MiB shows the placeholder; raise this once a TV is measured holding more.
private const val LARGEST_PICTURE_BYTES = 4L * 1024 * 1024

// A refusal is a few lines; anything longer is no refusal.
private const val LARGEST_REFUSAL_BYTES = 16L * 1024

// The pictures of the server the TV is latest signed in to. A picture loads without a sign-in (the contract), so its
// request goes through Session's client for that server that holds no credential: it reaches only the server's
// origin, follows no redirect and keeps nothing. The credential is never sent with a picture. A picture's address is
// never logged. A picture no longer wanted stops downloading at once.
internal class ServerPictures(private val signIns: SignIns) : PictureSource {
    private class HeldClient(val signedIn: SignedInServer, val client: OkHttpClient)

    private var held: HeldClient? = null

    override val server: String
        get() = signIns.active.value?.server?.url?.toString().orEmpty()

    // A picture's name is its path, as the server gave it.
    override suspend fun fetch(name: String): Fetched = suspendCancellableCoroutine { waiting ->
        if (!started(name, waiting)) waiting.resume(Fetched.Missing)
    }

    // Started under the lock a former client is released under, so no picture is asked of a server once it is left.
    private fun started(name: String, waiting: CancellableContinuation<Fetched>): Boolean = synchronized(this) {
        val current = clientFor(signIns.active.value) ?: return false
        val address = pictureAddress(name, current.signedIn.server.url)?.toHttpUrlOrNull() ?: return false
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
        held = signedIn?.let { HeldClient(it, posterClient(it)) }
        return held
    }

    private fun release(former: HeldClient) {
        former.client.dispatcher.cancelAll()
        former.client.connectionPool.evictAll()
        Pictures.forgetAll()
        KeptColours.forgetAll()
    }
}

private fun posterClient(signedIn: SignedInServer): OkHttpClient = serverClient(signedIn.server).newBuilder()
    .readTimeout(ANSWER_TIMEOUT_SECONDS, TimeUnit.SECONDS)
    .callTimeout(CALL_LIMIT_SECONDS, TimeUnit.SECONDS)
    .build()

// Cancelling the caller cancels the call, which closes its connection mid-answer.
private fun Call.answerTo(waiting: CancellableContinuation<Fetched>) {
    waiting.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) = waiting.resume(Fetched.Missing)

        override fun onResponse(call: Call, response: Response) {
            val fetched = try {
                response.use { pictureIn(call, it) }
            } catch (cut: IOException) {
                Fetched.Missing
            } catch (full: OutOfMemoryError) {
                Fetched.Missing
            }
            waiting.resume(fetched)
        }
    })
}

// The picture, or later where the server says to try again (too busy, unavailable, failed); any other answer is no
// picture, and a redirect is never followed. A picture too large is cut off: its connection closes rather than read
// the rest.
private fun pictureIn(call: Call, response: Response): Fetched {
    if (response.code != OK) return if (asksToRetry(response)) Fetched.Later else Fetched.Missing
    // Said too large before it is sent: no byte of it is read.
    if (response.body.contentLength() > LARGEST_PICTURE_BYTES) return tooLarge(call)
    val source = response.body.source()
    // Reads no more than one byte past the largest picture; true only when that byte has arrived.
    if (source.request(LARGEST_PICTURE_BYTES + 1)) return tooLarge(call)
    return Fetched.Bytes(source.buffer.readByteArray())
}

private fun tooLarge(call: Call): Fetched {
    call.cancel()
    return Fetched.Missing
}

private fun asksToRetry(response: Response): Boolean {
    val source = response.body.source()
    if (source.request(LARGEST_REFUSAL_BYTES + 1)) return false
    val body = source.buffer.readUtf8()
    return runCatching { decodeRefusal(body).nextAction() == Action.RETRY }.getOrDefault(false)
}
