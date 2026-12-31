package dev.octave.tv

import android.media.MediaCodecInfo.CodecProfileLevel
import dev.octave.contract.DolbyVisionTransformation
import dev.octave.contract.VideoCapability
import dev.octave.player.DeviceCapabilities
import dev.octave.player.DynamicRange
import dev.octave.player.VideoDecoder
import dev.octave.player.VideoProfile
import dev.octave.tv.FakeCodecs.Step
import dev.octave.tv.player.covers
import dev.octave.tv.player.statementOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val HEVC = "video/hevc"
private const val AVC = "video/avc"
private const val VP9 = "video/x-vnd.on2.vp9"
private const val AV1 = "video/av01"
private const val DOLBY_VISION = "video/dolby-vision"

private val HEVC_MAIN = VideoProfile("Main", level = CodecProfileLevel.HEVCMainTierLevel51)
private val HEVC_MAIN_10 = VideoProfile("Main 10", level = CodecProfileLevel.HEVCMainTierLevel51)
private val HEVC_MAIN_10_HDR10 = HEVC_MAIN_10.copy(ranges = setOf(DynamicRange.HDR10))
private val AVC_HIGH = VideoProfile("High", level = CodecProfileLevel.AVCLevel51)
private val VP9_PROFILE_2 = VideoProfile("Profile 2", bitDepth = 10, level = CodecProfileLevel.VP9Level5, ranges = setOf(DynamicRange.HDR10))
private val AV1_MAIN_10 = VideoProfile("Main", bitDepth = 10, level = CodecProfileLevel.AV1Level51, ranges = setOf(DynamicRange.HDR10))

private val UHD_AT_60 = Step(3840, 2160, 60.0)
private val UHD_AT_30 = Step(3840, 2160, 30.0)

private val EXPECTED_P7_HDR10 = DolbyVisionTransformation(
    from = "7.6",
    to = "hdr10",
    containers = listOf("mkv"),
)

class Profile7Hdr10StatementTest {
    private fun decoder(
        name: String,
        format: String,
        vararg profiles: VideoProfile,
    ) = VideoDecoder(format, name, hardware = true, profiles.toList(), maxWidth = 3840, maxHeight = 2160)

    private fun stated(
        decoders: List<VideoDecoder>,
        steps: Map<String, List<Step>>,
        display: List<DynamicRange>,
    ): List<VideoCapability> =
        statementOf(
            DeviceCapabilities(decoders, audioDecoders = emptyList(), display, passthrough = emptyList()),
            FakeCodecs(steps),
        ).video.orEmpty()

    @Test
    fun tenBitHevcWithHdr10DisplayStatesProfile7ToHdr10WithoutEnhancementLayers() {
        val video = stated(
            decoders = listOf(decoder("hevc", HEVC, HEVC_MAIN, HEVC_MAIN_10_HDR10)),
            steps = mapOf("hevc" to listOf(UHD_AT_60)),
            display = listOf(DynamicRange.HDR10),
        )

        val eightBit = video.single { "main" in it.profiles }
        val tenBit = video.single { "main-10" in it.profiles }
        assertNull(eightBit.dolbyVisionTransformations)
        assertEquals(listOf(EXPECTED_P7_HDR10), tenBit.dolbyVisionTransformations)
        assertNull(tenBit.dolbyVisionTransformations!!.single().enhancementLayers)
        assertEquals(emptyList<Int>(), tenBit.dolbyVisionProfiles)
    }

    @Test
    fun tenBitHevcWithoutHdr10DisplayDoesNotStateProfile7ToHdr10() {
        for (display in listOf(emptyList(), listOf(DynamicRange.HLG), listOf(DynamicRange.DOLBY_VISION))) {
            val video = stated(
                decoders = listOf(decoder("hevc", HEVC, HEVC_MAIN_10_HDR10)),
                steps = mapOf("hevc" to listOf(UHD_AT_60)),
                display = display,
            )
            assertTrue("display=$display", video.all { it.dolbyVisionTransformations.isNullOrEmpty() })
        }
    }

