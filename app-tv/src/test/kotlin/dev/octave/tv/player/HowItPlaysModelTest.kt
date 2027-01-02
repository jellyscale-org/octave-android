package dev.octave.tv.player

import dev.octave.contract.Chosen
import dev.octave.contract.How
import dev.octave.contract.HowPicture
import dev.octave.contract.HowSound
import dev.octave.contract.Picture
import dev.octave.contract.Track
import dev.octave.contract.TrackDelivery
import dev.octave.playback.PictureLimit
import dev.octave.player.DynamicRange
import dev.octave.player.PictureFacts
import dev.octave.player.SoundFacts
import dev.octave.player.SoundFormat
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private val WORDS = TEST_WORDS
private val FOUR_K = TEST_FOUR_K
private val AS_IT_IS = TEST_AS_IT_IS
private val ATMOS = TEST_ATMOS

private fun audioTrack(
    id: String = "audio.0",
    codec: String,
    channels: Int?,
    language: String? = "eng",
    profile: String? = null,
    atmos: Boolean? = null,
    default: Boolean = true,
    audioDescription: Boolean = false,
) = testAudioTrack(id, codec, channels, language, profile, atmos, default, audioDescription)

private fun subtitleTrack(
    id: String,
    codec: String = "subrip",
    language: String? = "eng",
    image: Boolean = false,
    text: Boolean = true,
    beside: Boolean = false,
    forced: Boolean = false,
    hearingImpaired: Boolean = false,
    derivedFrom: String? = null,
) = testSubtitleTrack(id, codec, language, image, text, beside, forced, hearingImpaired, derivedFrom)

private fun converted(
    picture: HowPicture = FOUR_K,
    sound: HowSound = HowSound(sent = "as-it-is"),
    why: List<String> = emptyList(),
) = testConverted(picture, sound, why)

private fun rowOf(view: HowItPlaysView, part: String): HowRow? = view.rows.firstOrNull { it.part == part }

private fun passedThroughSound(format: String = "audio/true-hd", channels: Int = 8) =
    testPassedThroughSound(format, channels)

private fun decodedSound(format: String = "audio/true-hd", channels: Int = 8) = testDecodedSound(format, channels)

private fun pictureFacts(range: DynamicRange? = DynamicRange.HDR10, width: Int = 3840, height: Int = 2160) =
    testPictureFacts(range, width, height)

class HowItPlaysModelTest {
    @Test
    fun filmSentAsItIsWithPassthroughShowsEverythingMatching() {
        val view = howItPlays(
            HowItPlaysInput(
                how = AS_IT_IS,
                delivery = "file",
                soundTrack = ATMOS,
                subtitleLabel = "English",
                playerPicture = pictureFacts(DynamicRange.HDR10),
                playerSound = passedThroughSound(),
            ),
            WORDS.how,
        )
        assertEquals("Playing as it is: nothing converted, nothing lost.", view.summary)
        assertEquals(emptyList<String>(), view.notes)
        assertEquals(
            listOf(
                HowRow("Picture", "4K", "4K", differs = false),
                HowRow("Range", "HDR10", "HDR10", differs = false),
                HowRow("Sound", "English 7.1, Dolby TrueHD Atmos", "English 7.1, Dolby TrueHD Atmos", differs = false),
                HowRow("Subtitles", "English", "English", differs = false),
            ),
            view.rows,
        )
    }

    @Test
    fun summaryLinesUsePlainAddressFreeWording() {
        val reEncoded = FOUR_K.copy(sent = "re-encoded")
        val soundConverted = HowSound(sent = "converted", codec = "aac", channels = 2, filmCodec = "truehd", filmChannels = 8)

        fun summaryOf(how: How, playerSound: SoundFacts? = passedThroughSound(), playerPicture: PictureFacts? = null) =
            howItPlays(
                HowItPlaysInput(how = how, soundTrack = ATMOS, subtitleLabel = "Off", playerSound = playerSound, playerPicture = playerPicture),
                WORDS.how,
            ).summary

        assertEquals(
            "Picture converted for this TV. Sound plays as it is.",
            summaryOf(converted(picture = reEncoded)),
        )
        assertEquals(
            "Sound converted for this TV. Picture plays as it is.",
            summaryOf(converted(sound = soundConverted)),
        )
        assertEquals(
            "Picture and sound are converted for this TV.",
            summaryOf(converted(picture = reEncoded, sound = soundConverted)),
        )
        assertEquals(
            "Repackaged for this TV. Picture and sound play as they are.",
            summaryOf(converted()),
        )
        assertEquals(
            "Sent as it is. This TV changes the range.",
            summaryOf(AS_IT_IS.copy(picture = FOUR_K.copy(shown = "sdr"))),
        )
        assertEquals(
            "Sent as it is. This TV changes the sound.",
            summaryOf(AS_IT_IS, playerSound = decodedSound()),
        )
        assertEquals(
            "Sent as it is. This TV changes the range and sound.",
            summaryOf(AS_IT_IS.copy(picture = FOUR_K.copy(shown = "sdr")), playerSound = decodedSound()),
        )
    }

