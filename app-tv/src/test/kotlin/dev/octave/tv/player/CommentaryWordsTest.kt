package dev.octave.tv.player

import dev.octave.contract.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class CommentaryWordsTest {
    private val strings = CommentaryStrings(
        only = "Commentary",
        numbered = { "Commentary $it" },
        prefixed = { "Commentary: $it" },
        duplicate = { name, n -> "$name ($n)" },
        unknownLanguage = "Unknown language",
        mono = "mono",
        stereo = "stereo",
        channels = { "$it channels" },
        ac3 = "Dolby Digital",
        eac3 = "Dolby Digital Plus",
        truehd = "Dolby TrueHD",
        dts = "DTS",
        dtsHdMa = "DTS-HD MA",
        aac = "AAC",
        atmos = { "$it Atmos" },
        audioDescription = "audio description",
        hardOfHearing = "for hard of hearing",
    )

    private fun commentary(
        id: String,
        title: String? = null,
        language: String? = "eng",
        channels: Int? = 2,
        codec: String = "ac3",
        profile: String? = null,
        atmos: Boolean? = null,
        default: Boolean = false,
        audioDescription: Boolean = false,
        hearingImpaired: Boolean = false,
    ) = Track(
        audioDescription = audioDescription,
        atmos = atmos,
        beside = false,
        channels = channels,
        codec = codec,
        commentary = true,
        default = default,
        forced = false,
        hearingImpaired = hearingImpaired,
        id = id,
        image = false,
        kind = "audio",
        language = language,
        profile = profile,
        text = false,
        title = title,
    )

    private fun ordinary(id: String) = commentary(id, title = "Main Audio", channels = 8, codec = "truehd", default = true)
        .copy(commentary = false)

    @Test
    fun namedCommentaryKeepsWordsAndShowsChannelAndFormatBeneathWithoutOriginal() {
        val tracks = listOf(
            ordinary("main"),
            commentary("c1", "Commentary by director Ana Whitlock and writer Tomas Reyes", default = true),
        )
        val labels = commentaryLabels(tracks, Locale.US, strings)

        assertFalse("main" in labels)
        val label = checkNotNull(labels["c1"])
        assertEquals("Commentary by director Ana Whitlock and writer Tomas Reyes", label.title)
        assertEquals("English stereo, Dolby Digital", label.beneath)
        assertEquals(
            "Commentary by director Ana Whitlock and writer Tomas Reyes English stereo, Dolby Digital",
            label.spoken,
        )
    }

    @Test
    fun titleWithoutCommentaryWordGetsPrefix() {
        val labels = commentaryLabels(
            listOf(commentary("c1", "Director Ana Whitlock and writer Tomas Reyes")),
            Locale.US,
            strings,
        )
        assertEquals("Commentary: Director Ana Whitlock and writer Tomas Reyes", labels["c1"]?.title)
    }

    @Test
    fun soundDetailsBetweenSpacedSlashesAreDroppedWhileOtherPartsStay() {
        val labels = commentaryLabels(
            listOf(
                commentary("c1", "Commentary by Ana Whitlock / Tomas Reyes / English / Dolby Digital 2.0 / 48 kHz / 192 kbps / -27 dB"),
                commentary("c2", "Director's Cut / Ana Whitlock / DTS-HD MA 5.1 / 448 kb/s"),
                commentary("c3", "English / Dolby Digital Plus 2.0 / 48kHz / dialnorm -31"),
            ),
            Locale.US,
            strings,
        )
        assertEquals("Commentary by Ana Whitlock / Tomas Reyes", labels["c1"]?.title)
        assertEquals("Commentary: Director's Cut / Ana Whitlock", labels["c2"]?.title)
        assertEquals("Commentary 3", labels["c3"]?.title)
    }

    @Test
    fun shortEnglishWordsAreNeverDroppedAsTwoLetterLanguageCodes() {
        val labels = commentaryLabels(
            listOf(
                commentary("c1", "Commentary by Ana Whitlock (in German) / it is no ordinary talk", language = "deu", codec = "dts"),
            ),
            Locale.US,
            strings,
        )
        assertEquals("Commentary by Ana Whitlock (in German) / it is no ordinary talk", labels["c1"]?.title)
        assertEquals("German stereo, DTS", labels["c1"]?.beneath)
    }

    @Test
    fun singleUnnamedCommentaryHasNoNumberAndMultipleUsePositionAmongAllCommentaries() {
        val single = commentaryLabels(listOf(commentary("c1", null)), Locale.US, strings)
        assertEquals("Commentary", single["c1"]?.title)

        val mixed = listOf(
            ordinary("main"),
            commentary("c1", "Commentary by director Ana Whitlock"),
            commentary("c2", null),
            commentary("c3", "Audio track 2"),
            commentary("c4", "Commentary by film historian Peter Hallam", language = "deu", codec = "dts"),
        )
        val labels = commentaryLabels(mixed, Locale.US, strings)
        assertEquals("Commentary by director Ana Whitlock", labels["c1"]?.title)
        assertEquals("Commentary 2", labels["c2"]?.title)
        assertEquals("Commentary 3", labels["c3"]?.title)
        assertEquals("Commentary by film historian Peter Hallam", labels["c4"]?.title)
    }

    @Test
    fun duplicateCommentariesWithSameTitleAndBeneathAreNumbered() {
        val tracks = listOf(
            commentary("c1", "Commentary by Ana Whitlock", language = "eng", channels = 2, codec = "ac3"),
            commentary("c2", "Commentary by Ana Whitlock", language = "eng", channels = 2, codec = "ac3"),
            commentary("c3", "Commentary by Ana Whitlock", language = "deu", channels = 2, codec = "ac3"),
        )
        val labels = commentaryLabels(tracks, Locale.US, strings)
        assertEquals("Commentary by Ana Whitlock", labels["c1"]?.title)
        assertEquals("Commentary by Ana Whitlock (2)", labels["c2"]?.title)
        assertEquals("Commentary by Ana Whitlock", labels["c3"]?.title)
    }

    @Test
    fun beneathUsesFullFormatTableAndKeepsNonCommentaryPurposes() {
        val tracks = listOf(
            commentary("c1", "A", language = "eng", channels = 1, codec = "ac3", profile = "Dolby Digital EX"),
            commentary("c2", "B", language = "eng", channels = 6, codec = "dts", profile = "DTS-HD MA + DTS:X"),
            commentary("c3", "C", language = "eng", channels = 2, codec = "dts", profile = "DTS-HD HRA"),
            commentary("c4", "D", language = "eng", channels = 2, codec = "eac3", atmos = true),
            commentary("c5", "E", language = "eng", channels = 2, codec = "pcm_s24le"),
            commentary("c6", "F", language = null, channels = 4, codec = "future_codec", audioDescription = true, hearingImpaired = true),
        )
        val labels = commentaryLabels(tracks, Locale.US, strings)
        assertEquals("English mono, Dolby Digital EX", labels["c1"]?.beneath)
        assertEquals("English 5.1, DTS:X", labels["c2"]?.beneath)
        assertEquals("English stereo, DTS-HD HRA", labels["c3"]?.beneath)
        assertEquals("English stereo, Dolby Digital Plus Atmos", labels["c4"]?.beneath)
        assertEquals("English stereo, PCM", labels["c5"]?.beneath)
        assertEquals("Unknown language 4 channels, audio description, for hard of hearing", labels["c6"]?.beneath)
    }

    @Test
    fun slashesBetweenNamesAllowDisplayBreaksWithoutChangingSpokenText() {
        val labels = commentaryLabels(
            listOf(commentary("c1", "Commentary by Ana/Tomas")),
            Locale.US,
            strings,
        )
        val label = checkNotNull(labels["c1"])
        assertEquals("Commentary by Ana/Tomas", label.title)
        assertEquals("Commentary by Ana/\u200BTomas", label.displayTitle)
    }

    @Test
    fun untrustedBidiControlCharactersAndHugeTitlesAreSanitized() {
        val hostile = "\u202ECommentary\u0007 by Ana Whitlock " + "x".repeat(5_000)
        val labels = commentaryLabels(listOf(commentary("c1", hostile)), Locale.US, strings)
        val label = checkNotNull(labels["c1"])
        assertFalse(label.title.contains('\u202E'))
        assertFalse(label.title.contains('\u0007'))
        assertTrue(label.title.length <= 500)
        assertTrue(label.title.startsWith("Commentary by Ana Whitlock"))
    }
}
