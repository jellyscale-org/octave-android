package dev.octave.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.StuckPlayerException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import java.io.IOException
import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Locale
import javax.net.ssl.SSLException

/**
 * A redirect, a request the server refuses as it stands, or a link outside the media's folder is final: the server is
 * not asked again. A link answered as not ready yet (a segment still being made) is asked again after the server's
 * Retry-After, not at once. Other load errors keep Media3's retries, with no count that ends them: the player's own
 * watchdog says when the film has waited too long.
 */
@OptIn(UnstableApi::class)
internal object FinalRefusals : DefaultLoadErrorHandlingPolicy(Int.MAX_VALUE) {
    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        if (generateSequence<Throwable>(loadErrorInfo.exception) { it.cause }.any { it is OutsideTheFolder }) return C.TIME_UNSET
        val refused = loadErrorInfo.exception as? HttpDataSource.InvalidResponseCodeException
        if (refused != null && isFinal(refused.responseCode)) return C.TIME_UNSET
        if (refused != null) retryAfterMs(refused)?.let { return it }
        return super.getRetryDelayMsFor(loadErrorInfo)
    }
}

private const val REQUEST_TIMEOUT = 408
private const val TOO_MANY_REQUESTS = 429

// Asking again won't change a redirect or a refusal, except a request that timed out or came too often.
private fun isFinal(code: Int): Boolean {
    if (code == REQUEST_TIMEOUT || code == TOO_MANY_REQUESTS) return false
    return code in 300..499
}

// The longest Retry-After waited for. A segment is made in seconds; a longer wait is no answer to wait on.
private const val LONGEST_RETRY_AFTER_MS = 60_000L

// The server's Retry-After, in seconds or as an HTTP date, counted from now. A value that is malformed, negative or
// longer than a minute is not the server's to trust: Media3's own delay applies instead.
@OptIn(UnstableApi::class)
private fun retryAfterMs(refused: HttpDataSource.InvalidResponseCodeException): Long? {
    val value = retryAfter(refused) ?: return null
    val delayMs = if (value.isNotEmpty() && value.all { it in '0'..'9' }) secondsToMs(value) else untilDateMs(value)
    return delayMs?.takeIf { it <= LONGEST_RETRY_AFTER_MS }
}

@OptIn(UnstableApi::class)
private fun retryAfter(refused: HttpDataSource.InvalidResponseCodeException): String? = refused.headerFields.entries
    .firstOrNull { it.key.equals("Retry-After", ignoreCase = true) }
    ?.value?.firstOrNull()?.trim()

private const val UNAVAILABLE = 503

// The connection failed or timed out: the server never answered.
private val NO_ANSWER_CODES = setOf(
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
)

/**
 * What a failed load shows, and only what it says outright: the contract answers a segment still being made with
 * unavailable and Retry-After, and an error with no answer is a connection that failed. Anything else says nothing.
 */
@OptIn(UnstableApi::class)
internal fun troubleOf(error: IOException): LoadTrouble? {
    if (error is HttpDataSource.InvalidResponseCodeException) {
        if (error.responseCode == UNAVAILABLE && retryAfter(error) != null) return LoadTrouble.NOT_READY
        return null
    }
    // A server whose certificate is refused did answer: the connection wasn't lost.
    if (generateSequence<Throwable>(error) { it.cause }.any { it is SSLException }) return null
    if (error is DataSourceException && error.reason in NO_ANSWER_CODES) return LoadTrouble.NO_ANSWER
    return null
}

/** A failed load of the film's picture or sound says what it shows; a playlist's or a subtitle's says nothing of a wait. */
@OptIn(UnstableApi::class)
internal fun troubleAfterFailed(trouble: LoadTrouble?, load: MediaLoadData, error: IOException): LoadTrouble? {
    if (!isTheFilmsOwn(load)) return trouble
    return troubleOf(error)
}

/** Only the film's own picture or sound coming in ends the trouble: not a playlist, and not a subtitle. */
@OptIn(UnstableApi::class)
internal fun troubleAfterLoaded(trouble: LoadTrouble?, load: MediaLoadData): LoadTrouble? {
    if (!isTheFilmsOwn(load)) return trouble
    return null
}

@OptIn(UnstableApi::class)
private fun isTheFilmsOwn(load: MediaLoadData) = load.dataType == C.DATA_TYPE_MEDIA && load.trackType != C.TRACK_TYPE_TEXT

// None for a count of seconds too long to wait for, however many digits it has.
private fun secondsToMs(digits: String): Long? {
    val seconds = digits.toLongOrNull() ?: return null
    if (seconds > LONGEST_RETRY_AFTER_MS / 1_000) return null
    return seconds * 1_000
}

