package dev.octave.tv

import android.app.Application
import android.graphics.Bitmap
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.octave.catalog.Catalog
import dev.octave.catalog.ServerAnswer
import dev.octave.catalog.ServerCall
import dev.octave.tv.library.CatalogLibrary
import dev.octave.tv.pictures.Fetched
import dev.octave.tv.pictures.PictureSource
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.awaitCancellation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// Each test's posters have paths of their own: decoded pictures are kept between tests.
private fun posterPath(name: String) = "/api/stream/v1/pictures/$name/${name.padEnd(43, 'x')}"

private val QUIET_COAST = posterPath("quietcoast")

// The Quiet Coast's poster on its page, as the contract's example of a film's details names it.
private const val QUIET_COAST_PAGE =
    "/api/stream/v1/pictures/5eb97db7-0e14-4f7e-a883-38f7173f875f/poster/q8bVb0d2mJx4Lk1nT7pZcA3sR9yE6uWf0hG2jK5oN1M"
private val BUSY_QUIET_COAST = posterPath("busyquietcoast")

// Colours no screen draws, so finding one means the poster is shown.
private val QUIET_COAST_COLOUR = Color(0xFF12C04A)

private const val QUIET_COAST_FILM =
    """{"id":"5eb97db7-0e14-4f7e-a883-38f7173f875f","label":null,"name":"The Quiet Coast","poster":"%s","widePicture":null,"year":1961}"""

// A newer film with no pictures, which leads Home, so The Quiet Coast and The Harbour are its row's cards.
private const val LEAD_FILM =
    """{"id":"7c1f0e3a-2b4d-4e6f-8a9b-0c1d2e3f4a5b","label":null,"name":"The Lantern Keeper","poster":null,"widePicture":null,"year":2024}"""

// The Harbour has no poster unless one is given.
private const val HARBOUR_SHOW =
    """{"id":"0d8c3a52-7b1e-4a4c-9c2f-6f1b2a9d4e11","name":"The Harbour","poster":%s,"widePicture":null,"year":2012}"""

private val HANGING_HARBOUR = posterPath("hangingharbour")


// The server's lists with The Quiet Coast's poster at `poster`, after a newer film; its title pages as the contract's
// examples give them.
private fun serverWithPoster(poster: String, harbourPoster: String? = null) = ServerCall { path, query ->
    val film = QUIET_COAST_FILM.format(poster)
    val show = HARBOUR_SHOW.format(harbourPoster?.let { "\"$it\"" } ?: "null")
    when (path) {
        "/api/v1/films" -> ServerAnswer.Answer(200, """{"films":[$LEAD_FILM,$film],"next":null}""")
        "/api/v1/shows" -> ServerAnswer.Answer(200, """{"next":null,"shows":[$show]}""")
        else -> examples.get(path, query)
    }
}

// A picture of one colour, as a server would send it.
private fun pictureOf(colour: Color): ByteArray {
    val bitmap = Bitmap.createBitmap(200, 300, Bitmap.Config.ARGB_8888).apply { eraseColor(colour.toArgb()) }
    return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
}

// Every poster the server names is sent, in its own colour.
internal class PostersApp : Application(), LibraryOwner {
    override val library = CatalogLibrary(Catalog(serverWithPoster(QUIET_COAST))) { name ->
        if (name == QUIET_COAST || name == QUIET_COAST_PAGE) Fetched.Bytes(pictureOf(QUIET_COAST_COLOUR)) else Fetched.Missing
    }
}

// The server is too busy to send the poster until the test lets it.
internal class BusyPostersApp : Application(), LibraryOwner {
    @Volatile var sending = false

    private val posters = PictureSource { name ->
        if (name != BUSY_QUIET_COAST) return@PictureSource Fetched.Missing
        if (sending) Fetched.Bytes(pictureOf(QUIET_COAST_COLOUR)) else Fetched.Later
    }

    override val library = CatalogLibrary(Catalog(serverWithPoster(BUSY_QUIET_COAST)), posters = posters)
}

