package dev.octave.tv

import android.media.MediaCodecInfo.CodecProfileLevel
import dev.octave.contract.VideoCapability
import dev.octave.player.DeviceCapabilities
import dev.octave.player.DynamicRange
import dev.octave.player.VideoDecoder
import dev.octave.player.VideoProfile
import dev.octave.tv.FakeCodecs.Step
import dev.octave.tv.player.statementOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private const val HEVC = "video/hevc"

private val MAIN = VideoProfile("Main", level = CodecProfileLevel.HEVCMainTierLevel51)
private val MAIN_10 = VideoProfile("Main 10", level = CodecProfileLevel.HEVCMainTierLevel51)
private val MAIN_10_HDR10 = MAIN_10.copy(ranges = setOf(DynamicRange.HDR10))
private val MAIN_10_HDR10_PLUS = MAIN_10.copy(ranges = setOf(DynamicRange.HDR10, DynamicRange.HDR10_PLUS))

private val UHD_AT_60 = Step(3840, 2160, 60.0)
private val UHD_8K_AT_30 = Step(7680, 4320, 30.0)

// What a TV tells jellyscale of the pictures it shows, from what its decoders and display confirm.
class VideoStatementTest {
    private fun decoder(
        name: String,
        vararg profiles: VideoProfile,
        format: String = HEVC,
        hardware: Boolean = true,
        width: Int = 7680,
        height: Int = 4320,
    ) = VideoDecoder(format, name, hardware, profiles.toList(), width, height)

    private fun statedBy(
        decoders: List<VideoDecoder>,
        steps: Map<String, List<Step>>,
        display: List<DynamicRange> = emptyList(),
    ): List<VideoCapability> {
        val device = DeviceCapabilities(decoders, audioDecoders = emptyList(), display, passthrough = emptyList())
        return statementOf(device, FakeCodecs(steps)).video.orEmpty()
    }

    private fun hevcAt(
        vararg steps: Step,
        profiles: List<VideoProfile> = listOf(MAIN, MAIN_10),
        display: List<DynamicRange> = emptyList(),
    ) =
        statedBy(listOf(decoder("hevc", *profiles.toTypedArray())), mapOf("hevc" to steps.toList()), display)

    // A decoder that takes 8K at 15 frames and 4K at 60 has no one largest picture: one entry for each.
    @Test
    fun aSlowLargestSizeDoesNotRefuseASmallerTitle() {
        val video = hevcAt(UHD_AT_60, Step(7680, 4320, 15.0))

        assertTrue(video.plays("hevc", "main-10", 153, 3840, 2160, 24.0))
        assertTrue(video.plays("hevc", "main-10", 153, 3840, 2160, 60.0))
        assertTrue(video.plays("hevc", "main-10", 153, 7680, 4320, 15.0))
        assertFalse(video.plays("hevc", "main-10", 153, 7680, 4320, 24.0))
        assertEquals(2, video.count { "main-10" in it.profiles })
    }

    @Test
    fun aWiderPictureIsStatedOnlyWhereTheDecoderConfirmsIt() {
        val video = hevcAt(Step(4096, 2160, 30.0), Step(3840, 2160, 60.0))

        assertTrue(video.plays("hevc", "main", 153, 4096, 2160, 30.0))
        assertFalse(video.plays("hevc", "main", 153, 4096, 2160, 60.0))
        assertTrue(video.plays("hevc", "main", 153, 3840, 2160, 60.0))
    }

    // The decoder lists 8192 by 8192 as its largest, yet takes no picture that large: no entry may state it.
    @Test
    fun aSizeTheDecoderListsButDoesNotConfirmIsNotStated() {
        val video = statedBy(
            listOf(decoder("hevc", MAIN, width = 8192, height = 8192)),
            mapOf("hevc" to listOf(Step(4096, 2160, 30.0))),
        )

        assertEquals(listOf(4096), video.map { it.maxWidth }.distinct())
        assertEquals(listOf(2160), video.map { it.maxHeight }.distinct())
    }

    @Test
    fun aProfileIsNotCreditedWithAnotherProfilesLevelOrRange() {
        val main = VideoProfile("Main", level = CodecProfileLevel.HEVCMainTierLevel41)
        val video = hevcAt(
            UHD_AT_60,
            profiles = listOf(main, MAIN_10_HDR10),
            display = listOf(DynamicRange.HDR10),
        )

        assertTrue(video.plays("hevc", "main", 123, 1920, 1080, 24.0))
        assertFalse(video.plays("hevc", "main", 153, 1920, 1080, 24.0))
        assertFalse(video.plays("hevc", "main", 123, 1920, 1080, 24.0, "hdr10"))
        assertTrue(video.plays("hevc", "main-10", 153, 3840, 2160, 24.0, "hdr10"))
    }

