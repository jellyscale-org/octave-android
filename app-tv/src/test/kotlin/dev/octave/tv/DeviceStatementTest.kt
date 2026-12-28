package dev.octave.tv

import dev.octave.contract.AudioCapability
import dev.octave.player.DeviceCapabilities
import dev.octave.player.DynamicRange
import dev.octave.player.VideoDecoder
import dev.octave.contract.DeviceStatementHl
import dev.octave.tv.player.statementOf
import org.junit.Assert.assertEquals
import org.junit.Test

// What a TV tells jellyscale it plays, from what its decoders, display and sound output report, in ffprobe's names.
class DeviceStatementTest {
    private val limits = FakeCodecs(channels = mapOf("audio/mp4a-latm" to 8))

    private fun capabilities(
        video: List<VideoDecoder> = emptyList(),
        audio: List<String> = listOf("audio/mp4a-latm", "audio/opus"),
        ranges: List<DynamicRange> = emptyList(),
        passthrough: List<String> = emptyList(),
    ) = DeviceCapabilities(video, audio, ranges, passthrough)

    // Sound a sound system takes is stated at 8 channels, as are the formats the Player library decodes itself.
    @Test
    fun soundIsWhatDecodesHereOrPassesThrough() {
        val statement = statementOf(capabilities(passthrough = listOf("audio/vnd.dts.hd")), limits)

        val audio = statement.audio.orEmpty().associate { it.codec to it.maxChannels }
        assertEquals(8, audio["aac"])
        // The platform said nothing of its channels.
        assertEquals(2, audio["opus"])
        assertEquals(8, audio["dts"])
        assertEquals(8, audio["truehd"])
        assertEquals(8, audio["eac3"])
        assertEquals(1, statement.audio.orEmpty().count { it == AudioCapability("dts", 8) })
    }

    @Test
    fun itTakesWholeFilesAndConvertedStreamsAndChoosesItsOwnSound() {
        val statement = statementOf(capabilities(), limits)

        assertEquals(listOf("file", "hls"), statement.delivery)
        assertEquals(true, statement.file?.choosesAudio)
        assertEquals(listOf("mkv", "mp4", "ts"), statement.file?.containers)
    }

    // Without this the server never moves a playing film to another stream. Naming nothing else there leaves the
    // picture and sound lists above in force for converted streams.
    @Test
    fun itSaysItCarriesOnWhenTheServerMovesAStream() {
        val statement = statementOf(capabilities(), limits)

        assertEquals(DeviceStatementHl(streamMove = true), statement.hls)
    }

    // Each container names only what the player shows from it. A format it leaves out comes beside the film instead, so
    // one listed for the wrong container would show nothing at all.
    @Test
    fun eachContainerNamesTheSubtitlesThePlayerShowsFromIt() {
        val byContainer = statementOf(capabilities(), limits).file?.subtitlesByContainer.orEmpty()

        val pictures = setOf("hdmv_pgs_subtitle", "dvd_subtitle", "dvb_subtitle")
        assertEquals(pictures, byContainer["mkv"].orEmpty().filter { it in pictures }.toSet())
        assertEquals(setOf("dvd_subtitle"), byContainer["mp4"].orEmpty().filter { it in pictures }.toSet())
        assertEquals(emptyList<String>(), byContainer["ts"].orEmpty())
        assertEquals(false, "webvtt" in byContainer["mkv"].orEmpty())
    }
}
