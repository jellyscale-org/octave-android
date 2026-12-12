package dev.octave.tv

import android.media.MediaCodecInfo.CodecProfileLevel
import dev.octave.contract.AudioCapability
import dev.octave.player.DeviceCapabilities
import dev.octave.player.DynamicRange
import dev.octave.player.VideoDecoder
import dev.octave.player.VideoProfile
import dev.octave.tv.player.CodecLimits
import dev.octave.tv.player.VideoLimits
import dev.octave.tv.player.statementOf
import org.junit.Assert.assertEquals
import org.junit.Test

// What a TV tells jellyscale it plays, from what its decoders, display and sound output report, in ffprobe's names.
class DeviceStatementTest {
    private val hardwareHevc = VideoDecoder(
        format = "video/hevc",
        name = "c2.vendor.hevc.decoder",
        hardware = true,
        profiles = listOf(VideoProfile("Main"), VideoProfile("Main 10")),
        maxWidth = 3840,
        maxHeight = 2160,
    )
    private val softwareHevc = hardwareHevc.copy(name = "c2.android.hevc.decoder", hardware = false)
    private val softwareAvc = VideoDecoder(
        format = "video/avc",
        name = "c2.android.avc.decoder",
        hardware = false,
        profiles = listOf(VideoProfile("Constrained Baseline"), VideoProfile("Main"), VideoProfile("High")),
        maxWidth = 1920,
        maxHeight = 1080,
    )

    private val limits = object : CodecLimits {
        override fun video(decoder: String, format: String): VideoLimits? = when (decoder) {
            "c2.vendor.hevc.decoder" -> VideoLimits(listOf(CodecProfileLevel.HEVCMainTierLevel51), 60.0)
            "c2.android.hevc.decoder" -> VideoLimits(listOf(CodecProfileLevel.HEVCMainTierLevel62), 120.0)
            "c2.android.avc.decoder" ->
                VideoLimits(listOf(CodecProfileLevel.AVCLevel41, CodecProfileLevel.AVCLevel52), 30.0)
            else -> null
        }

        override fun channels(format: String): Int? = if (format == "audio/mp4a-latm") 8 else null
    }

    private fun capabilities(
        video: List<VideoDecoder> = listOf(hardwareHevc, softwareHevc, softwareAvc),
        audio: List<String> = listOf("audio/mp4a-latm", "audio/opus"),
        ranges: List<DynamicRange> = emptyList(),
        passthrough: List<String> = emptyList(),
    ) = DeviceCapabilities(video, audio, ranges, passthrough)

    @Test
    fun eachCodecIsStatedByItsHardwareDecodersWhereThereAreAny() {
        val video = statementOf(capabilities(), limits).video.orEmpty()

        val hevc = video.single { it.codec == "hevc" }
        assertEquals(listOf("main", "main-10"), hevc.profiles)
        assertEquals(153, hevc.maxLevel)
        assertEquals(3840, hevc.maxWidth)
        assertEquals(60.0, hevc.maxFrameRate, 0.0)
        // No hardware H.264 decoder here, so the software one is stated, at its highest level.
        val avc = video.single { it.codec == "h264" }
        assertEquals(listOf("constrained-baseline", "main", "high"), avc.profiles)
        assertEquals(52, avc.maxLevel)
    }

    @Test
    fun hdrIsStatedOnlyWhereTheDisplayShowsItAndTheDecoderTakesTenBits() {
        val sdrScreen = statementOf(capabilities(), limits).video.orEmpty()
        assertEquals(listOf("sdr"), sdrScreen.single { it.codec == "hevc" }.ranges)

        val hdrScreen = capabilities(ranges = listOf(DynamicRange.HDR10, DynamicRange.HLG, DynamicRange.DOLBY_VISION))
        val video = statementOf(hdrScreen, limits).video.orEmpty()
        assertEquals(listOf("sdr", "hdr10", "hlg"), video.single { it.codec == "hevc" }.ranges)
        assertEquals(listOf("sdr"), video.single { it.codec == "h264" }.ranges)
    }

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
