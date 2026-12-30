package dev.octave.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ColorInfo
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(UnstableApi::class)
class FactsTest {
    @Test
    fun matchesTheExactFrameRateOrAWholeMultipleOfIt() {
        val film = 24_000f / 1_001f

        assertEquals(true, matchesFrameRate(film, 23.976f))
        assertEquals(true, matchesFrameRate(film, 47.952f))
        assertEquals(false, matchesFrameRate(film, 24f))
        assertEquals(true, matchesFrameRate(25f, 50f))
        assertEquals(false, matchesFrameRate(25f, 60f))
        assertEquals(null, matchesFrameRate(null, 60f))
        assertEquals(null, matchesFrameRate(film, null))
    }

    @Test
    fun takesAnMkvFrameRateOnlyFromASaneStatedFrameDuration() {
        assertEquals(24_000f / 1_001f, checkNotNull(statedFrameRate(41_708_333)), 0.001f)
        assertEquals("none stated", null, statedFrameRate(0))
        assertEquals("a million frames a second", null, statedFrameRate(1_000))
        assertEquals("one frame in two seconds", null, statedFrameRate(2_000_000_000))
    }

    @Test
    fun asksForTheFilmsFrameRateOnlyWhileItIsOnScreen() {
        assertEquals(23.976f, frameRateToAsk(23.976f, onScreen = true))
        assertEquals(null, frameRateToAsk(23.976f, onScreen = false))
        assertEquals(null, frameRateToAsk(-1f, onScreen = true))
        assertEquals(null, frameRateToAsk(null, onScreen = true))
    }

    @Test
    fun namesHdrOnlyWhenTheDisplayReportsIt() {
        val hdr10 = picture(C.COLOR_TRANSFER_ST2084)
        val hlg = picture(C.COLOR_TRANSFER_HLG)

        assertEquals(DynamicRange.HDR10, shownRange(hdr10, dolbyVisionDecoder = false, display = listOf(DynamicRange.HDR10)))
        assertEquals(null, shownRange(hdr10, dolbyVisionDecoder = false, display = emptyList()))
        assertEquals(null, shownRange(hlg, dolbyVisionDecoder = false, display = listOf(DynamicRange.HDR10)))
        assertEquals(DynamicRange.SDR, shownRange(picture(C.COLOR_TRANSFER_SDR), dolbyVisionDecoder = false, display = emptyList()))
        assertEquals(null, shownRange(picture(null), dolbyVisionDecoder = false, display = listOf(DynamicRange.HDR10)))
    }

    @Test
    fun namesDolbyVisionOnlyFromItsDecoderOnADisplayThatShowsIt() {
        val dolbyVision = picture(C.COLOR_TRANSFER_ST2084)

        assertEquals(DynamicRange.DOLBY_VISION, shownRange(dolbyVision, dolbyVisionDecoder = true, display = listOf(DynamicRange.DOLBY_VISION)))
        assertEquals(null, shownRange(dolbyVision, dolbyVisionDecoder = true, display = listOf(DynamicRange.HDR10)))
        assertEquals(DynamicRange.HDR10, shownRange(dolbyVision, dolbyVisionDecoder = false, display = listOf(DynamicRange.HDR10, DynamicRange.DOLBY_VISION)))
        assertEquals(8, dolbyVisionProfile("dvhe.08.06"))
        assertEquals(5, dolbyVisionProfile("dvh1.05.06"))
        assertEquals(null, dolbyVisionProfile("hvc1.2.4.L153"))
    }

    @Test
    fun saysAtmosOnlyWhereTheFormatTellsIt() {
        assertEquals(true, atmosIn(MimeTypes.AUDIO_E_AC3_JOC))
        assertEquals(false, atmosIn(MimeTypes.AUDIO_AC3))
        assertEquals(null, atmosIn(MimeTypes.AUDIO_TRUEHD))
        assertEquals(null, atmosIn(MimeTypes.AUDIO_E_AC3))
    }