    @Test
    fun hdrIsStatedOnlyWhereTheDisplayShowsItAndTheDecoderTakesTenBits() {
        val allRanges = listOf(DynamicRange.HDR10, DynamicRange.HLG)

        val dark = hevcAt(UHD_AT_60, profiles = listOf(MAIN_10), display = emptyList())
        val eightBit = hevcAt(UHD_AT_60, profiles = listOf(MAIN), display = allRanges)
        val bright = hevcAt(UHD_AT_60, profiles = listOf(MAIN_10), display = allRanges)

        assertEquals(listOf("sdr"), dark.single().ranges)
        assertEquals(listOf("sdr"), eightBit.single().ranges)
        assertEquals(listOf("sdr", "hdr10", "hlg"), bright.single().ranges)
    }

    @Test
    fun hdr10PlusIsStatedOnlyWhereTheDecoderNamesItAndTheDisplayShowsIt() {
        val plus = listOf(MAIN_10_HDR10_PLUS)
        val both = listOf(DynamicRange.HDR10, DynamicRange.HDR10_PLUS)

        val unnamed = hevcAt(UHD_AT_60, profiles = listOf(MAIN_10_HDR10), display = both)
        val plain = hevcAt(UHD_AT_60, profiles = plus, display = listOf(DynamicRange.HDR10))
        val shown = hevcAt(UHD_AT_60, profiles = plus, display = both)

        assertEquals(listOf("sdr", "hdr10"), unnamed.single().ranges)
        assertEquals(listOf("sdr", "hdr10"), plain.single().ranges)
        assertEquals(listOf("sdr", "hdr10", "hdr10-plus"), shown.single().ranges)
    }

    private val dolbyVision = decoder("dolby", VideoProfile("5"), VideoProfile("8"), format = "video/dolby-vision")

    private fun withDolbyVision(
        display: List<DynamicRange>,
        dolby: VideoDecoder = dolbyVision,
        dolbySteps: List<Step> = listOf(UHD_AT_60),
    ) =
        statedBy(
            listOf(decoder("hevc", MAIN, MAIN_10_HDR10), dolby),
            mapOf("hevc" to listOf(UHD_AT_60), "dolby" to dolbySteps),
            display,
        )

    @Test
    fun dolbyVisionIsStatedOnlyForTheProfilesItsDecoderListsAndWhereTheDisplayShowsIt() {
        val shown = withDolbyVision(listOf(DynamicRange.HDR10, DynamicRange.DOLBY_VISION))
        val notShown = withDolbyVision(listOf(DynamicRange.HDR10))
        val only8 = withDolbyVision(
            listOf(DynamicRange.HDR10, DynamicRange.DOLBY_VISION),
            dolby = decoder("dolby", VideoProfile("8"), format = "video/dolby-vision"),
        )

        assertEquals(listOf(listOf(5, 8)), shown.filter { "dolby-vision" in it.ranges }.map { it.dolbyVisionProfiles })
        assertEquals(listOf("main-10"), shown.single { "dolby-vision" in it.ranges }.profiles)
        assertTrue(notShown.none { "dolby-vision" in it.ranges || it.dolbyVisionProfiles.orEmpty().isNotEmpty() })
        assertEquals(listOf(listOf(8)), only8.filter { "dolby-vision" in it.ranges }.map { it.dolbyVisionProfiles })
    }

    // The Dolby Vision decoder takes 4K at 30 only: that holds back Dolby Vision at 60, not the plain picture.
    @Test
    fun aSlowerDolbyVisionDecoderDoesNotHoldBackThePlainPicture() {
        val video = withDolbyVision(
            listOf(DynamicRange.HDR10, DynamicRange.DOLBY_VISION),
            dolbySteps = listOf(Step(3840, 2160, 30.0)),
        )

        assertTrue(video.plays("hevc", "main-10", 153, 3840, 2160, 60.0, "hdr10"))
        assertTrue(video.plays("hevc", "main-10", 153, 3840, 2160, 30.0, "dolby-vision"))
        assertFalse(video.plays("hevc", "main-10", 153, 3840, 2160, 60.0, "dolby-vision"))
    }

    // VP8 names no profile or level, so no picture's level or profile can be held against the decoder.
    @Test
    fun vp8IsStatedAtTheSizesItsDecoderConfirmsWithNoProfileOrLevel() {
        val vp8 = decoder("vp8", format = "video/x-vnd.on2.vp8", width = 1920, height = 1080)

        val video = statedBy(listOf(vp8), mapOf("vp8" to listOf(Step(1920, 1080, 60.0))))

        val entry = video.single()
        assertEquals("vp8", entry.codec)
        assertEquals(emptyList<String>(), entry.profiles)
        assertEquals(0, entry.maxLevel)
        assertEquals(listOf(1920, 1080, 60.0), listOf(entry.maxWidth, entry.maxHeight, entry.maxFrameRate))
    }

    @Test
    fun aDecoderWithoutAKnownLevelIsLeftOut() {
        val unleveled = VideoProfile("Main 10", level = null)

        assertEquals(emptyList<VideoCapability>(), hevcAt(UHD_AT_60, profiles = listOf(unleveled)))
    }