    @Test
    fun decodedBecauseTvDoesNotSupportFormatShowsNoteAndDropsAtmos() {
        val view = howItPlays(
            HowItPlaysInput(
                how = AS_IT_IS,
                delivery = "file",
                soundTrack = ATMOS,
                subtitleLabel = "English",
                playerPicture = pictureFacts(DynamicRange.HDR10),
                playerSound = decodedSound(),
                tvSound = TvSound(passedThrough = emptySet(), plays = setOf("truehd"), reported = emptySet()),
                soundChosen = false,
            ),
            WORDS.how,
        )
        assertEquals("Sent as it is. This TV changes the sound.", view.summary)
        assertEquals(
            HowRow(
                part = "Sound",
                film = "English 7.1, Dolby TrueHD Atmos",
                here = "English 7.1, Dolby TrueHD, without Atmos",
                differs = true,
                why = "This TV doesn’t support Dolby TrueHD, so Octave decodes it here.",
            ),
            rowOf(view, "Sound"),
        )
    }

    @Test
    fun decodedBecauseViewerTurnedOffFormatInSettingsShowsSettingsNote() {
        val tv = TvSound(passedThrough = setOf("truehd"), plays = setOf("truehd"), reported = setOf(SoundFormat.DOLBY_TRUEHD))
        val view = howItPlays(
            HowItPlaysInput(
                how = AS_IT_IS,
                delivery = "file",
                soundTrack = ATMOS,
                subtitleLabel = "Off",
                playerPicture = pictureFacts(DynamicRange.HDR10),
                playerSound = decodedSound(),
                tvSound = tv,
                soundChosen = true,
                soundNotSent = setOf(SoundFormat.DOLBY_TRUEHD),
            ),
            WORDS.how,
        )
        assertEquals("Sent as it is. This TV changes the sound.", view.summary)
        assertEquals(
            HowRow(
                part = "Sound",
                film = "English 7.1, Dolby TrueHD Atmos",
                here = "English 7.1, Dolby TrueHD, without Atmos",
                differs = true,
                why = "You turned off Dolby TrueHD in Settings, so Octave decodes it here.",
            ),
            rowOf(view, "Sound"),
        )
    }

    @Test
    fun decodedWithoutAtmosLossKeepsRegularWeightAndStillShowsNote() {
        val plainDts = audioTrack(codec = "dts", channels = 6, profile = "DTS")
        val tv = TvSound(passedThrough = setOf("dts"), plays = setOf("dts"), reported = setOf(SoundFormat.DTS))
        val view = howItPlays(
            HowItPlaysInput(
                how = AS_IT_IS,
                delivery = "file",
                soundTrack = plainDts,
                subtitleLabel = "Off",
                playerSound = decodedSound(format = "audio/vnd.dts", channels = 6),
                tvSound = tv,
                soundChosen = true,
                soundNotSent = setOf(SoundFormat.DTS),
            ),
            WORDS.how,
        )
        assertEquals(
            HowRow(
                part = "Sound",
                film = "English 5.1, DTS",
                here = "English 5.1, DTS",
                differs = false,
                why = "You turned off DTS in Settings, so Octave decodes it here.",
            ),
            rowOf(view, "Sound"),
        )
    }

