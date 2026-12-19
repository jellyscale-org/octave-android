package dev.octave.tv

import dev.octave.contract.AudioCapability
import dev.octave.player.DeviceCapabilities
import dev.octave.player.DynamicRange
import dev.octave.player.VideoDecoder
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
}
