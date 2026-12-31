package dev.octave.tv

import android.media.MediaCodecInfo.CodecProfileLevel
import dev.octave.contract.DeviceStatement
import dev.octave.contract.DolbyVisionTransformation
import dev.octave.contract.FailedTransformation
import dev.octave.contract.VideoCapability
import dev.octave.player.DeviceCapabilities
import dev.octave.player.DolbyVisionConversionFacts
import dev.octave.player.DolbyVisionEnhancementLayer
import dev.octave.player.DolbyVisionProfile7Mode
import dev.octave.player.DynamicRange
import dev.octave.player.PlayerState
import dev.octave.player.VideoDecoder
import dev.octave.player.VideoProfile
import dev.octave.tv.FakeCodecs.Step
import dev.octave.tv.player.covers
import dev.octave.tv.player.dolbyVisionProfile7ModeFor
import dev.octave.tv.player.effectiveFailureTransform
import dev.octave.tv.player.failedTransformationReason
import dev.octave.tv.player.hasFellBackToHdr10
import dev.octave.tv.player.isActivelyConvertingTo81
import dev.octave.tv.player.statementOf
import dev.octave.tv.player.testPictureFacts
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val HEVC = "video/hevc"
private const val AV1 = "video/av01"
private const val DOLBY_VISION = "video/dolby-vision"

private val HEVC_MAIN = VideoProfile("Main", level = CodecProfileLevel.HEVCMainTierLevel51)
private val HEVC_MAIN_10 = VideoProfile("Main 10", level = CodecProfileLevel.HEVCMainTierLevel51, ranges = setOf(DynamicRange.HDR10))
private val AV1_MAIN_10 = VideoProfile("Main", bitDepth = 10, level = CodecProfileLevel.AV1Level51, ranges = setOf(DynamicRange.HDR10))

private val UHD_AT_60 = Step(3840, 2160, 60.0)
private val UHD_AT_30 = Step(3840, 2160, 30.0)

private val HDR10_TRANSFORM = DolbyVisionTransformation(
    from = "7.6",
    to = "hdr10",
    containers = listOf("mkv"),
)
private val DV81_TRANSFORM = DolbyVisionTransformation(
    from = "7.6",
    to = "8.1",
    enhancementLayers = listOf("mel"),
    containers = listOf("mkv"),
)

class Profile7To81StatementTest {
    private fun decoder(
        name: String,
        format: String,
        vararg profiles: VideoProfile,
    ) = VideoDecoder(format, name, hardware = true, profiles.toList(), maxWidth = 3840, maxHeight = 2160)

    private fun stated(
        decoders: List<VideoDecoder>,
        steps: Map<String, List<Step>>,
        display: List<DynamicRange>,
        converterAvailable: Boolean = true,
    ): List<VideoCapability> =
        statementOf(
            DeviceCapabilities(decoders, audioDecoders = emptyList(), display, passthrough = emptyList()),
            FakeCodecs(steps),
            converterAvailable = converterAvailable,
        ).video.orEmpty()

    @Test
    fun statesProfile7To81BesideHdr10OnConfirmedDolbyVisionHevcEntryOnly() {
        val video = stated(
            decoders = listOf(
                decoder("hevc", HEVC, HEVC_MAIN, HEVC_MAIN_10),
                decoder("dv", DOLBY_VISION, VideoProfile("5"), VideoProfile("8")),
            ),
            steps = mapOf("hevc" to listOf(UHD_AT_60), "dv" to listOf(UHD_AT_30)),
            display = listOf(DynamicRange.HDR10, DynamicRange.DOLBY_VISION),
            converterAvailable = true,
        )

        val eightBit = video.single { "main" in it.profiles }
        val plainHevc = video.single { "main-10" in it.profiles && "dolby-vision" !in it.ranges }
        val dvHevc = video.single { "dolby-vision" in it.ranges }

        assertNull(eightBit.dolbyVisionTransformations)
        assertEquals(listOf(HDR10_TRANSFORM), plainHevc.dolbyVisionTransformations)
        assertEquals(60.0, plainHevc.maxFrameRate, 0.0)
        assertEquals(listOf(5, 8), dvHevc.dolbyVisionProfiles)
        assertEquals(30.0, dvHevc.maxFrameRate, 0.0)
        assertEquals(listOf(HDR10_TRANSFORM, DV81_TRANSFORM), dvHevc.dolbyVisionTransformations)
    }