    @Test
    fun nativeDecodedFormatsLikeAacAndFlacShowNoDecodeChange() {
        val aac = audioTrack(codec = "aac", channels = 2)
        val view = howItPlays(
            HowItPlaysInput(
                how = AS_IT_IS,
                delivery = "file",
                soundTrack = aac,
                subtitleLabel = "Off",
                playerSound = decodedSound(format = "audio/mp4a-latm", channels = 2),
            ),
            WORDS.how,
        )
        assertEquals("Playing as it is: nothing converted, nothing lost.", view.summary)
        assertEquals(HowRow("Sound", "English stereo, AAC", "English stereo, AAC", differs = false), rowOf(view, "Sound"))
    }

    @Test
    fun everyPublishedReasonMapsOnceInServerOrderWithoutNamingServer() {
        val reEncoded = FOUR_K.copy(sent = "re-encoded", width = 1920, height = 1080, filmWidth = 3840, filmHeight = 2160)
        fun say(why: List<String>, picture: HowPicture = reEncoded) =
            howItPlays(HowItPlaysInput(how = converted(picture = picture, why = why), soundTrack = ATMOS, subtitleLabel = "Off"), WORDS.how)

        assertEquals(
            "A data limit is set for this play, so picture and sound are converted to stay under it.",
            rowOf(say(listOf("data-cap", "fewer-lines")), "Picture")?.why,
        )
        assertEquals(
            "This TV plays up to 1080p, so the picture is converted.",
            rowOf(say(listOf("picture-not-played", "size-not-played", "fewer-lines")), "Picture")?.why,
        )
        assertEquals(
            "This TV doesn’t support interlaced pictures, so the picture is converted.",
            rowOf(say(listOf("picture-not-played", "interlaced-not-played")), "Picture")?.why,
        )
        assertEquals(
            "This TV doesn’t support this frame rate, so the picture is converted.",
            rowOf(say(listOf("picture-not-played", "frame-rate-not-played")), "Picture")?.why,
        )
        assertEquals(
            "The picture didn’t play on this TV, so it’s converted.",
            rowOf(say(listOf("picture-not-played", "failed-on-device")), "Picture")?.why,
        )
        assertEquals(
            "This TV doesn’t support this film’s picture, so it’s converted.",
            rowOf(say(listOf("picture-not-played")), "Picture")?.why,
        )
        assertEquals(
            "This file’s picture can’t play as it is, so it’s converted.",
            rowOf(say(listOf("picture-not-kept")), "Picture")?.why,
        )
        assertEquals(
            "This film is Dolby Vision only, which can’t be converted to standard range yet.",
            rowOf(say(listOf("range-not-converted")), "Range")?.why,
        )
        // Standard range alone (without machines-too-slow or range-not-played) still shows its own sentence.
        assertEquals(
            "Converted to standard range, with colors adjusted to look right on any screen.",
            rowOf(say(listOf("standard-range"), picture = reEncoded.copy(shown = "sdr")), "Range")?.why,
        )
        val combined = say(listOf("picture-not-played", "size-not-played", "range-not-played", "fewer-lines", "standard-range"))
        assertEquals("This TV plays up to 1080p, so the picture is converted.", rowOf(combined, "Picture")?.why)
        assertEquals(
            "This TV doesn’t support HDR10, so the picture is converted. Converted to standard range, with colors adjusted to look right on any screen.",
            rowOf(combined, "Range")?.why,
        )
        val fileNotes = say(listOf("player-misreads-file", "future-code", "container-not-played", "another-future"))
        assertEquals(
            listOf(
                "This TV reads this file’s timing wrong, so it’s repackaged as it plays.",
                "Converted to play on this TV.",
                "This TV can’t open this kind of file, so it’s repackaged as it plays.",
            ),
            fileNotes.notes,
        )
    }

