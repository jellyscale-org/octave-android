package dev.octave.tv.player

import dev.octave.contract.decodePlayback
import dev.octave.player.DolbyVisionConversionFacts
import dev.octave.player.DolbyVisionEnhancementLayer
import dev.octave.player.DynamicRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private val PROFILE_7_TO_8_1_ANSWER = """{
    "audio": [],
    "chosen": null,
    "delivery": "file",
    "endsAfterSilenceMs": 120000,
    "fileStartMs": 0,
    "how": {
        "as": "as-it-is",
        "picture": {
            "codec": "hevc",
            "deliveredProfile": "8.1",
            "enhancementLayer": "mel",
            "hdr": "dolby-vision",
            "height": 2160,
            "rangePreservation": "dynamic-metadata-preservation",
            "sent": "as-it-is",
            "shown": "dolby-vision",
            "sourceProfile": "7.6",
            "transform": "7.6->8.1",
            "width": 3840
        },
        "sound": { "sent": "as-it-is" },
        "why": []
    },
    "id": "0b6f3c1e-2d4a-4e8b-9c7d-5a1f2e3d4c01",
    "lengthMs": 5712000,
    "link": "/api/stream/v1/playbacks/qqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqq01/film.mkv",
    "mimeType": "video/x-matroska",
    "reportEveryMs": 10000,
    "startMs": 0,
    "subtitles": [],
    "titleId": "5eb97db7-0e14-4f7e-a883-38f7173f875f",
    "versionId": "7d2a4f10-5c3e-4b9a-8f61-0e2d3c4b5a69"
}"""

private val ACTIVE_CONVERSION_PICTURE = testPictureFacts(range = DynamicRange.DOLBY_VISION).copy(
    dolbyVisionConversion = DolbyVisionConversionFacts(
        sourceCodecs = "dvhe.07.06",
        targetCodecs = "dvhe.08.06",
        enhancementLayer = DolbyVisionEnhancementLayer.MEL,
        convertedAccessUnits = 1L,
    ),
)

class HowItPlaysProfile7To81Test {
    private val how = decodePlayback(PROFILE_7_TO_8_1_ANSWER).how

    @Test
    fun whileConvertingShowsDesignerSummaryAndReasonOnMatchingDolbyVisionRow() {
        val view = howItPlays(
            HowItPlaysInput(
                how = how,
                delivery = "file",
                soundTrack = TEST_ATMOS,
                playerPicture = ACTIVE_CONVERSION_PICTURE,
                playerSound = testPassedThroughSound(),
                dolbyVisionFallback = false,
            ),
            TEST_WORDS.how,
        )

        assertEquals("Sent as it is. This TV converts the Dolby Vision.", view.summary)
        val range = view.rows.first { it.part == "Range" }
        assertEquals("Dolby Vision", range.film)
        assertEquals("Dolby Vision", range.here)
        assertFalse(range.differs)
        assertEquals(
            "This TV doesn’t support this kind of Dolby Vision, so Octave converts it here.",
            range.why,
        )
    }

    @Test
    fun whileConvertingWithDecodedSoundSaysConvertsDolbyVisionAndChangesSound() {
        val view = howItPlays(
            HowItPlaysInput(
                how = how,
                delivery = "file",
                soundTrack = TEST_ATMOS,
                playerPicture = ACTIVE_CONVERSION_PICTURE,
                playerSound = testDecodedSound(),
                dolbyVisionFallback = false,
            ),
            TEST_WORDS.how,
        )

        assertEquals(
            "Sent as it is. This TV converts the Dolby Vision and changes the sound.",
            view.summary,
        )
    }

    @Test
    fun waitsOnPendingUntilConversionStartsOrFallsBackToAvoidFlicker() {
        val input = HowItPlaysInput(
            how = how,
            delivery = "file",
            soundTrack = TEST_ATMOS,
            playerPicture = testPictureFacts(range = DynamicRange.DOLBY_VISION),
            playerSound = testPassedThroughSound(),
            firstFrameShown = false,
            dolbyVisionFallback = false,
        )

        assertTrue(howItPlays(input, TEST_WORDS.how).pending)
        assertTrue(technicalDetails(input, TEST_WORDS).rows.isEmpty())
    }

