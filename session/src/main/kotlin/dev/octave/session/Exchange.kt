package dev.octave.session

import dev.octave.contract.Refusal
import dev.octave.contract.decodeRefusal
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resume

private val JSON = "application/json".toMediaType()

// Any status outside HTTP's own range, such as 0, is no answer.
private val HTTP_STATUSES = 100..599

/** One whole answer. Its body may carry a code or a credential, so it is never printed. */
internal class Reply(val status: Int, val body: String, val headers: Headers) {
    val isRedirect: Boolean get() = status in 300..399

    override fun toString(): String = "Reply($status, [redacted])"
}

/** [path] is the server's own, already percent-encoded, after the address's base path. */
internal fun ServerAddress.at(path: String): HttpUrl {
    require(path.startsWith("/") && '?' !in path && '#' !in path) { "Not a path on the server" }
    return url.newBuilder().encodedPath(url.encodedPath.removeSuffix("/") + path).build()
}

internal fun getRequest(url: HttpUrl): Request = Request.Builder().url(url).build()

internal fun postRequest(url: HttpUrl, json: String): Request = Request.Builder().url(url).post(json.toRequestBody(JSON)).build()

internal fun putRequest(url: HttpUrl, json: String): Request = Request.Builder().url(url).put(json.toRequestBody(JSON)).build()

internal fun deleteRequest(url: HttpUrl): Request = Request.Builder().url(url).delete().build()

/** Null for no answer. Cancelling the caller cancels the request. */
internal suspend fun OkHttpClient.exchange(request: Request): Reply? = suspendCancellableCoroutine { waiting ->
    val call = newCall(request)
    waiting.invokeOnCancellation { call.cancel() }
    call.enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) = waiting.resume(null)

        // Whatever reading throws, the caller is answered.
        override fun onResponse(call: Call, response: Response) = waiting.resume(runCatching { readWhole(response) }.getOrNull())
    })
}

/** Null for no answer. Blocks. */
internal fun OkHttpClient.exchangeNow(request: Request): Reply? = try {
    readWhole(newCall(request).execute())
} catch (_: IOException) {
    null
}

/** A jellyscale refusal, or null for any other answer. A redirect is never read as one. */
internal fun refusalIn(reply: Reply): Refusal? {
    if (reply.isRedirect) return null
    return runCatching { decodeRefusal(reply.body) }.getOrNull()
}

// A body larger than this is no answer: nothing the app reads comes near it, and an endless one would fill memory.
private const val LARGEST_BODY_BYTES = 4L * 1024 * 1024

private fun readWhole(response: Response): Reply? = response.use {
    if (it.code !in HTTP_STATUSES) return null
    try {
        val source = it.body.source()
        // True only when more than the largest body has arrived.
        if (source.request(LARGEST_BODY_BYTES + 1)) return null
        Reply(it.code, source.buffer.readUtf8(), it.headers)
    } catch (_: IOException) {
        null
    }
}