    @Test
    fun saysChannelsOnlyWhereTheFileGivesARealCount() {
        val sound = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_AAC)
        assertEquals(6, knownChannels(sound.setChannelCount(6).build()))
        assertEquals(null, knownChannels(sound.setChannelCount(0).build()))
        assertEquals(null, knownChannels(sound.setChannelCount(Format.NO_VALUE).build()))
    }

    @Test
    fun describesColorInfoOmittingUnsetFields() {
        val hdr10 = ColorInfo.Builder()
            .setColorSpace(C.COLOR_SPACE_BT2020)
            .setColorTransfer(C.COLOR_TRANSFER_ST2084)
            .setColorRange(C.COLOR_RANGE_LIMITED)
            .build()
        val fullHlg = ColorInfo.Builder()
            .setColorSpace(C.COLOR_SPACE_BT709)
            .setColorTransfer(C.COLOR_TRANSFER_HLG)
            .setColorRange(C.COLOR_RANGE_FULL)
            .build()
        val sdrOnly = ColorInfo.Builder().setColorTransfer(C.COLOR_TRANSFER_SDR).build()
        val empty = ColorInfo.Builder().build()

        assertEquals("BT2020 / ST2084 PQ / Limited", describeColorInfo(hdr10))
        assertEquals("BT709 / HLG / Full", describeColorInfo(fullHlg))
        assertEquals("SDR", describeColorInfo(sdrOnly))
        assertEquals(null, describeColorInfo(empty))
    }

    @Test
    fun namesAudioTrackEncodingsForDiagnostics() {
        assertEquals("PCM 16-bit", encodingName(C.ENCODING_PCM_16BIT))
        assertEquals("PCM Float", encodingName(C.ENCODING_PCM_FLOAT))
        assertEquals("AC-3", encodingName(C.ENCODING_AC3))
        assertEquals("E-AC-3", encodingName(C.ENCODING_E_AC3))
        assertEquals("E-AC-3 JOC", encodingName(C.ENCODING_E_AC3_JOC))
        assertEquals("TrueHD", encodingName(C.ENCODING_DOLBY_TRUEHD))
        assertEquals("DTS", encodingName(C.ENCODING_DTS))
        assertEquals("DTS-HD", encodingName(C.ENCODING_DTS_HD))
        assertEquals("DTS:X", encodingName(C.ENCODING_DTS_UHD_P2))
        assertEquals("AC-4", encodingName(C.ENCODING_AC4))
        assertEquals("encoding 999", encodingName(999))
    }

    @Test
    fun exposesOptionalDiagnosticFieldsOnPictureAndSoundFacts() {
        val defaultPicture = PictureFacts(
            format = MimeTypes.VIDEO_H265,
            decoder = "c2.android.hevc.decoder",
            hardwareDecoder = true,
            width = 3840,
            height = 2160,
            pixelAspectRatio = 1f,
            frameRate = 24f,
            dolbyVisionProfile = null,
            range = DynamicRange.HDR10,
            displayRefreshRate = 24f,
            frameRateMatched = true,
        )
        assertEquals(null, defaultPicture.codecs)
        assertEquals(null, defaultPicture.colorInfo)
        assertEquals(null, defaultPicture.decoderMimeType)

        val diagnosticPicture = defaultPicture.copy(
            codecs = "dvhe.07.06",
            colorInfo = "BT2020 / ST2084 PQ / Limited",
            decoderMimeType = MimeTypes.VIDEO_H265,
        )
        assertEquals("dvhe.07.06", diagnosticPicture.codecs)
        assertEquals("BT2020 / ST2084 PQ / Limited", diagnosticPicture.colorInfo)
        assertEquals(MimeTypes.VIDEO_H265, diagnosticPicture.decoderMimeType)

        val defaultSound = SoundFacts(
            format = MimeTypes.AUDIO_TRUEHD,
            channels = 8,
            atmos = null,
            decoder = null,
            output = SoundOutput.PASSED_THROUGH,
        )
        assertEquals(null, defaultSound.encoding)
        assertEquals("TrueHD", defaultSound.copy(encoding = encodingName(C.ENCODING_DOLBY_TRUEHD)).encoding)
    }

    private fun picture(transfer: Int?): Format {
        val colour = transfer?.let { ColorInfo.Builder().setColorTransfer(it).setColorSpace(C.COLOR_SPACE_BT2020).build() }
        return Format.Builder().setSampleMimeType(MimeTypes.VIDEO_H265).setColorInfo(colour).build()
    }
}
