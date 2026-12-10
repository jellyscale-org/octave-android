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

    private fun picture(transfer: Int?): Format {
        val colour = transfer?.let { ColorInfo.Builder().setColorTransfer(it).setColorSpace(C.COLOR_SPACE_BT2020).build() }
        return Format.Builder().setSampleMimeType(MimeTypes.VIDEO_H265).setColorInfo(colour).build()
    }
}
