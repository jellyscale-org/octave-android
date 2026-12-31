package dev.octave.tv

import dev.octave.contract.Track
import dev.octave.tv.player.showsOriginal
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OriginalAudioLabelTest {
    private fun track(
        id: String,
        language: String? = "eng",
        original: Boolean? = null,
        default: Boolean = false,
        commentary: Boolean = false,
        audioDescription: Boolean = false,
        hearingImpaired: Boolean = false,
    ) = Track(
        audioDescription = audioDescription,
        beside = false,
        channels = 6,
        codec = "ac3",
        commentary = commentary,
        default = default,
        forced = false,
        hearingImpaired = hearingImpaired,
        id = id,
        image = false,
        kind = "audio",
        language = language,
        original = original,
        text = false,
        title = null,
    )

    @Test
    fun showsOriginalOnlyWhenServerSaysSoAndAnotherOrdinaryLanguageExists() {
        val en = track("en", "eng", original = true)
        val fr = track("fr", "fra")
        assertTrue(showsOriginal(en, listOf(en, fr)))

        val defaultDub = track("fr-dub", "fra", original = null, default = true)
        val falseOriginal = track("fr-false", "fra", original = false, default = true)
        assertFalse(showsOriginal(defaultDub, listOf(en, defaultDub)))
        assertFalse(showsOriginal(falseOriginal, listOf(en, falseOriginal)))
    }

    @Test
    fun hidesOriginalWhenOnlyOneLanguageOrOnlyRegionalVariantsExist() {
        val enUs = track("en-us", "en-US", original = true)
        val enGb = track("en-gb", "en-GB")
        val frComm = track("fr-comm", "fra", commentary = true)
        val frAd = track("fr-ad", "fra", audioDescription = true)
        val frHi = track("fr-hi", "fra", hearingImpaired = true)
        val und = track("und", "und")

        assertFalse(showsOriginal(enUs, listOf(enUs)))
        assertFalse(showsOriginal(enUs, listOf(enUs, enGb, frComm, frAd, frHi, und)))
    }

    @Test
    fun hidesOriginalOnSpecialPurposeTracksAndShowsOnBothOriginalOrdinaryTracks() {
        val fr = track("fr", "fra")
        val en1 = track("en-1", "eng", original = true)
        val en2 = track("en-2", "eng", original = true)
        assertTrue(showsOriginal(en1, listOf(en1, en2, fr)))
        assertTrue(showsOriginal(en2, listOf(en1, en2, fr)))

        assertFalse(showsOriginal(track("c", "eng", original = true, commentary = true), listOf(en1, fr)))
        assertFalse(showsOriginal(track("ad", "eng", original = true, audioDescription = true), listOf(en1, fr)))
        assertFalse(showsOriginal(track("hi", "eng", original = true, hearingImpaired = true), listOf(en1, fr)))
    }
}
