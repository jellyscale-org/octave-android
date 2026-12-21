package dev.octave.tv.player

import dev.octave.contract.How
import dev.octave.contract.HowContainer
import dev.octave.contract.HowPicture
import dev.octave.contract.HowSound
import dev.octave.player.DynamicRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

// A Dolby Vision profile 7 film on a TV that shows its HDR10 base: the server copies the picture with the Dolby Vision
// layers removed, so the picture is sent as it is, and still lists range-not-played in why. Only the sound is converted.
private val STRIPPED_DOLBY_VISION = How(
    `as` = "converted",
    container = HowContainer(sent = "converted"),
    picture = HowPicture(
        codec = "hevc",
        hdr = "hdr10",
        height = 2160,
        sent = "as-it-is",
        shown = "hdr10",
        width = 3840,
    ),
    sound = HowSound(sent = "converted", codec = "eac3", channels = 6, filmCodec = "truehd", filmChannels = 8),
    why = listOf("range-not-played", "sound-not-played", "fewer-channels"),
)

class HowItPlaysStrippedDolbyVisionTest {
    @Test
    fun pictureSentAsItIsNeverSaysTheTvConvertsThePicture() {
        val view = howItPlays(
            HowItPlaysInput(
                how = STRIPPED_DOLBY_VISION,
                soundTrack = testAudioTrack(codec = "truehd", channels = 8, profile = "Dolby TrueHD + Dolby Atmos", atmos = true),
                playerPicture = testPictureFacts(range = DynamicRange.HDR10),
            ),
            TEST_WORDS.how,
        )

        val range = view.rows.first { it.part == "Range" }
        assertEquals("HDR10", range.film)
        assertEquals("HDR10", range.here)
        assertNull(range.why)
    }

    @Test
    fun convertedPictureStillSaysWhyItIsConverted() {
        val reEncoded = STRIPPED_DOLBY_VISION.copy(
            picture = STRIPPED_DOLBY_VISION.picture.copy(sent = "re-encoded", hdr = "hdr10", shown = "sdr"),
        )

        val view = howItPlays(
            HowItPlaysInput(how = reEncoded, playerPicture = testPictureFacts(range = DynamicRange.SDR)),
            TEST_WORDS.how,
        )

        val range = view.rows.first { it.part == "Range" }
        assertEquals("This TV doesn’t support HDR10, so the picture is converted.", range.why)
    }
}