    @Test
    fun hdrTheMachinesCannotConvertSaysSoOnRangeUnlessTheTvOrTheLimitIsTheReason() {
        val sdr = FOUR_K.copy(sent = "re-encoded", shown = "sdr", width = 1920, height = 1080)
        fun say(vararg why: String) = howItPlays(
            HowItPlaysInput(how = converted(picture = sdr, why = why.toList()), limit = PictureLimit.UpTo1080),
            WORDS.how,
        )

        mapOf(
            "machines-busy" to "This film’s HDR can’t be converted right now, so it plays in standard range.",
            "machines-too-slow" to "This film’s HDR can’t be converted fast enough, so it plays in standard range.",
        ).forEach { (code, line) ->
            val alone = say("standard-range", code)
            assertEquals(line, rowOf(alone, "Range")?.why)
            assertEquals(emptyList<String>(), alone.notes)

            val tvCannot = say("range-not-played", "standard-range", code)
            assertEquals(
                "This TV doesn’t support HDR10, so the picture is converted. " +
                    "Converted to standard range, with colors adjusted to look right on any screen.",
                rowOf(tvCannot, "Range")?.why,
            )
            assertEquals(emptyList<String>(), tvCannot.notes)

            val limited = say("picture-limit", "standard-range", code)
            assertEquals("Converted to fit your limit.", rowOf(limited, "Range")?.why)
            assertEquals(emptyList<String>(), limited.notes)
        }
    }

    @Test
    fun convertedSoundValuesFollowSoundRulesAndNeverAssumeStereoAac() {
        fun soundRow(sound: HowSound, track: Track, why: List<String> = listOf("sound-not-played")) =
            rowOf(howItPlays(HowItPlaysInput(how = converted(sound = sound, why = why), soundTrack = track), WORDS.how), "Sound")

        // Converted to another format: language and delivered channels only, never the result codec.
        assertEquals(
            HowRow(
                part = "Sound",
                film = "English 7.1, DTS:X",
                here = "English stereo",
                differs = true,
                why = "This TV doesn’t support DTS:X, so the sound is converted.",
            ),
            soundRow(
                HowSound(sent = "converted", codec = "aac", channels = 2, filmCodec = "dts", filmChannels = 8),
                audioTrack(codec = "dts", channels = 8, profile = "DTS-HD MA + DTS:X"),
            ),
        )
        // Same format with fewer channels: keeps film format, values show the drop with no sentence.
        assertEquals(
            HowRow(
                part = "Sound",
                film = "English 5.1, Dolby Digital Plus",
                here = "English stereo, Dolby Digital Plus",
                differs = true,
            ),
            soundRow(
                HowSound(sent = "converted", codec = "eac3", channels = 2, filmCodec = "eac3", filmChannels = 6),
                audioTrack(codec = "eac3", channels = 6),
                listOf("sound-not-played", "fewer-channels"),
            ),
        )
        // Only Atmos lost on conversion.
        assertEquals(
            HowRow(
                part = "Sound",
                film = "English 7.1, Dolby TrueHD Atmos",
                here = "English 7.1, Dolby TrueHD, without Atmos",
                differs = true,
                why = "This TV doesn’t support Atmos, so it plays without Atmos.",
            ),
            soundRow(
                HowSound(sent = "converted", codec = "truehd", channels = 8, filmCodec = "truehd", filmChannels = 8),
                ATMOS,
            ),
        )
        // Data-capped play with no delivered channels leaves the value out instead of assuming stereo AAC.
        assertEquals(
            HowRow(
                part = "Sound",
                film = "English 7.1, Dolby TrueHD Atmos",
                here = null,
                differs = false,
            ),
            soundRow(HowSound(sent = "converted"), ATMOS, listOf("data-cap")),
        )
        // Unknown codec shows no raw code and uses the unknown-format sentence.
        assertEquals(
            HowRow(
                part = "Sound",
                film = "Unknown language 5.1",
                here = "Unknown language 5.1",
                differs = false,
                why = "This TV doesn’t support this track’s format, so the sound is converted.",
            ),
            soundRow(
                HowSound(sent = "converted", codec = "aac", channels = 6, filmCodec = "made-up", filmChannels = 6),
                audioTrack(codec = "made-up", channels = 6, language = null),
            ),
        )
    }

    @Test
    fun aNarrowFilmAndItsConvertedPictureAreNamedByHeightToo() {
        val narrow = FOUR_K.copy(sent = "re-encoded", width = 960, height = 720, filmWidth = 1440, filmHeight = 1080)
        val view = howItPlays(
            HowItPlaysInput(how = testConverted(narrow, HowSound(sent = "as-it-is")), soundTrack = ATMOS, subtitleLabel = "Off"),
            WORDS.how,
        )

        val picture = rowOf(view, "Picture")
        assertEquals("1080p", picture?.film)
        assertEquals("720p", picture?.here)
    }

