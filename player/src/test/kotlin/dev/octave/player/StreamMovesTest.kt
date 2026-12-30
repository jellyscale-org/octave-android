package dev.octave.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@OptIn(UnstableApi::class)
class StreamMovesTest {
    private val moves = StreamMoves()

    @Test
    fun followsDirectMovedResponse() {
        val error = playbackError(httpError(409))

        assertTrue(moves.take(error, positionMs = 1_000))
    }

    @Test
    fun followsMovedResponseWrappedMoreThanOneLevelDeep() {
        val deep = IOException("loader", IllegalStateException("wrapper", httpError(409)))
        val error = playbackError(deep)

        assertTrue(moves.take(error, positionMs = 1_000))
    }

    @Test
    fun ignoresNonMovedResponseWrappedDeep() {
        val deep = IOException("loader", IllegalStateException("wrapper", httpError(404)))
        val error = playbackError(deep)

        assertFalse(moves.take(error, positionMs = 1_000))
    }

    @Test
    fun usesNearestHttpResponseWhenWrapped() {
        val error = playbackError(httpError(500, cause = httpError(409)))

        assertFalse(moves.take(error, positionMs = 1_000))
    }

    @Test
    fun stopsAfterThreeReloadsAtSamePlace() {
        val error = playbackError(IOException("outer", httpError(409)))

        assertTrue(moves.take(error, positionMs = 1_000))
        assertTrue(moves.take(error, positionMs = 1_000))
        assertTrue(moves.take(error, positionMs = 1_000))
        assertFalse(moves.take(error, positionMs = 1_000))
    }

    private fun playbackError(cause: Throwable): PlaybackException =
        PlaybackException("source", cause, PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS)

    private fun httpError(code: Int, cause: IOException = IOException()): HttpDataSource.InvalidResponseCodeException {
        val spec = DataSpec(Uri.parse("http://127.0.0.1/film/seg000.m4s"))
        return HttpDataSource.InvalidResponseCodeException(code, "refused", cause, emptyMap(), spec, ByteArray(0))
    }
}
