package dev.octave.tv

import android.graphics.Bitmap
import dev.octave.design.OctaveTokensTvDark
import dev.octave.design.TvDarkTokens
import dev.octave.tv.pictures.Fetched
import dev.octave.tv.pictures.KeptColours
import dev.octave.tv.pictures.PictureSource
import dev.octave.tv.ui.theme.TitleColour
import dev.octave.tv.ui.theme.ambientColour
import dev.octave.tv.ui.theme.ambientRow
import dev.octave.tv.ui.theme.tokenColor
import dev.octave.tv.ui.theme.decodeColour
import dev.octave.tv.ui.theme.nameColour
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// A title's colour, worked out from its poster as every client does: the shared cases hold here.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class AmbientHueTest {
    private val cases = JSONObject(File("../spec/cases/ambient-hue.json").readText())

    @Test
    fun eachSharedPictureGivesItsColour() {
        val pictures = cases.getJSONArray("pictures")
        (0 until pictures.length()).map(pictures::getJSONObject).forEach { picture ->
            val hex = picture.getJSONArray("pixels")
            val pixels = IntArray(hex.length()) { index -> argb(hex.getString(index)) }

            assertEquals(picture.getString("name"), expected(picture.getString("expected")), ambientColour(pixels))
        }
    }

    @Test
    fun aTitleWithNoPictureTakesItsNamesColour() {
        val names = cases.getJSONArray("names")
        (0 until names.length()).map(names::getJSONObject).forEach { name ->
            assertEquals(name.getString("name"), TitleColour.Hue(name.getInt("expected")), nameColour(name.getString("name")))
        }
    }

    // A full-size poster is read at 24 by 36 whatever its size and shape.
    @Test
    fun aPostersBytesGiveItsColour() {
        assertEquals(TitleColour.Hue(oneColourBin()), decodeColour(png(1000, 1500, oneColour())))
        assertEquals(TitleColour.Neutral, decodeColour(png(2000, 300, 0xff2a2a2a.toInt())))
    }

    @Test
    fun whatIsNotAPictureHasNoColour() {
        assertNull(decodeColour("<html>not a picture</html>".toByteArray()))
    }

    @Test
    fun aPostersColourIsWorkedOutOnce() = runBlocking {
        val asked = AtomicInteger()
        val source = PictureSource { asked.incrementAndGet(); Fetched.Bytes(png(240, 360, oneColour())) }

        val first = KeptColours.load("https://one.example", "once.webp", source)
        val again = KeptColours.load("https://one.example", "once.webp", source)

        assertEquals(TitleColour.Hue(oneColourBin()), first)
        assertEquals(first, again)
        assertEquals(1, asked.get())
    }

    @Test
    fun anotherServersPosterOfTheSameNameIsItsOwn() = runBlocking {
        KeptColours.load("https://one.example", "same.webp") { Fetched.Bytes(png(240, 360, oneColour())) }

        val other = KeptColours.load("https://two.example", "same.webp") { Fetched.Bytes(png(240, 360, 0xff2a2a2a.toInt())) }

        assertEquals(TitleColour.Neutral, other)
    }

    // A poster the server can't send now is asked for again next time, never kept as no colour.
    @Test
    fun aPosterNotYetSentIsAskedAgain() = runBlocking {
        val asked = AtomicInteger()
        val source = PictureSource { if (asked.incrementAndGet() == 1) Fetched.Later else Fetched.Bytes(png(240, 360, oneColour())) }

        assertNull(KeptColours.load("https://one.example", "later.webp", source))
        assertEquals(TitleColour.Hue(oneColourBin()), KeptColours.load("https://one.example", "later.webp", source))
    }

    @Test
    fun aCardsDecodedPosterIsKeptWithoutFetching() = runBlocking {
        val drawn = Bitmap.createBitmap(216, 324, Bitmap.Config.ARGB_8888).apply { eraseColor(oneColour()) }

        KeptColours.keepFrom("https://one.example", "drawn.webp", drawn)
        val loaded = KeptColours.load("https://one.example", "drawn.webp") { error("fetched again") }

        assertEquals(TitleColour.Hue(oneColourBin()), loaded)
    }

    // Each colour picks its own ambient row: every bin and neutral, every tone, by the tokens' names.
    @Test
    fun eachColourTakesItsOwnAmbientRow() {
        val tokens = OctaveTokensTvDark
        val colours = (0 until 24).map { TitleColour.Hue(it) to "$it" } + (TitleColour.Neutral to "Neutral")
        colours.forEach { (colour, rowName) ->
            val row = ambientRow(tokens, colour)
            val tones = mapOf(
                "Ground" to row.ground, "Wash" to row.wash, "Control" to row.control,
                "Raised" to row.raised, "Scrim" to row.scrim, "Stage" to row.stage, "Band" to row.band,
            )
            tones.forEach { (role, tone) ->
                val token = "refColorAmbient$rowName$role"
                assertEquals(token, tokenColor(tokenText(tokens, token), tokenAlpha(tokens, "${token}Alpha")), tone)
            }
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun thereIsNoBinPast23() {
        TitleColour.Hue(24)
    }

    private fun tokenText(tokens: TvDarkTokens, name: String) =
        TvDarkTokens::class.java.getMethod("get${name.replaceFirstChar(Char::uppercase)}").invoke(tokens) as String

    private fun tokenAlpha(tokens: TvDarkTokens, name: String): Double {
        val getter = TvDarkTokens::class.java.methods.firstOrNull { it.name == "get${name.replaceFirstChar(Char::uppercase)}" }
        return getter?.invoke(tokens) as? Double ?: 1.0
    }

    private fun expected(value: String): TitleColour =
        if (value == "neutral") TitleColour.Neutral else TitleColour.Hue(value.toInt())

    private fun oneColourCase() = (0 until cases.getJSONArray("pictures").length())
        .map(cases.getJSONArray("pictures")::getJSONObject)
        .first { it.getString("name") == "one colour throughout" }

    private fun oneColour() = argb(oneColourCase().getJSONArray("pixels").getString(0))

    private fun oneColourBin() = oneColourCase().getString("expected").toInt()
}

private fun argb(hex: String): Int = (0xff000000 or hex.removePrefix("#").toLong(16)).toInt()

private fun png(width: Int, height: Int, colour: Int): ByteArray {
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(colour) }
    return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
}
