package dev.octave.tv.settings

import dev.octave.contract.LanguagePreferences
import dev.octave.contract.SUBTITLES_ALWAYS
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MenuLanguagesTest {
    // A TV names hundreds of languages where a computer running the tests names only the common ones, so the names are
    // given here.
    @Test
    fun aLanguageWithATwoLetterCodeIsOfferedAndOneWithoutIsNot() {
        val offered = menuLanguages(mapOf("ace" to "ace", "fra" to "fr", "deu" to "de"))
        assertTrue(offered.containsAll(listOf("fra", "deu")))
        assertTrue("ace" !in offered)
    }

    @Test
    fun groupsAndRetiredCodesAreNotOffered() {
        val offered = menuLanguages(mapOf("hbs" to "sh", "mol" to "mo", "bih" to "bh"))
        assertTrue(offered.none { it in listOf("hbs", "mol", "bih") })
    }

    // Films are in these too, though none has a two-letter code. Each is chosen by the code the server gives a track.
    @Test
    fun cantoneseCebuanoFilipinoAndHawaiianAreOfferedByName() {
        listOf(LanguageRow.Audio, LanguageRow.SubtitleLanguage).forEach { row ->
            val offered = SUBTITLED.optionsOf(row, Locale.US).filterNotNull().associateWith { languageWords(it, Locale.US) }
            val named = mapOf("yue" to "Cantonese", "ceb" to "Cebuano", "fil" to "Filipino", "haw" to "Hawaiian")
            assertEquals(named, offered.filterKeys(named::containsKey))
        }
    }

    // The server gives every Tagalog track as Filipino, so a viewer who chose Tagalog would never be matched.
    @Test
    fun tagalogIsNotOffered() {
        listOf(LanguageRow.Audio, LanguageRow.SubtitleLanguage).forEach { row ->
            assertTrue("tgl" !in SUBTITLED.optionsOf(row, Locale.US))
        }
        assertTrue("tgl" !in menuLanguages(mapOf("tgl" to "tl")))
    }

    private companion object {
        val SUBTITLED = LanguagePreferences(audioMode = "original", subtitleMode = SUBTITLES_ALWAYS)
    }
}