    // A software decoder may say it takes a picture it cannot keep up with: only the hardware one is stated.
    @Test
    fun aSoftwareDecoderIsStatedOnlyWhereNoHardwareDecoderTakesTheCodec() {
        val hardware = decoder("hardware", MAIN, width = 3840, height = 2160)
        val software = decoder("software", MAIN, hardware = false)
        val steps = mapOf("hardware" to listOf(Step(3840, 2160, 30.0)), "software" to listOf(UHD_8K_AT_30))

        val both = statedBy(listOf(hardware, software), steps)
        val onlySoftware = statedBy(listOf(software), steps)

        assertFalse(both.plays("hevc", "main", 153, 7680, 4320, 24.0))
        assertTrue(onlySoftware.plays("hevc", "main", 153, 7680, 4320, 24.0))
    }

    // Where only software takes a 10-bit picture, it still plays as SDR, but no HDR is claimed for it.
    @Test
    fun aSoftwareDecoderStatesNoHdr() {
        val software = decoder("software", MAIN_10_HDR10_PLUS, hardware = false)
        val display = listOf(DynamicRange.HDR10, DynamicRange.HDR10_PLUS, DynamicRange.HLG)

        val entry = statedBy(listOf(software), mapOf("software" to listOf(UHD_AT_60)), display).single()

        assertEquals(listOf("sdr"), entry.ranges)
        assertEquals(null, entry.dolbyVisionTransformations)
    }

    @Test
    fun theSameDeviceIsStatedTheSameEachTime() {
        val decoders = listOf(decoder("hevc", MAIN, MAIN_10_HDR10), dolbyVision)
        val steps = mapOf("hevc" to listOf(UHD_AT_60, UHD_8K_AT_30), "dolby" to listOf(UHD_AT_60))
        val display = listOf(DynamicRange.HDR10, DynamicRange.DOLBY_VISION)

        assertEquals(statedBy(decoders, steps, display), statedBy(decoders, steps, display))
    }

    @Test
    fun onRejectReportsDecisionsWithoutChangingTheStatement() {
        val hardware = decoder("hevc-hw", MAIN, MAIN_10_HDR10, VideoProfile("Main 10", level = null), width = 3840, height = 2160)
        val software = decoder("hevc-sw", MAIN, hardware = false)
        val dvWithProfile9 = decoder("dv", VideoProfile("8"), VideoProfile("9"), format = "video/dolby-vision")
        val device = DeviceCapabilities(
            videoDecoders = listOf(hardware, software, dvWithProfile9),
            audioDecoders = emptyList(),
            displayRanges = listOf(DynamicRange.HDR10, DynamicRange.DOLBY_VISION),
            passthrough = emptyList(),
        )
        val limits = FakeCodecs(
            mapOf(
                "hevc-hw" to listOf(Step(3840, 2160, 60.0), Step(1920, 1080, 60.0)),
                "hevc-sw" to listOf(UHD_8K_AT_30),
                "dv" to listOf(Step(1920, 1080, 30.0)),
            ),
        )
        val notes = mutableListOf<String>()

        val baseline = statementOf(device, limits).video.orEmpty()
        val withNotes = statementOf(device, limits, notes::add).video.orEmpty()

        assertEquals(baseline, withNotes)
        assertTrue(notes.any { it.contains("hevc-sw") && it.contains("software") && it.contains("hardware") })
        assertTrue(notes.any { it.contains("level missing") })
        assertTrue(notes.any { it.contains("8-bit profile") })
        assertTrue(notes.any { it.contains("7680x4320") && it.contains("frameRate returned null") })
        assertTrue(notes.any { it.contains("profile 9") && it.contains("8-bit H.264") })
        assertTrue(notes.any { it.contains("does not list profile 7") })
        assertTrue(notes.any { it.contains("3840x2160") && it.contains("DV decoder frameRate returned null") })
        assertTrue(notes.any { it.startsWith("collapsed:") && it.contains("covered by") })
    }

    @Test
    fun onRejectReportsMissingDisplayDolbyVisionWithoutChangingTheStatement() {
        val device = DeviceCapabilities(
            videoDecoders = listOf(decoder("hevc", MAIN_10_HDR10), dolbyVision),
            audioDecoders = emptyList(),
            displayRanges = listOf(DynamicRange.HDR10),
            passthrough = emptyList(),
        )
        val limits = FakeCodecs(mapOf("hevc" to listOf(UHD_AT_60), "dolby" to listOf(UHD_AT_60)))
        val notes = mutableListOf<String>()

        val baseline = statementOf(device, limits).video.orEmpty()
        val withNotes = statementOf(device, limits, notes::add).video.orEmpty()

        assertEquals(baseline, withNotes)
        assertEquals(1, notes.count { it.contains("display does not report DOLBY_VISION") })
    }
}
