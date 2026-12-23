package dev.octave.tv.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// A TV names hundreds of languages where a computer running the tests names only the common ones, so the names are
// given here.
class MenuLanguagesTest {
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

    // Films are in these too, and the two-letter codes of a TV's list have none of them.
    @Test
    fun cantoneseFilipinoAndTagalogAreOffered() {
        val named = mapOf("fra" to "fr", "yue" to "yue", "fil" to "fil")
        assertEquals(setOf("fra", "yue", "fil", "tgl"), menuLanguages(named))
    }
}
