package dev.octave.tv.player

import dev.octave.contract.decodePlayback
import dev.octave.player.DynamicRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

private val PROFILE_7_HDR10_ANSWER = """{
    "audio": [],
    "chosen": null,
    "delivery": "file",
    "endsAfterSilenceMs": 120000,
    "fileStartMs": 0,
    "how": {
        "as": "as-it-is",
        "picture": {
            "codec": "hevc",
            "deliveredProfile": "hdr10",
            "enhancementLayer": "fel",
            "hdr": "dolby-vision",
            "height": 2160,
            "rangePreservation": "base-layer-preservation",
            "sent": "as-it-is",
            "shown": "hdr10",
            "sourceProfile": "7.6",
            "transform": "7.6->hdr10",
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

class HowItPlaysProfile7Hdr10Test {
    private val how = decodePlayback(PROFILE_7_HDR10_ANSWER).how

    @Test
    fun passedThroughSoundShowsHdr10AndTvChangesRange() {
        val view = howItPlays(
            HowItPlaysInput(
                how = how,
                delivery = "file",
                soundTrack = TEST_ATMOS,
                playerPicture = testPictureFacts(range = DynamicRange.HDR10),
                playerSound = testPassedThroughSound(),
            ),
            TEST_WORDS.how,
        )

        assertEquals("Sent as it is. This TV changes the range.", view.summary)
        val range = view.rows.first { it.part == "Range" }
        assertEquals("Dolby Vision", range.film)
        assertEquals("HDR10", range.here)
        assertEquals(true, range.differs)
        assertNull(range.why)
        val sound = view.rows.first { it.part == "Sound" }
        assertEquals("English 7.1, Dolby TrueHD Atmos", sound.film)
        assertEquals("English 7.1, Dolby TrueHD Atmos", sound.here)
        assertFalse(sound.differs)
    }

    @Test
    fun decodedSoundShowsHdr10AndTvChangesRangeAndSound() {
        val view = howItPlays(
            HowItPlaysInput(
                how = how,
                delivery = "file",
                soundTrack = TEST_ATMOS,
                playerPicture = testPictureFacts(range = DynamicRange.HDR10),
                playerSound = testDecodedSound(),
            ),
            TEST_WORDS.how,
        )

        assertEquals("Sent as it is. This TV changes the range and sound.", view.summary)
        val range = view.rows.first { it.part == "Range" }
        assertEquals("Dolby Vision", range.film)
        assertEquals("HDR10", range.here)
        val sound = view.rows.first { it.part == "Sound" }
        assertEquals("English 7.1, Dolby TrueHD Atmos", sound.film)
        assertEquals("English 7.1, Dolby TrueHD, without Atmos", sound.here)
    }
}
