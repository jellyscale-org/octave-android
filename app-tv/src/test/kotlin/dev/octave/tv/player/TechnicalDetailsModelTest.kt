package dev.octave.tv.player

import dev.octave.contract.HowSound
import dev.octave.player.DynamicRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private fun techRowOf(view: TechnicalDetailsView, part: String): TechnicalRow? =
    view.rows.firstOrNull { it.part == part }

class TechnicalDetailsModelTest {
    @Test
    fun technicalDetailsShowsDirectFilePassthroughAndTvStateWords() {
        val details = technicalDetails(
            HowItPlaysInput(
                how = TEST_AS_IT_IS,
                delivery = "file",
                soundTrack = TEST_ATMOS,
                subtitleTrack = testSubtitleTrack("sub.0", codec = "subrip", beside = false),
                subtitleDelivery = "in-file",
                playerPicture = testPictureFacts(DynamicRange.HDR10),
                playerSound = testPassedThroughSound(),
            ),
            TEST_WORDS,
        )
        assertEquals(
            TechnicalRow("Delivery", TechnicalCell("Original file"), TechnicalCell("Direct file"), differs = false),
            techRowOf(details, "Delivery"),
        )
        assertEquals(
            TechnicalRow(
                "Video",
                TechnicalCell("HEVC · 3840 × 2160", "HDR10"),
                TechnicalCell("HEVC · 3840 × 2160", "HDR10 · Sent as it is"),
                differs = false,
            ),
            techRowOf(details, "Video"),
        )
        assertEquals(
            TechnicalRow(
                "Audio",
                TechnicalCell("Dolby TrueHD Atmos", "truehd · 8 channels (7.1)"),
                TechnicalCell("Dolby TrueHD Atmos", "truehd · 8 channels · Sent as it is"),
                differs = false,
            ),
            techRowOf(details, "Audio"),
        )
        assertEquals(
            TechnicalRow("Subtitles", TechnicalCell("SubRip (SRT)", "In file"), TechnicalCell("In file"), differs = false),
            techRowOf(details, "Subtitles"),
        )
    }

    @Test
    fun technicalDetailsShowsDecodedOnThisTvAndHlsConvertedAndRepackaged() {
        val decoded = technicalDetails(
            HowItPlaysInput(
                how = TEST_AS_IT_IS.copy(picture = TEST_FOUR_K.copy(shown = "sdr")),
                delivery = "file",
                soundTrack = TEST_ATMOS,
                subtitlesOff = true,
                playerPicture = testPictureFacts(DynamicRange.SDR),
                playerSound = testDecodedSound(),
            ),
            TEST_WORDS,
        )
        assertEquals(
            TechnicalRow(
                "Video",
                TechnicalCell("HEVC · 3840 × 2160", "HDR10"),
                TechnicalCell("HEVC · 3840 × 2160", "Sent as it is · shown in standard range on this TV"),
                differs = false,
            ),
            techRowOf(decoded, "Video"),
        )
        assertEquals(
            TechnicalRow(
                "Audio",
                TechnicalCell("Dolby TrueHD Atmos", "truehd · 8 channels (7.1)"),
                TechnicalCell("Dolby TrueHD, without Atmos", "truehd · 8 channels · Decoded on this TV"),
                differs = true,
            ),
            techRowOf(decoded, "Audio"),
        )
        assertEquals(
            TechnicalRow("Subtitles", TechnicalCell("Off"), TechnicalCell("Off"), differs = false),
            techRowOf(decoded, "Subtitles"),
        )

        val hlsConverted = technicalDetails(
            HowItPlaysInput(
                how = testConverted(
                    picture = TEST_FOUR_K.copy(
                        sent = "re-encoded",
                        codec = "h264",
                        width = 1920,
                        height = 1080,
                        filmCodec = "hevc",
                        filmWidth = 3840,
                        filmHeight = 2160,
                        shown = "sdr",
                    ),
                    sound = HowSound(
                        sent = "converted",
                        codec = "aac",
                        channels = 2,
                        filmCodec = "truehd",
                        filmChannels = 8,
                    ),
                ),
                delivery = "hls",
                soundTrack = TEST_ATMOS,
                subtitleTrack = testSubtitleTrack("sub.0", codec = "subrip", beside = true),
                subtitleDelivery = "webvtt",
            ),
            TEST_WORDS,
        )
        assertEquals(
            TechnicalRow(
                "Delivery",
                TechnicalCell("Original file"),
                TechnicalCell("HLS stream", "Container repackaged"),
                differs = true,
            ),
            techRowOf(hlsConverted, "Delivery"),
        )
        assertEquals(
            TechnicalRow(
                "Video",
                TechnicalCell("HEVC · 3840 × 2160", "HDR10"),
                TechnicalCell("H.264 · 1920 × 1080", "Standard range · re-encoded"),
                differs = true,
            ),
            techRowOf(hlsConverted, "Video"),
        )
        assertEquals(
            TechnicalRow(
                "Audio",
                TechnicalCell("Dolby TrueHD Atmos", "truehd · 8 channels (7.1)"),
                TechnicalCell("AAC · Stereo", "aac · 2 channels · converted"),
                differs = true,
            ),
            techRowOf(hlsConverted, "Audio"),
        )
        assertEquals(
            TechnicalRow("Subtitles", TechnicalCell("SubRip (SRT)", "Sidecar"), TechnicalCell("WebVTT"), differs = true),
            techRowOf(hlsConverted, "Subtitles"),
        )
        assertTrue(hlsConverted.toString().indexOf("Unknown") == -1)
    }
}
