package dev.octave.tv

import android.app.Application
import android.graphics.Bitmap
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.printToString
import dev.octave.catalog.Catalog
import dev.octave.catalog.ServerAnswer
import dev.octave.catalog.ServerCall
import dev.octave.tv.home.PICTURE_TAG as CARD_PICTURE_TAG
import dev.octave.tv.library.CatalogLibrary
import dev.octave.tv.pictures.Fetched
import dev.octave.tv.pictures.PictureSource
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.Before
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.round

private const val FILM_ID = "5eb97db7-0e14-4f7e-a883-38f7173f875f"
// A poster path of these tests' own: decoded posters are kept between tests, and another test draws the contract's
// example poster in another colour.
private const val POSTER = "/api/stream/v1/pictures/$FILM_ID/widepicturestestposterxxxxxxxxxxxxxxxxxxxxx"
private const val WIDE = "/api/stream/v1/pictures/$FILM_ID/wide/M1No5Kj2Gh0fWu6Ey9Rs3AcZp7Tn1kL4xJm2d0bVb8q"
private const val NOT_FOUND = """{"action":"reload","reason":"title-not-found","service":"jellyscale"}"""

// Colors no screen draws, so finding one means that picture is shown.
private val WIDE_COLOR = Color(0xFF12C04A)
private val POSTER_COLOR = Color(0xFF2F6FD0)

// Inside the stage's top right, away from the scrim at its foot and corner.
private val STAGE_AREA = Rect(1500f, 100f, 1800f, 300f)

private fun widePicture(link: String) = """{"link":"$link","width":1920,"height":1080,"lettering":false}"""

private fun film(wide: String) =
    """{"id":"$FILM_ID","label":null,"name":"The Quiet Coast","poster":"$POSTER","widePicture":$wide,"year":1961}"""

private fun filmDetails(wide: String) =
    """{"id":"$FILM_ID","kind":"film","label":null,"name":"The Quiet Coast","poster":"$POSTER",""" +
        """"widePicture":$wide,"ready":true,"versions":[],"year":1961}"""

private fun server(wide: String) = ServerCall { path, _ ->
    when (path) {
        "/api/v1/films" -> ServerAnswer.Answer(200, """{"films":[${film(wide)}],"next":null}""")
        "/api/v1/shows" -> ServerAnswer.Answer(200, """{"next":null,"shows":[]}""")
        CONTINUE_WATCHING -> ServerAnswer.Answer(200, NOTHING_TO_CONTINUE)
        "/api/v1/titles/$FILM_ID" -> ServerAnswer.Answer(200, filmDetails(wide))
        else -> ServerAnswer.Answer(404, NOT_FOUND)
    }
}

private fun pictureOf(color: Color, width: Int = 400, height: Int = 600): ByteArray {
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(color.toArgb()) }
    return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
}

private class WidePictures(private val servesWide: Boolean) : PictureSource {
    override suspend fun fetch(name: String): Fetched = when {
        name == WIDE && servesWide -> Fetched.Bytes(pictureOf(WIDE_COLOR, 1920, 1080))
        name == POSTER -> Fetched.Bytes(pictureOf(POSTER_COLOR))
        else -> Fetched.Missing
    }
}

// The server offers a wide picture, and the TV can fetch it.
internal class WidePictureApp : Application(), LibraryOwner {
    override val library = CatalogLibrary(
        Catalog(server(widePicture(WIDE))),
        posters = WidePictures(servesWide = true),
    )
}

// The server offers a wide picture, and fetching it fails: the title keeps its poster form.
internal class FailedWidePictureApp : Application(), LibraryOwner {
    override val library = CatalogLibrary(
        Catalog(server(widePicture(WIDE))),
        posters = WidePictures(servesWide = false),
    )
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = WidePictureApp::class)
class ServerWidePicturesTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    // A wide picture the server offers fills the film page's stage; the poster never stands in its place.
    @Test
    fun aServersWidePictureFillsThePage() {
        compose.waitForFocus("Play")
        compose.openFilms()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForPagePlay()
        compose.waitForColor(STAGE_AREA, WIDE_COLOR)
        assertEquals(0, compose.screen().count(STAGE_AREA, POSTER_COLOR))
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = FailedWidePictureApp::class)
class FailedWidePictureTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    // A wide picture that can't be fetched leaves the poster form: the poster whole at the stage's right.
    @Test
    fun aWidePictureThatFailsToLoadShowsThePosterForm() {
        compose.waitForFocus("Play")
        compose.openFilms()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForPagePlay()
        compose.waitForPicture(CARD_PICTURE_TAG, Rect(1255f, 54f, 1824f, 908f))
        compose.waitForColor(Rect(1255f, 54f, 1824f, 908f), POSTER_COLOR)
    }
}

private fun AndroidComposeTestRule<*, *>.pictureBounds(tag: String): Rect? = runCatching {
    onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().single().boundsInRoot
}.getOrNull()

private fun AndroidComposeTestRule<*, *>.waitForPicture(tag: String, wanted: Rect) {
    var seen: Rect? = null
    repeat(50) {
        seen = pictureBounds(tag)
        if (seen?.rounded() == wanted) return
        mainClock.advanceTimeBy(100)
        waitForIdle()
    }
    throw AssertionError("saw $seen\n" + onRoot(useUnmergedTree = true).printToString())
}

private fun AndroidComposeTestRule<*, *>.waitForColor(area: Rect, color: Color) {
    waitUntil(TIMEOUT) { runCatching { screen().count(area, color) > 0 }.getOrDefault(false) }
}

private fun Rect.rounded() = Rect(round(left), round(top), round(right), round(bottom))