    @Test
    fun omitsProfile7To81WhenDisplayLacksDolbyVision() {
        val video = stated(
            decoders = listOf(
                decoder("hevc", HEVC, HEVC_MAIN_10),
                decoder("dv", DOLBY_VISION, VideoProfile("5"), VideoProfile("8")),
            ),
            steps = mapOf("hevc" to listOf(UHD_AT_60), "dv" to listOf(UHD_AT_60)),
            display = listOf(DynamicRange.HDR10),
        )

        assertEquals(listOf(HDR10_TRANSFORM), video.single().dolbyVisionTransformations)
    }

    @Test
    fun omitsProfile7To81WhenDecoderLacksProfile8() {
        val video = stated(
            decoders = listOf(
                decoder("hevc", HEVC, HEVC_MAIN_10),
                decoder("dv", DOLBY_VISION, VideoProfile("5")),
            ),
            steps = mapOf("hevc" to listOf(UHD_AT_60), "dv" to listOf(UHD_AT_60)),
            display = listOf(DynamicRange.HDR10, DynamicRange.DOLBY_VISION),
        )

        assertEquals(listOf(HDR10_TRANSFORM), video.single().dolbyVisionTransformations)
    }

    @Test
    fun omitsProfile7To81WhenDecoderHasNativeProfile7() {
        val video = stated(
            decoders = listOf(
                decoder("hevc", HEVC, HEVC_MAIN_10),
                decoder("dv", DOLBY_VISION, VideoProfile("5"), VideoProfile("7"), VideoProfile("8")),
            ),
            steps = mapOf("hevc" to listOf(UHD_AT_60), "dv" to listOf(UHD_AT_60)),
            display = listOf(DynamicRange.HDR10, DynamicRange.DOLBY_VISION),
        )

        val dv = video.single()
        assertEquals(listOf(5, 7, 8), dv.dolbyVisionProfiles)
        assertEquals(listOf(HDR10_TRANSFORM), dv.dolbyVisionTransformations)
    }

    @Test
    fun omitsProfile7To81WhenNativeLibraryIsMissing() {
        val video = stated(
            decoders = listOf(
                decoder("hevc", HEVC, HEVC_MAIN_10),
                decoder("dv", DOLBY_VISION, VideoProfile("5"), VideoProfile("8")),
            ),
            steps = mapOf("hevc" to listOf(UHD_AT_60), "dv" to listOf(UHD_AT_60)),
            display = listOf(DynamicRange.HDR10, DynamicRange.DOLBY_VISION),
            converterAvailable = false,
        )

        assertEquals(listOf(HDR10_TRANSFORM), video.single().dolbyVisionTransformations)
    }

    @Test
    fun omitsProfile7To81ForEightBitOnlyAndNonHevcCodecs() {
        val eightBitOnly = stated(
            decoders = listOf(
                decoder("hevc", HEVC, HEVC_MAIN),
                decoder("dv", DOLBY_VISION, VideoProfile("8")),
            ),
            steps = mapOf("hevc" to listOf(UHD_AT_60), "dv" to listOf(UHD_AT_60)),
            display = listOf(DynamicRange.HDR10, DynamicRange.DOLBY_VISION),
        )
        assertTrue(eightBitOnly.all { it.dolbyVisionTransformations.isNullOrEmpty() })

        val av1Only = stated(
            decoders = listOf(
                decoder("av1", AV1, AV1_MAIN_10),
                decoder("dv", DOLBY_VISION, VideoProfile("8"), VideoProfile("10")),
            ),
            steps = mapOf("av1" to listOf(UHD_AT_60), "dv" to listOf(UHD_AT_60)),
            display = listOf(DynamicRange.HDR10, DynamicRange.DOLBY_VISION),
        )
        assertTrue(av1Only.all { it.dolbyVisionTransformations.isNullOrEmpty() })
    }

