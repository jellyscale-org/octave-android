package dev.octave.tv.settings

import org.junit.Assert.assertEquals
import org.junit.Test

// A TV names hundreds of languages where a computer running the tests names only the common ones, so the names are
// given here.
class MenuLanguagesTest {
    @Test
    fun onlyLanguagesWithATwoLetterCodeAreOffered() {
        val named = mapOf("ace" to "ace", "fra" to "fr", "yue" to "yue", "deu" to "de")
        assertEquals(setOf("fra", "deu"), menuLanguages(named) - "tgl")
    }

    @Test
    fun groupsAndRetiredCodesAreNotOffered() {
        val named = mapOf("hbs" to "sh", "fra" to "fr", "mol" to "mo", "bih" to "bh")
        assertEquals(setOf("fra"), menuLanguages(named) - "tgl")
    }

    // Android lists Filipino by three letters, and Tagalog's own two-letter code not at all.
    @Test
    fun tagalogIsOfferedWhereTheTvsListLacksIt() {
        assertEquals(setOf("fra", "tgl"), menuLanguages(mapOf("fra" to "fr", "fil" to "fil")))
    }
}
