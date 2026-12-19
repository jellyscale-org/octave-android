package dev.octave.tv

import android.app.Application
import android.graphics.Bitmap
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.hasText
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

// A poster path of these tests' own.
private const val WHITE_POSTER = "/api/stream/v1/pictures/$LEAD_ID/rowsscrimtestwhiteposterxxxxxxxxxxxxxxxxxxxx"

private const val POSTER_LEAD_FILM =
    """{"id":"$LEAD_ID","label":null,"name":"The White Room","poster":"$WHITE_POSTER","widePicture":null,"year":2024}"""

// The newest film's wide picture is white all over, the hardest picture for words and rings laid over it.
internal class WhiteLeadApp : Application(), LibraryOwner {
    override val library = whiteLibrary(LEAD_FILM)
}

// The newest film has only a poster, white all over.
internal class WhitePosterLeadApp : Application(), LibraryOwner {
    override val library = whiteLibrary(POSTER_LEAD_FILM)
}

private fun whiteLibrary(lead: String): CatalogLibrary {
    val server = ServerCall { path, _ ->
        when (path) {
            "/api/v1/films" -> ServerAnswer.Answer(200, """{"films":[$lead,$NEXT_FILM],"next":null}""")
            "/api/v1/shows" -> ServerAnswer.Answer(200, """{"next":null,"shows":[]}""")
            CONTINUE_WATCHING -> ServerAnswer.Answer(200, NOTHING_TO_CONTINUE)
            else -> ServerAnswer.Answer(404, NOT_FOUND)
        }
    }
    val pictures = PictureSource { name ->
        when (name) {
            WHITE_WIDE -> Fetched.Bytes(white(1920, 1080))
            WHITE_POSTER -> Fetched.Bytes(white(580, 870))
            else -> Fetched.Missing
        }
    }
    return CatalogLibrary(Catalog(server), posters = pictures)
}

private fun white(width: Int, height: Int): ByteArray {
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.White.toArgb()) }
    return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
}

// Home's rows lie over the lead's picture: under them it is held to the fixed scrim, so a focused card's ring keeps
// 3:1 even over a white picture, and the row's heading 4.5:1, while the picture beside the lead's words still shows.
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

    // The picture beside the lead's words, above the rows' fade, is the picture itself, not the ground.
    @Test
    fun thePictureBesideTheLeadsWordsStillShows() {
        compose.waitForLead("The White Room")
        compose.waitUntil(TIMEOUT) { luminance(pixel(PICTURE_SHOWN.first, PICTURE_SHOWN.second)) > BRIGHT }

        val beside = luminance(pixel(BESIDE_THE_WORDS.first, BESIDE_THE_WORDS.second))
        assertTrue("beside the lead's words the picture's luminance is $beside", beside > SHOWS)
    }

    // The row's heading lies where the scrim fades in: there, with the scrim under the lead's words, it keeps 4.5:1
    // where the picture behind it is lightest, at its top right.
    @Test
    fun theRowsHeadingKeepsItsContrastOverAWhitePicture() {
        compose.waitForLead("The White Room")
        compose.waitUntil(TIMEOUT) { luminance(pixel(PICTURE_SHOWN.first, PICTURE_SHOWN.second)) > BRIGHT }

        val heading = compose.onNode(hasText("Recently added")).fetchSemanticsNode().boundsInRoot
        val behind = pixel(heading.right.toInt() + 1, heading.top.toInt())
        val ratio = contrast(Rgb.of(StandardColors.textSecondary), behind)
        assertTrue("the heading's contrast over the picture is $ratio", ratio >= WORDS_RATIO)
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

        // Right of the lead's words, level with its buttons.
        val BESIDE_THE_WORDS = 1500 to 450
        const val BRIGHT = 0.5

        // A quarter of a white picture's light: the scrims' edges reach here, the ground (about 0.01) does not.
        const val SHOWS = 0.25
        const val RING_RATIO = 3.0
        const val WORDS_RATIO = 4.5
    }
}

// A lead with only a poster stays whole over the rows' scrim: no words lie on it, so nothing darkens it.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = WhitePosterLeadApp::class)
class HomePosterLeadScrimTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun aPosterLeadIsNotDarkenedNearItsFoot() {
        compose.waitForLead("The White Room")
        compose.waitUntil(TIMEOUT) { luminance(pixel(POSTER_TOP.first, POSTER_TOP.second)) > WHITE }

        val foot = luminance(pixel(POSTER_FOOT.first, POSTER_FOOT.second))
        assertTrue("the poster's luminance near its foot is $foot", foot > WHITE)
    }

    private fun pixel(x: Int, y: Int): Rgb = Rgb.ofPixel(compose.screen().getPixel(x, y))

    private companion object {
        // The poster stands against the trailing safe edge, from y 54 to 489: inside it near its top and its foot.
        val POSTER_TOP = 1680 to 80
        val POSTER_FOOT = 1680 to 480
        const val WHITE = 0.95
    }
}
