package dev.octave.tv

import android.app.Application
import android.graphics.Bitmap
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.octave.catalog.Catalog
import dev.octave.catalog.ServerAnswer
import dev.octave.catalog.ServerCall
import dev.octave.tv.library.CatalogLibrary
import dev.octave.tv.pictures.Fetched
import dev.octave.tv.pictures.PictureSource
import dev.octave.tv.title.stage.Rgb
import dev.octave.tv.title.stage.luminance
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val LEAD_ID = "3f2a1b0c-9d8e-4f7a-8b6c-5d4e3f2a1b0c"

// A wide picture path of these tests' own: decoded pictures are kept between tests.
private const val WHITE_WIDE = "/api/stream/v1/pictures/$LEAD_ID/wide/rowsscrimtestwhitewidexxxxxxxxxxxxxxxxxxxxxx"

private const val LEAD_FILM =
    """{"id":"$LEAD_ID","label":null,"name":"The White Room","poster":null,""" +
        """"widePicture":{"link":"$WHITE_WIDE","width":1920,"height":1080,"lettering":false},"year":2024}"""
private const val NEXT_FILM =
    """{"id":"7c1f0e3a-2b4d-4e6f-8a9b-0c1d2e3f4a5b","label":null,"name":"Next","poster":null,"widePicture":null,"year":2023}"""
private const val NOT_FOUND = """{"action":"reload","reason":"title-not-found","service":"jellyscale"}"""

// The newest film's wide picture is white all over, the hardest picture for words and rings laid over it.
internal class WhiteLeadApp : Application(), LibraryOwner {
    private val server = ServerCall { path, _ ->
        when (path) {
            "/api/v1/films" -> ServerAnswer.Answer(200, """{"films":[$LEAD_FILM,$NEXT_FILM],"next":null}""")
            "/api/v1/shows" -> ServerAnswer.Answer(200, """{"next":null,"shows":[]}""")
            else -> ServerAnswer.Answer(404, NOT_FOUND)
        }
    }

    private val pictures = PictureSource { name -> if (name == WHITE_WIDE) Fetched.Bytes(white()) else Fetched.Missing }

    override val library = CatalogLibrary(Catalog(server), posters = pictures)
}

private fun white(): ByteArray {
    val bitmap = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.White.toArgb()) }
    return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
}

// Home's rows lie over the lead's picture: under them it is held to the fixed scrim, so a focused card's ring keeps
// 3:1 even over a white picture, while the picture above the rows, clear of the lead's words, still shows.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = WhiteLeadApp::class)
class HomeRowsScrimTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun aRingInTheRowsKeepsItsContrastOverAWhitePicture() {
        compose.waitForLead("The White Room")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.waitForFocus("Next")
        // The picture has come once the top right, clear of every word, shows it.
        compose.waitUntil(TIMEOUT) { luminance(pixel(PICTURE_SHOWN.first, PICTURE_SHOWN.second)) > BRIGHT }

        val ring = Rgb.of(StandardColors.focusRing)
        val behindTheRow = pixel(ROW_BAND.first, ROW_BAND.second)
        val ratio = contrast(ring, behindTheRow)
        assertTrue("the ring's contrast over the rows' band is $ratio", ratio >= RING_RATIO)
    }

    private fun pixel(x: Int, y: Int): Rgb = Rgb.ofPixel(compose.screen().getPixel(x, y))

    private fun contrast(first: Rgb, second: Rgb): Double {
        val (lighter, darker) = listOf(luminance(first), luminance(second)).sortedDescending()
        return (lighter + 0.05) / (darker + 0.05)
    }

    private companion object {
        // In the top right, clear of the lead's words and of the rows.
        val PICTURE_SHOWN = 1700 to 120

        // In the rows' band, right of their two cards, where a ring would lie over the picture.
        val ROW_BAND = 1700 to 750
        const val BRIGHT = 0.5
        const val RING_RATIO = 3.0
    }
}
