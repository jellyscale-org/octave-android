package dev.octave.tv.player

import dev.octave.contract.Track
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

// What the viewer reads on each subtitle row, for groups of tracks that share a language.
internal class SubtitleNamesTest {
    private val viewer = Locale.US
    private val words = EnglishHowWords()

    @Test
    fun regionsTellTracksApartAndTheirTitlesNeverShow() {
        val names = rows(
            track("1", "spa", "Castilian"),
            track("2", "spa", "Latin American [SDH]"),
            track("3", "por", "European"),
            track("4", "por", "Brazilian"),
            track("5", "fre", "Parisian"),
            track("6", "fre", "Canadian"),
            track("7", "ger", "Marigold Crew release"),
        )

        assertEquals(
            listOf(
                "French (France)",
                "French (Canada)",
                "German",
                "Portuguese (Portugal)",
                "Portuguese (Brazil)",
                "Spanish (Spain)",
                "Spanish (Latin America) · Deaf & hard of hearing",
            ),
            names,
        )
    }

    @Test
    fun aRegionEveryTrackSharesIsLeftOutAndATrueDuplicateIsOneRow() {
        val names = rows(
            track("1", "eng", "United States"),
            track("2", "eng", "United States SDH", hearingImpaired = true),
            track("3", "eng", "United States SDH", hearingImpaired = true),
        )

        assertEquals(listOf("English", "English · Deaf & hard of hearing"), names)
    }

    @Test
    fun theShowingTrackOfADuplicatePairIsTheOneListed() {
        val pair = listOf(track("first", "eng", "SDH"), track("second", "eng", "SDH"))

        assertEquals(listOf("second"), listedSubtitles(pair, viewer, "Unknown", preferred = setOf("second")).map { it.id })
        assertEquals(listOf("first"), listedSubtitles(pair, viewer, "Unknown", preferred = emptySet()).map { it.id })
        assertEquals("English · Deaf & hard of hearing", serverSubtitleNames(pair, viewer, words)["second"])
    }

    @Test
    fun rowsThatStillReadAlikeAreNumbered() {
        val names = rows(track("1", "eng", "Marigold"), track("2", "eng", "Juniper"), track("3", "eng", null))

        assertEquals(listOf("English", "English (2)", "English (3)"), names)
    }

    @Test
    fun theServersCodeAndMarksComeBeforeTheTitle() {
        val names = rows(
            track("1", "spa-419", "Castilian"),
            track("2", "spa-ES", null),
            track("3", "spa-MX", null),
            track("4", "eng", "Marigold", signsAndSongs = true),
            track("5", "eng", null, forced = true, hearingImpaired = true, commentary = true),
        )

        assertEquals(
            listOf(
                "English · Signs & foreign",
                "English · Signs & foreign, deaf & hard of hearing, commentary",
                "Spanish (Latin America)",
                "Spanish (Mexico)",
                "Spanish (Spain)",
            ),
            names.sorted(),
        )
    }

    @Test
    fun aTitleMakesATrackSignsOnlyWhereItSaysForced() {
        val names = rows(
            track("1", "dan", "with Signs"),
            track("2", "deu", "No Signs"),
            track("3", "fin", "Without signs"),
            track("4", "fra", "Forced"),
            track("5", "ita", "Non-Forced"),
            track("6", "nld", "Not forced"),
            track("7", "swe", "Commentary"),
        )

        assertEquals(
            listOf(
                "Danish",
                "Dutch",
                "Finnish",
                "French · Signs & foreign",
                "German",
                "Italian",
                "Swedish · Commentary",
            ),
            names,
        )
    }

    @Test
    fun chineseNamesTheSpokenAndWrittenForm() {
        val names = rows(
            track("1", "zho", "Mandarin Simplified"),
            track("2", "zho", "Traditional, Hong Kong"),
            track("3", "yue", null),
        )

        assertEquals(
            listOf("Chinese (Mandarin, Simplified)", "Chinese (Traditional, Hong Kong)", "Chinese (Cantonese)"),
            names,
        )
        assertEquals(listOf("Chinese (Cantonese)"), rows(track("1", "zho", "Cantonese")))
        assertEquals(listOf("Chinese"), rows(track("1", "zho", "Mandarin")))
    }

    @Test
    fun aTextCopyIsNamedAfterItsPicture() {
        val names = rows(
            track("1", "spa", "Castilian", text = false),
            track("2", "spa", "Castilian", derivedFrom = "1"),
            track("3", "spa", "Latino"),
        )

        assertEquals(
            listOf("Spanish (Spain) · Text copy", "Spanish (Latin America)", "Spanish (Spain)"),
            names,
        )
    }

    private fun rows(vararg tracks: Track): List<String> {
        val names = serverSubtitleNames(tracks.toList(), viewer, words)
        return listedSubtitles(tracks.toList(), viewer, "Unknown", preferred = emptySet()).map { names.getValue(it.id) }
    }

    private fun track(
        id: String,
        language: String,
        title: String?,
        forced: Boolean = false,
        hearingImpaired: Boolean = false,
        commentary: Boolean = false,
        signsAndSongs: Boolean? = null,
        text: Boolean = true,
        derivedFrom: String? = null,
    ): Track {
        val unmarked = testSubtitleTrack(id, language = language, text = text, derivedFrom = derivedFrom)
        return unmarked.copy(
            title = title,
            forced = forced,
            hearingImpaired = hearingImpaired,
            commentary = commentary,
            signsAndSongs = signsAndSongs,
        )
    }
}
