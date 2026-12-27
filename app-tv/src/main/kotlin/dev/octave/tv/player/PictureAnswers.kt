package dev.octave.tv.player

import dev.octave.contract.decodeBitmapCueManifest
import dev.octave.playback.MediaLink
import dev.octave.playback.PickedSubtitle
import java.io.IOException
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

// What one request for a picture subtitle's list, or for the pictures of one part of it, came to.
internal sealed interface PictureAnswer {
    class Cues(val cues: PictureCues) : PictureAnswer

    class Pack(val window: Int, val bytes: ByteArray) : PictureAnswer

    // A text subtitle, whole, as the server sent it.
    class Text(val body: ByteArray) : PictureAnswer

    // The server is still reading this out of the film, and may be asked again after `afterMs`.
    class Reading(val afterMs: Long) : PictureAnswer

    // The server can't deliver the track, now or later in this play.
    data object Unavailable : PictureAnswer

    // The playback has no such track; asking again brings the same.
    data object Missing : PictureAnswer

    // The playback has ended, and its links with it.
    data object Ended : PictureAnswer

    // Anything else: another refusal, no answer in time, a body that is broken, too large or at odds with itself.
    data object Failed : PictureAnswer
}

// Where one picture subtitle's cues and pictures come from. Each request stops as its caller is cancelled.
internal interface PictureSource {
    suspend fun cues(): PictureAnswer

    suspend fun pack(window: Int): PictureAnswer
}

// One request's bound, short enough that the part after can still be tried within the wait a failing track has. The
// whole wait for a subtitle is its reader's to limit.
internal const val REQUEST_MS = 7_000L

// A film of three hours with a cue every second or so lists itself in about 2 MiB, and the largest pack measured was
// 2.4 MiB. Anything well past those is refused before it is held.
private const val MOST_LIST_BYTES = 4L * 1024 * 1024
internal const val MOST_PACK_BYTES = 8L * 1024 * 1024

// Forty thousand cues, more than signs made into text run to, come to under 3 MiB.
private const val MOST_TEXT_BYTES = 8L * 1024 * 1024

// The server says when to ask again. It is taken at its word only between these: never at once, and never so late that
// what it has read meanwhile waits long.
private const val SOONEST_AGAIN_S = 1L
private const val LATEST_AGAIN_S = 5L

// Read with the client for the server's media links, which sends no credential, reaches only the server's origin and
// follows no redirect. The links are secret, so no error is passed on: its message can carry one.
internal class ServedPictures(private val client: OkHttpClient, private val track: PickedSubtitle.Pictures) : PictureSource {
    override suspend fun cues() = client.answer(track.manifest, MOST_LIST_BYTES) { body ->
        pictureCuesOf(decodeBitmapCueManifest(body.decodeToString()))?.let(PictureAnswer::Cues)
    }

    override suspend fun pack(window: Int) =
        client.answer(track.packOf(window), MOST_PACK_BYTES) { body -> PictureAnswer.Pack(window, body) }
}

// A text subtitle comes whole, where pictures have their list, and has no parts after it.
internal class ServedText(private val client: OkHttpClient, private val link: MediaLink) : PictureSource {
    override suspend fun cues() = client.answer(link, MOST_TEXT_BYTES, PictureAnswer::Text)

    override suspend fun pack(window: Int): PictureAnswer = PictureAnswer.Failed
}

// One request and what it came to. `took`: the answer a whole body makes, or none for one that is no use.
private suspend fun OkHttpClient.answer(link: MediaLink, mostBytes: Long, took: (ByteArray) -> PictureAnswer?): PictureAnswer =
    withTimeoutOrNull(REQUEST_MS) {
        suspendCancellableCoroutine { waiting ->
            val call = newCall(Request.Builder().url(link.url).build())
            waiting.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) = waiting.resume(PictureAnswer.Failed)

                // On the client's own thread, so a long list is taken apart away from the screen's.
                override fun onResponse(call: Call, response: Response) {
                    val answer = runCatching { response.use { answerOf(it, mostBytes, took) } }
                    waiting.resume(answer.getOrDefault(PictureAnswer.Failed))
                }
            })
        }
    } ?: PictureAnswer.Failed

private fun answerOf(response: Response, mostBytes: Long, took: (ByteArray) -> PictureAnswer?): PictureAnswer =
    when (response.code) {
        200 -> bodyOf(response, mostBytes)?.let(took) ?: PictureAnswer.Failed
        404 -> PictureAnswer.Missing
        410 -> PictureAnswer.Ended
        422 -> PictureAnswer.Unavailable
        503 -> response.header("Retry-After")?.let { PictureAnswer.Reading(againAfterMs(it)) } ?: PictureAnswer.Failed
        else -> PictureAnswer.Failed
    }

// The body, unless it runs past `mostBytes`: then no more of it is read.
private fun bodyOf(response: Response, mostBytes: Long): ByteArray? {
    val source = response.body.source()
    if (source.request(mostBytes + 1)) return null
    return source.readByteArray()
}

private fun againAfterMs(retryAfter: String): Long =
    (retryAfter.trim().toLongOrNull() ?: SOONEST_AGAIN_S).coerceIn(SOONEST_AGAIN_S, LATEST_AGAIN_S) * 1_000
