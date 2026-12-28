package dev.octave.player

import androidx.media3.common.C
import androidx.media3.exoplayer.LoadingInfo
import androidx.media3.exoplayer.source.SequenceableLoader
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val SEGMENT_US = 6_000_000L
private const val PLAYING_AT_US = 10_000_000L

/** How the player starts the next segment of each stream, asked as Media3 asks it while nothing has reported back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LoadersTest {
    private val playing = LoadingInfo.Builder().setPlaybackPositionUs(PLAYING_AT_US).build()

    @Test
    fun aStreamThatIsBehindLoadsAlone() {
        val sound = Stream(nextUs = 12_000_000)
        val picture = Stream(nextUs = 18_000_000)

        load(picture, sound)

        assertEquals(1, sound.loads)
        assertEquals(0, picture.loads)
    }

    @Test
    fun streamsAtTheSamePositionLoadTogether() {
        val sound = Stream(nextUs = 12_000_000)
        val picture = Stream(nextUs = 12_000_000)

        load(picture, sound)

        assertEquals(1, sound.loads)
        assertEquals(1, picture.loads)
    }

    // Sound is cut at its own frames, so its segments seldom end exactly where the picture's do.
    @Test
    fun streamsWhoseSegmentsEndALittleApartLoadTogether() {
        val sound = Stream(nextUs = 12_005_000)
        val picture = Stream(nextUs = 12_000_000)

        load(picture, sound)

        assertEquals(1, sound.loads)
        assertEquals(1, picture.loads)
    }

    // Finding the end starts no load, so nothing would ask the other stream again.
    @Test
    fun theOtherStreamStillLoadsWhenTheOneBehindOnlyFindsItsEnd() {
        val sound = Stream(nextUs = 12_000_000, endUs = 12_000_000)
        val picture = Stream(nextUs = 18_000_000)

        load(picture, sound)

        assertEquals(1, picture.loads)
    }

    // A subtitle load under way may take long, and the picture must not wait for it.
    @Test
    fun theOtherStreamStillLoadsBesideAnUnrelatedLoad() {
        val sound = Stream(nextUs = 12_000_000, endUs = 12_000_000)
        val picture = Stream(nextUs = 18_000_000)
        val subtitles = Stream(nextUs = 24_000_000).apply { continueLoading(playing) }

        load(picture, sound, subtitles)

        assertEquals(1, picture.loads)
    }

    private fun load(picture: Stream, sound: Stream, subtitles: Stream? = null) {
        val streams = listOfNotNull(picture, sound, subtitles)
        val types = listOf(C.TRACK_TYPE_VIDEO, C.TRACK_TYPE_AUDIO, C.TRACK_TYPE_TEXT)
        playerLoaders()
            .create(streams, types.take(streams.size).map { listOf(it) })
            .continueLoading(playing)
    }

    // A stream as Media3's HLS source behaves: one load at a time, and its next position is where that load ends.
    private class Stream(private var nextUs: Long, private val endUs: Long = Long.MAX_VALUE) : SequenceableLoader {
        var loads = 0

        override fun continueLoading(loadingInfo: LoadingInfo): Boolean {
            if (isLoading || nextUs == C.TIME_END_OF_SOURCE) return false
            if (nextUs >= endUs) {
                nextUs = C.TIME_END_OF_SOURCE
                return true
            }
            loads++
            nextUs += SEGMENT_US
            return true
        }

        override fun isLoading() = loads > 0

        override fun getNextLoadPositionUs() = nextUs

        override fun getBufferedPositionUs() = nextUs

        override fun reevaluateBuffer(positionUs: Long) = Unit
    }
}
