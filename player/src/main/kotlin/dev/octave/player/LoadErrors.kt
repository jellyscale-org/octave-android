package dev.octave.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy

/**
 * A redirect or a refused link is final: the server is not asked again. A link answered as not ready yet
 * (a segment still being made) is asked again after the server's Retry-After, not at once. Other load
 * errors keep Media3's retries.
 */
@OptIn(UnstableApi::class)
internal object FinalRefusals : DefaultLoadErrorHandlingPolicy() {
    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val refused = loadErrorInfo.exception as? HttpDataSource.InvalidResponseCodeException
        if (refused != null && (refused.responseCode in 300..399 || refused.responseCode == 401 || refused.responseCode == 403)) {
            return C.TIME_UNSET
        }
        if (refused != null) retryAfterMs(refused)?.let { return it }
        return super.getRetryDelayMsFor(loadErrorInfo)
    }
}

// The server's Retry-After, in seconds or as an HTTP date, counted from now.
@OptIn(UnstableApi::class)
private fun retryAfterMs(refused: HttpDataSource.InvalidResponseCodeException): Long? {
    val value = refused.headerFields.entries
        .firstOrNull { it.key.equals("Retry-After", ignoreCase = true) }
        ?.value?.firstOrNull() ?: return null
    val trimmed = value.trim()
    trimmed.toLongOrNull()?.let { return it.coerceAtLeast(0L) * 1_000 }
    val at = try {
        java.text.SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", java.util.Locale.US).parse(trimmed)
    } catch (error: RuntimeException) {
        return null
    } ?: return null
    return (at.time - System.currentTimeMillis()).coerceAtLeast(0L)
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