    @Test
    fun unknownAndFutureValuesLeaveMissingFactsOutWithNoRawCodesOrUnknown() {
        val future = howItPlays(
            HowItPlaysInput(
                how = How(
                    `as` = "made-up",
                    picture = FOUR_K.copy(sent = "made-up", hdr = "made-up-range", shown = "sdr", filmWidth = null),
                    sound = HowSound(sent = "made-up"),
                    why = listOf("made-up-reason", "another-made-up"),
                ),
                soundTrack = ATMOS,
                subtitleLabel = "Off",
            ),
            WORDS.how,
        )
        assertEquals("Picture and sound are converted for this TV.", future.summary)
        assertEquals(listOf("Converted to play on this TV."), future.notes)
        assertEquals(HowRow("Picture", film = null, here = "4K", differs = false), rowOf(future, "Picture"))
        assertEquals(HowRow("Range", film = null, here = "Standard range", differs = false), rowOf(future, "Range"))
        assertEquals(HowRow("Sound", film = "English 7.1, Dolby TrueHD Atmos", here = null, differs = false), rowOf(future, "Sound"))
        val serialized = future.toString()
        assertFalse(serialized.contains("made-up"))
        assertFalse(serialized.contains("Unknown"))
        assertFalse(serialized.contains("server", ignoreCase = true))
    }

    @Test
    fun absentPlayAnswerMakesNoQualityClaimAndShowsOnlyKnownSubtitles() {
        val view = howItPlays(HowItPlaysInput(how = null, subtitleLabel = "English"), WORDS.how)
        assertNull(view.summary)
        assertEquals(emptyList<String>(), view.notes)
        assertEquals(listOf(HowRow("Subtitles", "English", "English", differs = false)), view.rows)
    }

    @Test
    fun hdrFilmShownInSdrByPlayerReportsNoHdrWithoutOverwritingHdr10Plus() {
        val sdrByPlayer = howItPlays(
            HowItPlaysInput(how = AS_IT_IS, soundTrack = ATMOS, playerPicture = pictureFacts(DynamicRange.SDR)),
            WORDS.how,
        )
        assertEquals("Sent as it is. This TV changes the range.", sdrByPlayer.summary)
        assertEquals(
            HowRow("Range", "HDR10", "Standard range", differs = true, why = "This TV doesn’t support HDR."),
            rowOf(sdrByPlayer, "Range"),
        )

        // ColorInfo reports HDR10 for HDR10+; when the server confirmed hdr10-plus, it stays HDR10+.
        val hdr10Plus = howItPlays(
            HowItPlaysInput(
                how = AS_IT_IS.copy(picture = FOUR_K.copy(hdr = "hdr10-plus", shown = "hdr10-plus")),
                soundTrack = ATMOS,
                playerPicture = pictureFacts(DynamicRange.HDR10),
                playerSound = passedThroughSound(),
            ),
            WORDS.how,
        )
        assertEquals("Playing as it is: nothing converted, nothing lost.", hdr10Plus.summary)
        assertEquals(HowRow("Range", "HDR10+", "HDR10+", differs = false), rowOf(hdr10Plus, "Range"))
    }