    @Test
    fun afterFirstFrameWithNothingConvertedClaimsNoConversionAndSaysWhatPlayerReports() {
        val input = HowItPlaysInput(
            how = how,
            delivery = "file",
            soundTrack = TEST_ATMOS,
            playerPicture = testPictureFacts(range = DynamicRange.HDR10),
            playerSound = testPassedThroughSound(),
            firstFrameShown = true,
            dolbyVisionFallback = false,
        )

        val view = howItPlays(input, TEST_WORDS.how)
        assertFalse(view.pending)
        assertEquals("Sent as it is. This TV changes the range.", view.summary)
        val range = view.rows.first { it.part == "Range" }
        assertEquals("Dolby Vision", range.film)
        assertEquals("HDR10", range.here)
        assertTrue(range.differs)
        assertNull(range.why)
    }

    @Test
    fun doesNotClaimConversionFromRangePreservationWithoutTransform76To81() {
        val withoutTransform = how.copy(picture = how.picture.copy(transform = null))
        val view = howItPlays(
            HowItPlaysInput(
                how = withoutTransform,
                delivery = "file",
                soundTrack = TEST_ATMOS,
                playerPicture = ACTIVE_CONVERSION_PICTURE,
                playerSound = testPassedThroughSound(),
                dolbyVisionFallback = false,
            ),
            TEST_WORDS.how,
        )

        assertEquals("Playing as it is: nothing converted, nothing lost.", view.summary)
    }

    @Test
    fun technicalDetailsWhileConvertingShowsProfilesAndMarksVideoRowDifferent() {
        val tech = technicalDetails(
            HowItPlaysInput(
                how = how,
                delivery = "file",
                soundTrack = TEST_ATMOS,
                playerPicture = ACTIVE_CONVERSION_PICTURE,
                playerSound = testPassedThroughSound(),
                dolbyVisionFallback = false,
            ),
            TEST_WORDS,
        )

        val delivery = tech.rows.first { it.part == "Delivery" }
        assertEquals(TechnicalCell("Original file"), delivery.original)
        assertEquals(TechnicalCell("Direct file"), delivery.delivered)
        assertFalse(delivery.differs)

        val video = tech.rows.first { it.part == "Video" }
        assertEquals(TechnicalCell("HEVC · 3840 × 2160", "Dolby Vision Profile 7"), video.original)
        assertEquals(
            TechnicalCell(
                "HEVC · 3840 × 2160",
                "Dolby Vision Profile 8.1 · converted on this TV, without the enhancement layer",
                emphasized = "Dolby Vision Profile 8.1",
            ),
            video.delivered,
        )
    }

    @Test
    fun technicalDetailsLeavesOutSourceProfileNumberWhenMissing() {
        val withoutSource = how.copy(picture = how.picture.copy(sourceProfile = null))
        val tech = technicalDetails(
            HowItPlaysInput(
                how = withoutSource,
                delivery = "file",
                soundTrack = TEST_ATMOS,
                playerPicture = ACTIVE_CONVERSION_PICTURE,
                playerSound = testPassedThroughSound(),
                dolbyVisionFallback = false,
            ),
            TEST_WORDS,
        )

        val video = tech.rows.first { it.part == "Video" }
        assertEquals("Dolby Vision", video.original.secondary)
        assertEquals(
            "Dolby Vision Profile 8.1 · converted on this TV, without the enhancement layer",
            video.delivered.secondary,
        )
    }

    @Test
    fun afterFallbackShowsHdr10WordsAndTechnicalDetails() {
        val input = HowItPlaysInput(
            how = how,
            delivery = "file",
            soundTrack = TEST_ATMOS,
            playerPicture = null,
            playerSound = testPassedThroughSound(),
            dolbyVisionFallback = true,
        )
        val view = howItPlays(input, TEST_WORDS.how)
        val tech = technicalDetails(input, TEST_WORDS)

        assertEquals("Sent as it is. This TV changes the range.", view.summary)
        val range = view.rows.first { it.part == "Range" }
        assertEquals("Dolby Vision", range.film)
        assertEquals("HDR10", range.here)
        assertTrue(range.differs)
        assertNull(range.why)

        val video = tech.rows.first { it.part == "Video" }
        assertEquals("Dolby Vision Profile 7", video.original.secondary)
        assertEquals("HDR10 · base layer only", video.delivered.secondary)
    }
}
