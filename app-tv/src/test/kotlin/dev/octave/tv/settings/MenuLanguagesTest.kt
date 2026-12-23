package dev.octave.tv.settings

import org.junit.Assert.assertEquals
import org.junit.Test

// A TV names hundreds of languages where a computer running the tests names only the common ones, so the names are
// given here.
class MenuLanguagesTest {
    @Test
    fun onlyLanguagesWithATwoLetterCodeAreOffered() {
        val named = mapOf("ace" to "ace", "fra" to "fr", "yue" to "yue", "deu" to "de")
        assertEquals(listOf("fra", "deu"), menuLanguages(named))
    }

    @Test
    fun groupsAndRetiredCodesAreNotOffered() {
        assertEquals(listOf("fra"), menuLanguages(mapOf("hbs" to "sh", "fra" to "fr", "mol" to "mo", "bih" to "bh")))
    }
}
