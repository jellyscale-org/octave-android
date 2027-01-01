package dev.octave.tv.player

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
    private fun view(
        why: List<String>,
        picture: HowPicture = SMALLER,
        sound: HowSound = KEPT,
        limit: PictureLimit = PictureLimit.UpTo720,
    ) = howItPlays(
        HowItPlaysInput(
            how = testConverted(picture, sound, why = why),
            soundTrack = TEST_ATMOS,
            subtitleLabel = "Off",
            limit = limit,
        ),
        TEST_WORDS.how,
    )

    private fun HowItPlaysView.why(part: String) = rows.firstOrNull { it.part == part }?.why

    private fun HowItPlaysView.pictureHere() = rows.first { it.part == "Picture" }.here

    private fun pictureSent(width: Int, height: Int, limit: PictureLimit) =
        view(listOf("data-cap", "fewer-lines"), SMALLER.copy(width = width, height = height), limit = limit)
            .pictureHere()

    @Test
    fun aPictureConvertedForTheLimitIsNamedByTheSizeDeliveredAsTheSettingNamesIt() {
        assertEquals("540p", pictureSent(960, 540, PictureLimit.UpTo540))
        // A wide film has fewer lines than its size's name, and a narrow one is narrower than its box.
        assertEquals("540p", pictureSent(960, 402, PictureLimit.UpTo540))
        assertEquals("720p", pictureSent(960, 720, PictureLimit.UpTo720))
        assertEquals("360p", pictureSent(640, 268, PictureLimit.UpTo360))
        assertEquals("240p", pictureSent(426, 178, PictureLimit.UpTo240))
        // Smaller than the limit allows is named for what it is.
        assertEquals("360p", pictureSent(640, 360, PictureLimit.UpTo540))
    }

    @Test
    fun aSmallPictureTheLimitDidNotConvertIsStillSd() {
        val small = AS_IT_IS_PICTURE.copy(width = 960, height = 540, filmWidth = 960)

        assertEquals("SD", view(listOf("data-cap"), picture = small).pictureHere())
    }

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
    fun soundConvertedForTheLimitSaysSoAndNothingOfThePicture() {
        val view = view(listOf("data-cap", "fewer-channels"), picture = AS_IT_IS_PICTURE, sound = LOWERED)

        assertEquals("Sound converted to fit your limit. Picture plays as it is.", view.summary)
        assertEquals("Converted to fit your limit.", view.why("Sound"))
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

    @Test
    fun pictureLimitWithNothingConvertedSaysNothingOfConversion() {
        val asItIs = AS_IT_IS_PICTURE.copy(width = 960, height = 540, filmWidth = 960)
        val view = howItPlays(
            HowItPlaysInput(
                how = testConverted(asItIs, KEPT, why = listOf("picture-limit")).copy(`as` = "as-it-is"),
                soundTrack = TEST_ATMOS,
                subtitleLabel = "Off",
                limit = PictureLimit.UpTo720,
            ),
            TEST_WORDS.how,
        )

        assertEquals("Playing as it is: nothing converted, nothing lost.", view.summary)
        assertEquals("SD", view.pictureHere())
        assertNull(view.why("Picture"))
        assertNull(view.why("Range"))
        assertNull(view.why("Sound"))
        assertEquals(emptyList<String>(), view.notes)
    }

    @Test
    fun pictureLimitOnlyRepackagedSaysNothingOfTheLimit() {
        val view = view(listOf("picture-limit"), picture = AS_IT_IS_PICTURE)

        assertEquals("Repackaged for this TV. Picture and sound play as they are.", view.summary)
        assertNull(view.why("Picture"))
        assertNull(view.why("Sound"))
        assertEquals(emptyList<String>(), view.notes)
    }

    @Test
    fun pictureLimitWithConvertedPictureSaysTheLimit() {
        val view = view(listOf("picture-limit", "fewer-lines"))

        assertEquals("Picture converted to fit your limit of 720p. Sound plays as it is.", view.summary)
        assertEquals("Converted to fit your limit of 720p.", view.why("Picture"))
        assertNull(view.why("Sound"))
        assertEquals(emptyList<String>(), view.notes)
    }

    @Test
    fun pictureLimitWithConvertedRangeAndSoundSaysTheLimit() {
        val view = view(listOf("picture-limit", "fewer-lines", "standard-range", "fewer-channels"), SMALLER.copy(hdr = "hdr10"), LOWERED)

        assertEquals("Picture and sound converted to fit your limit of 720p.", view.summary)
        assertEquals("Converted to fit your limit of 720p.", view.why("Picture"))
        assertEquals("Converted to fit your limit.", view.why("Range"))
        assertEquals("Converted to fit your limit.", view.why("Sound"))
    }

    @Test
    fun pictureLimitWithoutAKnownLimitNeverShowsDataCapWordingOrUnknownNote() {
        val view = howItPlays(
            HowItPlaysInput(
                how = testConverted(AS_IT_IS_PICTURE, KEPT, why = listOf("picture-limit")).copy(`as` = "as-it-is"),
                soundTrack = TEST_ATMOS,
                subtitleLabel = "Off",
                limit = null,
            ),
            TEST_WORDS.how,
        )

        assertEquals("Playing as it is: nothing converted, nothing lost.", view.summary)
        assertNull(view.why("Picture"))
        assertEquals(emptyList<String>(), view.notes)
    }
}
