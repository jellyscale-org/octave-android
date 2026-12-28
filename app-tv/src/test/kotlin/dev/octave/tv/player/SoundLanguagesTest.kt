package dev.octave.tv.player

import android.app.Application
import androidx.media3.common.Format
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// The server names a sound's language as the file does; the player's Format writes some of those another way.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class SoundLanguagesTest {
    private fun asThePlayerWrites(tag: String) = Format.Builder().setLanguage(tag).build().language.orEmpty()

    // The pairs of what the server says and what the file says that the comparison takes to differ.
    private fun differing(vararg pairs: Pair<String, String>) =
        pairs.filter { (server, file) -> differingLanguages(server, asThePlayerWrites(file)) }

    @Test
    fun oneLanguageNeverDiffersHoweverItIsWritten() {
        val same = arrayOf(
            "hrv" to "hrv", "srp" to "srp", "bos" to "bos", "nob" to "nob", "nno" to "nno", "ind" to "ind",
            "cmn" to "cmn", "yue" to "yue", "hak" to "hak", "nan" to "nan", "hsn" to "hsn", "arb" to "arb",
            "twi" to "twi", "fre" to "fra", "fra" to "fre", "eng" to "en", "por" to "pt-BR", "zho" to "cmn",
        )

        assertEquals(emptyList<Pair<String, String>>(), differing(*same))
    }

    @Test
    fun twoLanguagesDiffer() {
        val different = arrayOf("hrv" to "srp", "bos" to "hrv", "nob" to "nno", "cmn" to "yue", "cmn" to "hak", "eng" to "fra")

        assertEquals(different.toList(), differing(*different))
    }
}