    @Test
    fun coversDoesNotDropProfile7To81WhenCoveringEntryHasOnlyHdr10() {
        val onlyHdr10 = VideoCapability(
            codec = "hevc",
            dolbyVisionProfiles = listOf(5, 8),
            interlaced = false,
            maxFrameRate = 60.0,
            maxHeight = 2160,
            maxLevel = 153,
            maxWidth = 3840,
            profiles = listOf("main-10"),
            ranges = listOf("sdr", "hdr10", "dolby-vision"),
            dolbyVisionTransformations = listOf(HDR10_TRANSFORM),
        )
        val with81 = onlyHdr10.copy(
            maxFrameRate = 30.0,
            dolbyVisionTransformations = listOf(HDR10_TRANSFORM, DV81_TRANSFORM),
        )

        assertFalse(covers(onlyHdr10, with81))
        assertTrue(covers(onlyHdr10.copy(dolbyVisionTransformations = listOf(HDR10_TRANSFORM, DV81_TRANSFORM)), with81))
    }

    @Test
    fun choosesMelTo81OnlyForExactTransformLabel() {
        assertEquals(DolbyVisionProfile7Mode.MEL_TO_8_1, dolbyVisionProfile7ModeFor("7.6->8.1"))
        assertEquals(DolbyVisionProfile7Mode.OFF, dolbyVisionProfile7ModeFor("7.6->hdr10"))
        assertEquals(DolbyVisionProfile7Mode.OFF, dolbyVisionProfile7ModeFor(null))
        assertEquals(DolbyVisionProfile7Mode.OFF, dolbyVisionProfile7ModeFor(""))
        assertEquals(DolbyVisionProfile7Mode.OFF, dolbyVisionProfile7ModeFor("7.6->8.2"))
    }

    @Test
    fun mapsFallbackReasonsAndConversionActivityAccurately() {
        assertEquals("fel-detected", failedTransformationReason("FEL detected in MEL-only mode"))
        assertEquals("unknown-enhancement-layer", failedTransformationReason("Unknown enhancement layer in MEL-only mode"))
        assertEquals("decoder-failed", failedTransformationReason("Dolby Vision decoder failed (ERROR_CODE_DECODING_FAILED)"))
        assertEquals("transform-failed", failedTransformationReason("Profile 7 RPU conversion failed"))
        assertEquals("transform-failed", failedTransformationReason(null))

        assertEquals("7.6->hdr10", effectiveFailureTransform("7.6->8.1", fellBackToHdr10 = true))
        assertEquals("7.6->8.1", effectiveFailureTransform("7.6->8.1", fellBackToHdr10 = false))
        assertEquals("7.6->hdr10", effectiveFailureTransform("7.6->hdr10", fellBackToHdr10 = false))
        assertNull(effectiveFailureTransform(null, fellBackToHdr10 = false))

        val converting = DolbyVisionConversionFacts(
            sourceCodecs = "dvhe.07.06",
            targetCodecs = "dvhe.08.06",
            enhancementLayer = DolbyVisionEnhancementLayer.MEL,
            convertedAccessUnits = 12L,
        )
        val fellBack = converting.copy(fellBackToHdr10 = true, fallbackReason = "FEL detected in MEL-only mode")

        val activeState = PlayerState(picture = testPictureFacts(DynamicRange.DOLBY_VISION).copy(dolbyVisionConversion = converting))
        val fallbackState = PlayerState(dolbyVisionFallback = fellBack)
        val plainState = PlayerState(picture = testPictureFacts(DynamicRange.HDR10))

        assertFalse(hasFellBackToHdr10(activeState))
        assertTrue(isActivelyConvertingTo81(activeState))
        assertTrue(hasFellBackToHdr10(fallbackState))
        assertFalse(isActivelyConvertingTo81(fallbackState))
        assertFalse(isActivelyConvertingTo81(plainState))
    }

    @Test
    fun failedPathsMatchesAndClearsTransformationsIgnoringReason() {
        val server = "https://one.example/".toHttpUrl()
        val statement = DeviceStatement(delivery = listOf("file", "hls"), video = emptyList())
        val paths = FailedPaths()
        val withReason = FailedTransformation(versionId = "ver-1", from = "7.6", to = "8.1", reason = "fel-detected")
        val duplicate = FailedTransformation(versionId = "ver-1", from = "7.6", to = "8.1", reason = "decoder-failed")
        val clearKey = FailedTransformation(versionId = "ver-1", from = "7.6", to = "8.1")

        paths.failedTransformation(server, withReason, statement)
        paths.failedTransformation(server, duplicate, statement)
        assertEquals(listOf(withReason), paths.stated(server, statement).failedTransformations)

        paths.transformationPlayed(server, clearKey)
        assertNull(paths.stated(server, statement).failedTransformations)
    }
}
