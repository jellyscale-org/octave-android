package dev.octave.player

import androidx.annotation.OptIn
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import kotlin.math.abs

// On a media link this says only that the server moved the film to another stream.
private const val MOVED = 409

// The reloads allowed at much the same place: a server still answering 409 after them is not moving anything.
private const val RELOADS = 3
private const val SAME_PLACE_MS = 5_000L

/** Counts the moves followed, so that a server answering every load with one ends in a failure. */
internal class StreamMoves {
    private var left = RELOADS
    private var lastAtMs = 0L

    /** Whether to read the playlist again after [error], met at [positionMs]. */
    @OptIn(UnstableApi::class)
    fun take(error: PlaybackException, positionMs: Long): Boolean {
        val refused = generateSequence<Throwable>(error) { it.cause }
            .filterIsInstance<HttpDataSource.InvalidResponseCodeException>()
            .firstOrNull()
        if (refused?.responseCode != MOVED) return false
        if (abs(positionMs - lastAtMs) > SAME_PLACE_MS) reset()
        if (left == 0) return false
        left--
        lastAtMs = positionMs
        return true
    }

    fun reset() {
        left = RELOADS
    }
}