    @Test
    fun pictureSubtitlesAreOneNoteCountedByLanguage() {
        fun pictures(id: String, language: String?, forced: Boolean = false) =
            subtitleTrack(id, codec = "hdmv_pgs_subtitle", language = language, image = true, text = false, forced = forced)
        fun copy(of: Track) =
            subtitleTrack("${of.id}-copy", codec = "webvtt", language = of.language, derivedFrom = of.id)
        fun note(vararg tracks: Track) =
            pictureSubtitleNote(tracks.toList(), startedPlaybackForTest(delivery = "hls"), Locale.US, WORDS.how)
        val english = pictures("en", "eng")
        val englishSigns = pictures("en-signs", "eng", forced = true)
        val french = pictures("fr", "fra")
        val spanish = pictures("es", "spa")
        val german = pictures("de", "deu")

        assertEquals(
            FittedNote("English subtitles are pictures, which this TV can’t show. A text copy is in the list."),
            note(english, englishSigns, copy(englishSigns)),
        )
        assertEquals(
            FittedNote(
                "English, French and Spanish subtitles are pictures, which this TV can’t show. " +
                    "Some have a text copy in the list.",
                "Subtitles in 3 languages are pictures, which this TV can’t show. Some have a text copy in the list.",
            ),
            note(spanish, french, english, copy(french)),
        )
        assertEquals(
            FittedNote(
                "English and French subtitles are pictures, which this TV can’t show. Text copies are in the list.",
                "Subtitles in 2 languages are pictures, which this TV can’t show. Text copies are in the list.",
            ),
            note(english, copy(english), french, copy(french)),
        )
        assertEquals(
            FittedNote("Subtitles in 4 languages are pictures, which this TV can’t show."),
            note(english, french, spanish, german),
        )
        assertEquals(
            FittedNote("Some subtitles are pictures, which this TV can’t show."),
            note(english, pictures("none", null)),
        )
        // A language with subtitles this TV can show is left out, and its copy with it. A text copy doesn't count.
        val englishText = subtitleTrack("en-text", language = "eng")
        assertEquals(
            FittedNote("French subtitles are pictures, which this TV can’t show."),
            note(english, copy(english), englishText, french),
        )
        assertEquals(null, note(english, englishText))
        // A TV that told the server it draws them has nothing to say about them.
        val drawn = startedPlaybackForTest(delivery = "hls", drawsPictures = true)
        assertEquals(null, pictureSubtitleNote(listOf(english), drawn, Locale.US, WORDS.how))
    }

    @Test
    fun versionPlayingNamesNotReadySizesOrFallsBackToGeneralLine() {
        val fourK = Picture(codec = "hevc", hdr = "hdr10", height = 2160, width = 3840)
        val hd = Picture(codec = "h264", hdr = "sdr", height = 1080, width = 1920)
        assertEquals(
            "Playing the 1080p version, because the 4K one isn’t ready yet.",
            versionPlaying(Chosen(asked = "v1", because = "not-ready"), fourK, hd, WORDS.how),
        )
        assertEquals(
            "Playing another version of this film.",
            versionPlaying(Chosen(asked = "v1", because = "device-cannot-play"), fourK, hd, WORDS.how),
        )
        assertEquals(
            "Playing another version of this film.",
            versionPlaying(Chosen(asked = "v1", because = "not-ready"), null, hd, WORDS.how),
        )
        assertNull(versionPlaying(null, fourK, hd, WORDS.how))
    }

    @Test
    fun nothingIsClaimedWhileTheFilmsTracksAreStillComing() {
        val pending = howItPlays(
            HowItPlaysInput(
                how = TEST_AS_IT_IS,
                soundTrack = null,
                subtitleLabel = "Off",
                playerPicture = testPictureFacts(),
                tracksPending = true,
            ),
            WORDS.how,
        )
        assertEquals(HowItPlaysView(pending = true), pending)
    }

    @Test
    fun aDeliveryTheAppDoesNotKnowReadsAsConvertedAndNotAsRepackaged() {
        val unknown = AS_IT_IS.copy(`as` = "made-up")

        listOf(ATMOS, null).forEach { soundTrack ->
            val view = howItPlays(HowItPlaysInput(how = unknown, soundTrack = soundTrack), WORDS.how)

            assertEquals("Converted to play on this TV.", view.summary)
        }
    }

    // The Sound row isn't shown when the sound isn't known, and the summary then never speaks of the sound.
    @Test
    fun withoutTheSoundTheSummarySpeaksOnlyOfThePicture() {
        val reEncoded = FOUR_K.copy(sent = "re-encoded")

        fun viewOf(how: How) = howItPlays(
            HowItPlaysInput(how = how, soundTrack = null, subtitleLabel = "Off", playerPicture = null),
            WORDS.how,
        )

        assertEquals("Picture plays as it is.", viewOf(AS_IT_IS).summary)
        assertEquals("Picture converted for this TV.", viewOf(converted(picture = reEncoded)).summary)
        assertEquals(
            "Sent as it is. This TV changes the range.",
            viewOf(AS_IT_IS.copy(picture = FOUR_K.copy(shown = "sdr"))).summary,
        )
        assertEquals("Repackaged for this TV. Picture plays as it is.", viewOf(converted()).summary)
        assertTrue(viewOf(AS_IT_IS).rows.none { it.part == "Sound" })
    }
}