private fun untilDateMs(value: String): Long? {
    val at = httpDateMs(value) ?: return null
    return (at - System.currentTimeMillis()).coerceAtLeast(0L)
}

private fun httpDateMs(value: String): Long? {
    val format = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US).apply { isLenient = false }
    return try {
        format.parse(value)?.time
    } catch (error: ParseException) {
        null
    }
}

/** Whether the film had what it needed to play, yet stood still until Media3 gave up on it. */
@OptIn(UnstableApi::class)
internal fun stoppedMoving(error: PlaybackException): Boolean =
    (error.cause as? StuckPlayerException)?.stuckType == StuckPlayerException.STUCK_PLAYING_NO_PROGRESS

/**
 * Why playback stopped. Media3 stops a film whose sound never moves as stuck; with the sound passed through to a
 * sound system, as when a Shield sends DTS-HD toward a soundbar that cannot take it, the sound output failed.
 */
@OptIn(UnstableApi::class)
internal fun failureOf(error: PlaybackException, soundPassedThrough: Boolean): PlayerFailure {
    if (stoppedMoving(error) && soundPassedThrough) return PlayerFailure.AUDIO_OUTPUT_FAILED
    if (failedOnPicture(error)) return PlayerFailure.PICTURE_DECODER_FAILED
    return failureFor(error.errorCode)
}

/**
 * Whether the decoder of the film's picture failed to start or stopped on it. Reclaimed resources, a failed query and a
 * format the device lists as unsupported are not it: the decoder did not fail on this film.
 */
@OptIn(UnstableApi::class)
private fun failedOnPicture(error: PlaybackException): Boolean {
    val decoderFailed = error.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ||
        error.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED
    if (!decoderFailed) return false
    val failedFormat = (error as? ExoPlaybackException)?.rendererFormat ?: return false
    return MimeTypes.isVideo(failedFormat.sampleMimeType)
}

/**
 * Whether the sound may have failed: its output died, its decoder failed on it, or the film stopped moving as it
 * played, which a sound output that takes no more sound does too.
 */
@OptIn(UnstableApi::class)
internal fun failedOnSound(error: PlaybackException, soundPassedThrough: Boolean): Boolean {
    if (stoppedMoving(error)) return true
    if (failureOf(error, soundPassedThrough) == PlayerFailure.AUDIO_OUTPUT_FAILED) return true
    val failedFormat = (error as? ExoPlaybackException)?.rendererFormat ?: return false
    return MimeTypes.isAudio(failedFormat.sampleMimeType)
}

/**
 * The error for the log: its code, the kind of its cause and the sound playing, never a message, which can carry the
 * media link.
 */
@OptIn(UnstableApi::class)
internal fun describe(error: PlaybackException, soundFormat: String?, soundPassedThrough: Boolean): String {
    val cause = error.cause
    val stuck = (cause as? StuckPlayerException)?.let { " stuck type ${it.stuckType}" }.orEmpty()
    val output = if (soundPassedThrough) "passed through" else "decoded"
    return "Playback stopped: ${error.errorCodeName}, cause ${cause?.javaClass?.simpleName}$stuck, sound $soundFormat $output"
}

/** Only the code is read: an error's message can carry the media link. */
internal fun failureFor(errorCode: Int): PlayerFailure = when (errorCode) {
    PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
    PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED,
    -> PlayerFailure.NETWORK

    PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE,
    PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
    PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
    PlaybackException.ERROR_CODE_IO_NO_PERMISSION,
    PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE,
    -> PlayerFailure.SOURCE

    PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
    PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
    PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
    PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
    -> PlayerFailure.MALFORMED_MEDIA

    PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
    PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
    PlaybackException.ERROR_CODE_DECODING_FAILED,
    PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED,
    -> PlayerFailure.DECODER_FAILED

    PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
    PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
    -> PlayerFailure.DECODER_UNAVAILABLE

    PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
    PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED,
    PlaybackException.ERROR_CODE_AUDIO_TRACK_OFFLOAD_INIT_FAILED,
    PlaybackException.ERROR_CODE_AUDIO_TRACK_OFFLOAD_WRITE_FAILED,
    -> PlayerFailure.AUDIO_OUTPUT_FAILED

    in PlaybackException.ERROR_CODE_DRM_UNSPECIFIED..PlaybackException.ERROR_CODE_DRM_LICENSE_EXPIRED -> PlayerFailure.UNSUPPORTED
    else -> PlayerFailure.UNKNOWN
}
