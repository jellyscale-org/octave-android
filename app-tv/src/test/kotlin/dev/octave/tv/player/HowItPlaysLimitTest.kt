package dev.octave.tv.player

import dev.octave.contract.HowContainer
import dev.octave.contract.HowPicture
import dev.octave.contract.HowSound
import dev.octave.playback.PictureLimit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private val AS_IT_IS_PICTURE = TEST_FOUR_K.copy(hdr = "sdr", shown = "sdr", filmWidth = 3840)
private val SMALLER = HowPicture(
    codec = "h264",
    hdr = "sdr",
    height = 720,
    sent = "re-encoded",
    shown = "sdr",
    width = 1280,
    filmWidth = 3840,
    filmHeight = 2160,
)
private val LOWERED = HowSound(sent = "converted", codec = "aac", channels = 2, filmCodec = "truehd", filmChannels = 8)
private val KEPT = HowSound(sent = "as-it-is")

// How it plays under a picture limit of 720p.
class HowItPlaysLimitTest {
    private fun view(why: List<String>, picture: HowPicture = SMALLER, sound: HowSound = KEPT) = howItPlays(
        HowItPlaysInput(
            how = testConverted(picture, sound, HowContainer(sent = "converted"), why),
            soundTrack = TEST_ATMOS,
            subtitleLabel = "Off",
            limit = PictureLimit.UpTo720,
        ),
        TEST_WORDS.how,
    )

    private fun HowItPlaysView.why(part: String) = rows.firstOrNull { it.part == part }?.why

    @Test
    fun aPictureConvertedForTheLimitSaysTheLimit() {
        val view = view(listOf("data-cap", "rendition-chosen", "fewer-lines"))

        assertEquals("Picture converted to fit your limit of 720p. Sound plays as it is.", view.summary)
        assertEquals("Converted to fit your limit of 720p.", view.why("Picture"))
        assertNull(view.why("Sound"))
        assertEquals(emptyList<String>(), view.notes)
    }

    @Test
    fun hdrLostForTheLimitSaysSoOnRange() {
        val view = view(listOf("data-cap", "standard-range"), picture = SMALLER.copy(hdr = "hdr10"))

        assertEquals("Converted to fit your limit.", view.why("Range"))
    }

    @Test
    fun soundLoweredForTheLimitSaysSoAndNothingOfThePicture() {
        val view = view(listOf("data-cap", "fewer-channels"), picture = AS_IT_IS_PICTURE, sound = LOWERED)

        assertEquals("Sound lowered to fit your limit. Picture plays as it is.", view.summary)
        assertEquals("Lowered to fit your limit.", view.why("Sound"))
        assertNull(view.why("Picture"))
    }

    @Test
    fun pictureAndSoundConvertedForTheLimitAreSaidTogether() {
        val view = view(listOf("data-cap", "fewer-lines", "fewer-channels"), sound = LOWERED)

        assertEquals("Picture and sound converted to fit your limit of 720p.", view.summary)
    }

    @Test
    fun soundThisTvCannotPlayIsNotBlamedOnTheLimit() {
        val view = view(listOf("data-cap", "fewer-lines", "sound-not-played"), sound = LOWERED)

        assertEquals("Picture converted to fit your limit of 720p. Sound converted for this TV.", view.summary)
        assertEquals("This TV doesn’t support Dolby TrueHD, so the sound is converted.", view.why("Sound"))
    }

    @Test
    fun aFilmOnlyRepackagedUnderTheLimitSaysNothingOfIt() {
        val view = view(listOf("data-cap"), picture = AS_IT_IS_PICTURE)

        assertEquals("Repackaged for this TV. Picture and sound play as they are.", view.summary)
        assertNull(view.why("Picture"))
        assertNull(view.why("Sound"))
    }
}