    @Test
    fun otherCodecsDoNotStateProfile7ToHdr10EvenWithTenBitHdr10() {
        val video = stated(
            decoders = listOf(
                decoder("avc", AVC, AVC_HIGH),
                decoder("vp9", VP9, VP9_PROFILE_2),
                decoder("av1", AV1, AV1_MAIN_10),
            ),
            steps = mapOf(
                "avc" to listOf(UHD_AT_60),
                "vp9" to listOf(UHD_AT_60),
                "av1" to listOf(UHD_AT_60),
            ),
            display = listOf(DynamicRange.HDR10, DynamicRange.HDR10_PLUS, DynamicRange.HLG),
        )

        assertEquals(3, video.size)
        assertTrue(video.all { it.dolbyVisionTransformations.isNullOrEmpty() })
    }

    @Test
    fun nativeProfile7DecoderKeepsNativeProfileAndHdr10TransformSeparate() {
        val video = stated(
            decoders = listOf(
                decoder("hevc", HEVC, HEVC_MAIN_10_HDR10),
                decoder("dv", DOLBY_VISION, VideoProfile("5"), VideoProfile("7"), VideoProfile("8")),
            ),
            steps = mapOf("hevc" to listOf(UHD_AT_60), "dv" to listOf(UHD_AT_30)),
            display = listOf(DynamicRange.HDR10, DynamicRange.DOLBY_VISION),
        )

        val plainHevc = video.single { "dolby-vision" !in it.ranges }
        val nativeDv = video.single { "dolby-vision" in it.ranges }
        assertEquals(emptyList<Int>(), plainHevc.dolbyVisionProfiles)
        assertEquals(listOf(EXPECTED_P7_HDR10), plainHevc.dolbyVisionTransformations)
        assertEquals(listOf(5, 7, 8), nativeDv.dolbyVisionProfiles)
        assertEquals(listOf(EXPECTED_P7_HDR10), nativeDv.dolbyVisionTransformations)
    }

    @Test
    fun profile8PlusHdr10NeverInfersNativeProfile7() {
        val video = stated(
            decoders = listOf(
                decoder("hevc", HEVC, HEVC_MAIN_10_HDR10),
                decoder("dv", DOLBY_VISION, VideoProfile("5"), VideoProfile("8")),
            ),
            steps = mapOf("hevc" to listOf(UHD_AT_60), "dv" to listOf(UHD_AT_60)),
            display = listOf(DynamicRange.HDR10, DynamicRange.DOLBY_VISION),
        )

        val entry = video.single()
        assertEquals(listOf(5, 8), entry.dolbyVisionProfiles)
        assertEquals(listOf(EXPECTED_P7_HDR10), entry.dolbyVisionTransformations)
    }

    @Test
    fun coversDoesNotDropAnEntryWhoseTransformationsTheCoveringEntryLacks() {
        val withoutTransform = VideoCapability(
            codec = "hevc",
            dolbyVisionProfiles = listOf(5, 8),
            interlaced = false,
            maxFrameRate = 60.0,
            maxHeight = 2160,
            maxLevel = 153,
            maxWidth = 3840,
            profiles = listOf("main-10"),
            ranges = listOf("sdr", "hdr10", "dolby-vision"),
            dolbyVisionTransformations = null,
        )
        val withTransform = withoutTransform.copy(
            dolbyVisionProfiles = emptyList(),
            ranges = listOf("sdr", "hdr10"),
            dolbyVisionTransformations = listOf(EXPECTED_P7_HDR10),
        )
        val widerWithTransform = withoutTransform.copy(
            dolbyVisionTransformations = listOf(EXPECTED_P7_HDR10),
        )

        assertFalse(covers(withoutTransform, withTransform))
        assertTrue(covers(widerWithTransform, withTransform))
    }
}