// What a viewer sees of the server's posters, on Home, in the lists and on a title's page.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = PostersApp::class)
class ServerPostersTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    // Recently added shows a title's poster on its card. A title with no poster is a type card, which a screen reader
    // is told.
    @Test
    fun homeShowsEachTitlesPoster() {
        compose.waitForFocus("Play")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.waitForFocus("The Lantern Keeper")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.waitForFocus("The Quiet Coast")
        compose.assertFocusedPictureShows(QUIET_COAST_COLOUR)
        assertFalse(compose.focusedName(), compose.focusedName().contains("no picture"))

        compose.press(KEYCODE_DPAD_RIGHT)
        compose.waitForFocus("The Harbour, no picture")
        assertEquals(0, compose.screen().count(compose.focusedArea(PICTURE), QUIET_COAST_COLOUR))
    }

    @Test
    fun theListsAndATitlesPageShowItsPoster() {
        compose.waitForFocus("Play")
        compose.openFilms()
        // Films opens on the newest film, which leads Home; The Quiet Coast is next.
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.waitForFocus("The Quiet Coast")
        compose.assertFocusedPictureShows(QUIET_COAST_COLOUR)

        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForPagePlay()
        compose.waitForIdle()
        val page = compose.onAllNodes(hasTestTag(PICTURE), useUnmergedTree = true).fetchSemanticsNodes().single()
        assertDrawn(compose.screen().count(page.boundsInRoot, QUIET_COAST_COLOUR), page.boundsInRoot)
    }
}

// While the server is too busy to send a poster the card keeps its place for it, never a type card, and the poster
// shows once the server sends it.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = BusyPostersApp::class)
class BusyPostersTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun aPosterTheServerIsTooBusyForShowsOnceItIsSent() {
        val app = compose.activity.application as BusyPostersApp
        compose.waitForFocus("Play")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.waitForFocus("The Lantern Keeper")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.waitForFocus("The Quiet Coast")
        // Half a minute of too busy: the card waits for its poster all the while.
        advanceSeconds(30)
        assertEquals(0, compose.screen().count(compose.focusedArea(PICTURE), QUIET_COAST_COLOUR))
        assertFalse(compose.focusedName(), compose.focusedName().contains("no picture"))

        app.sending = true
        // Asked again at most 16 seconds after the last.
        advanceSeconds(16)

        compose.assertFocusedPictureShows(QUIET_COAST_COLOUR)
    }

    private fun advanceSeconds(seconds: Int) = repeat(seconds) {
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
    }
}

// The Harbour's poster is asked for and never comes, the server holding the request open.
internal class HangingPosterApp : Application(), LibraryOwner {
    val fetching = AtomicInteger()
    val mostAtOnce = AtomicInteger()

    private val posters = PictureSource { name ->
        if (name == QUIET_COAST) return@PictureSource Fetched.Bytes(pictureOf(QUIET_COAST_COLOUR))
        if (name != HANGING_HARBOUR) return@PictureSource Fetched.Missing
        mostAtOnce.accumulateAndGet(fetching.incrementAndGet(), ::maxOf)
        try {
            awaitCancellation()
        } finally {
            fetching.decrementAndGet()
        }
    }

    override val library = CatalogLibrary(Catalog(serverWithPoster(QUIET_COAST, HANGING_HARBOUR)), posters = posters)
}

// A poster that never comes holds back none of the cards around it, and is never asked for twice at once.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = HangingPosterApp::class)
class HangingPosterTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun aPosterThatHangsHoldsBackNoCardAndIsAskedForOnce() {
        val app = compose.activity.application as HangingPosterApp
        compose.waitForFocus("Play")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.waitForFocus("The Lantern Keeper")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.waitForFocus("The Quiet Coast, 1961")

        compose.press(KEYCODE_DPAD_RIGHT)
        compose.waitForFocus("The Harbour")
        waitSeconds(2)

        compose.press(KEYCODE_DPAD_LEFT)
        compose.waitForFocus("The Quiet Coast, 1961")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.waitForFocus("The Harbour")
        waitSeconds(2)
        assertEquals(1, app.mostAtOnce.get())
    }

    private fun waitSeconds(seconds: Int) = repeat(seconds) {
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
    }
}

private const val PICTURE = "card-picture"

private fun AndroidComposeTestRule<*, *>.assertFocusedPictureShows(colour: Color) {
    waitForIdle()
    val area = focusedArea(PICTURE)
    assertDrawn(screen().count(area, colour), area)
}

// A poster is drawn whole, at least a third of its slot, even in a 16:9 one.
private fun assertDrawn(pixels: Int, area: Rect) {
    assertTrue("$pixels of the poster's pixels in $area", pixels > area.width * area.height / 3)
}
