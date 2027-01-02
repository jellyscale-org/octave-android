package dev.octave.tv

import android.app.Application
import android.graphics.Bitmap
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.octave.catalog.Catalog
import dev.octave.catalog.ServerAnswer
import dev.octave.catalog.ServerCall
import dev.octave.tv.library.CatalogLibrary
import dev.octave.tv.pictures.Fetched
import dev.octave.tv.pictures.KeptColours
import dev.octave.tv.pictures.PictureSource
import dev.octave.tv.pictures.Pictures
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val FILM_ID = "5eb97db7-0e14-4f7e-a883-38f7173f875f"
private const val NEWER_ID = "7c1f0e3a-2b4d-4e6f-8a9b-0c1d2e3f4a5b"

// Paths of these tests' own: decoded pictures and their colors are kept between tests.
private const val POSTER = "/api/stream/v1/pictures/$FILM_ID/latewidepicturetestpostercxxxxxxxxxxxxxxxxx"
private const val WIDE = "/api/stream/v1/pictures/$FILM_ID/wide/latewidepicturetestwidexxxxxxxxxxxxxxxxxxxx"
private const val NOT_FOUND = """{"action":"reload","reason":"title-not-found","service":"jellyscale"}"""

// Colors no screen draws, so finding one means that picture is shown.
private val WIDE_COLOR = Color(0xFF12C04A)
private val POSTER_COLOR = Color(0xFF2F6FD0)

// Inside the stage's top right, away from the scrim at its foot and corner, and where a lone poster stands.
private val STAGE_AREA = Rect(1500f, 100f, 1800f, 300f)
private val POSTER_PLACE = Rect(1400f, 300f, 1700f, 700f)

private const val WIDE_PICTURE = """{"link":"$WIDE","width":1920,"height":1080,"lettering":false}"""

private const val FILM =
    """{"id":"$FILM_ID","label":null,"name":"The Quiet Coast","poster":"$POSTER","widePicture":$WIDE_PICTURE,"year":1961}"""

private const val FILM_DETAILS =
    """{"id":"$FILM_ID","kind":"film","label":null,"name":"The Quiet Coast","poster":"$POSTER",""" +
        """"widePicture":$WIDE_PICTURE,"ready":true,"versions":[],"year":1961}"""

// A newer film with no pictures, which leads Home, so only the older film's page asks for its wide picture.
private const val NEWER =
    """{"id":"$NEWER_ID","label":null,"name":"The Lantern Keeper","poster":null,"widePicture":null,"year":2024}"""

private const val NEWER_DETAILS =
    """{"id":"$NEWER_ID","kind":"film","label":null,"name":"The Lantern Keeper","poster":null,"widePicture":null,""" +
        """"ready":true,"versions":[],"year":2024}"""

private fun server(films: String, details: String = FILM_DETAILS) = ServerCall { path, _ ->
    when (path) {
        "/api/v1/films" -> ServerAnswer.Answer(200, """{"films":[$films],"next":null}""")
        "/api/v1/shows" -> ServerAnswer.Answer(200, """{"next":null,"shows":[]}""")
        CONTINUE_WATCHING -> ServerAnswer.Answer(200, NOTHING_TO_CONTINUE)
        "/api/v1/titles/$FILM_ID" -> ServerAnswer.Answer(200, details)
        "/api/v1/titles/$NEWER_ID" -> ServerAnswer.Answer(200, NEWER_DETAILS)
        else -> ServerAnswer.Answer(404, NOT_FOUND)
    }
}

internal fun solidPicture(color: Color, width: Int, height: Int): ByteArray {
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(color.toArgb()) }
    return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
}

private val widePictureBytes = Fetched.Bytes(solidPicture(WIDE_COLOR, 1920, 1080))

// Says to try again for the wide picture until a test gives another answer, and counts each time it is asked.
internal class LateWide : PictureSource {
    val asks = AtomicInteger()

    @Volatile var answer: (ask: Int) -> Fetched = { Fetched.Later }

    override suspend fun fetch(name: String): Fetched = when (name) {
        WIDE -> answer(asks.incrementAndGet())
        POSTER -> Fetched.Bytes(solidPicture(POSTER_COLOR, 400, 600))
        else -> Fetched.Missing
    }
}

internal class LateWidePageApp : Application(), LibraryOwner {
    val pictures = LateWide()
    override val library = CatalogLibrary(Catalog(server("$NEWER,$FILM")), posters = pictures)

    override fun onCreate() {
        super.onCreate()
        Pictures.forgetAll()
        KeptColours.forgetAll()
    }
}

internal class LateWideHomeApp : Application(), LibraryOwner {
    val pictures = LateWide()
    override val library = CatalogLibrary(Catalog(server(FILM)), posters = pictures)

    override fun onCreate() {
        super.onCreate()
        Pictures.forgetAll()
        KeptColours.forgetAll()
    }
}

// A title's page while the server is too busy to send its wide picture: the poster stands, and the wide picture takes
// its place on the open page once sent.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = LateWidePageApp::class)
class LateWidePicturePageTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val pictures get() = (compose.activity.application as LateWidePageApp).pictures

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun aWidePictureAskedToWaitArrivesOnTheOpenPage() {
        pictures.answer = { ask -> if (ask == 1) Fetched.Later else widePictureBytes }

        openThePageWithTheClockStopped()
        compose.mainClock.advanceTimeBy(500)

        // Asked again a second after it said to wait, and no sooner; the poster stands meanwhile.
        assertEquals(1, pictures.asks.get())
        compose.waitForColor(POSTER_PLACE, POSTER_COLOR)
        assertEquals(0, compose.screen().count(STAGE_AREA, WIDE_COLOR))
        val play = compose.focusedBounds()
        compose.mainClock.advanceTimeBy(600)
        assertEquals(2, pictures.asks.get())

        compose.mainClock.autoAdvance = true
        compose.waitForColor(STAGE_AREA, WIDE_COLOR)
        assertEquals(0, compose.screen().count(POSTER_PLACE, POSTER_COLOR))
        assertEquals(2, pictures.asks.get())
        assertEquals(play, compose.focusedBounds())
        compose.waitForFocus("Play")
    }

    @Test
    fun aWidePictureThatFailsIsAskedForOnce() {
        pictures.answer = { Fetched.Missing }

        openThePageWithTheClockStopped()
        compose.mainClock.advanceTimeBy(60_000)

        assertEquals(1, pictures.asks.get())
        compose.waitForColor(POSTER_PLACE, POSTER_COLOR)
    }

    @Test
    fun closingThePageStopsTheAsking() {
        openThePageWithTheClockStopped()
        compose.mainClock.advanceTimeBy(40_000)
        assertTrue("asked ${pictures.asks.get()} times", pictures.asks.get() >= 5)

        compose.mainClock.autoAdvance = true
        compose.press(KEYCODE_BACK)
        compose.waitForFocus("The Quiet Coast")
        // Move off The Quiet Coast so Home itself isn't asking for the same title's wide picture.
        compose.press(KEYCODE_DPAD_UP)
        compose.waitForFocus("Play")
        compose.mainClock.advanceTimeBy(1_000)
        val asked = pictures.asks.get()
        compose.mainClock.advanceTimeBy(60_000)

        assertEquals(asked, pictures.asks.get())
    }

    // Opens the film's page and stops the clock as soon as its wide picture has been asked for.
    private fun openThePageWithTheClockStopped() {
        compose.waitForFocus("Play")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.waitForFocus("The Quiet Coast")
        compose.mainClock.autoAdvance = false
        compose.press(KEYCODE_DPAD_CENTER)
        repeat(FRAMES_TO_OPEN) {
            if (pictures.asks.get() > 0 && compose.focusedNameOrNull() == "Play") return
            Thread.sleep(ANSWER_MOMENT)
            compose.mainClock.advanceTimeByFrame()
        }
        throw AssertionError("the page didn't open: asked ${pictures.asks.get()} times")
    }
}

// Home's lead stands as its poster while the server is too busy to send its wide picture.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = LateWideHomeApp::class)
class LateWidePictureHomeTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val pictures get() = (compose.activity.application as LateWideHomeApp).pictures

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun theLeadsWidePictureArrivesOnTheOpenHome() {
        waitForTheLeadWithoutItsWidePicture()
        val play = compose.focusedBounds()
        assertEquals(0, compose.screen().count(STAGE_AREA, WIDE_COLOR))

        pictures.answer = { widePictureBytes }
        // Asked again at most 16 seconds after the last.
        compose.mainClock.advanceTimeBy(16_100)

        compose.waitForColor(STAGE_AREA, WIDE_COLOR)
        assertEquals(play, compose.focusedBounds())
        compose.waitForFocus("Play")
    }

    @Test
    fun theLeadsLateWidePictureFadesIn() {
        waitForTheLeadWithoutItsWidePicture()
        val before = compose.lightPastThePoster()

        compose.mainClock.autoAdvance = false
        val asked = pictures.asks.get()
        pictures.answer = { widePictureBytes }
        repeat(FRAMES_TO_ASK_AGAIN_ON_HOME) { if (pictures.asks.get() == asked) compose.mainClock.advanceTimeByFrame() }
        // The shade for the picture is worked out off the main thread, in real time: read from where it starts to show.
        val first = mutableListOf<Int>()
        compose.waitUntil(TIMEOUT) {
            compose.mainClock.advanceTimeByFrame()
            compose.lightPastThePoster().also { first += it } != before
        }
        val picture = first + compose.eachFrame { compose.lightPastThePoster() }

        val between = picture.distinct().count { it != before && it != picture.last() }
        assertTrue("it cut from $before: $picture", between >= 5)
    }

    // The lead's color is worked out off the main thread, in real time, and Home sets when it asks for the wide picture
    // again only once it has that color. So the test waits for the color before it moves the clock on.
    private fun waitForTheLeadWithoutItsWidePicture() {
        compose.waitForFocus("Play")
        compose.waitUntil(TIMEOUT) { KeptColours.kept(pictures.server, POSTER) != null }
        compose.waitForIdle()
    }
}

private const val FRAMES_TO_OPEN = 300
private const val FRAMES_TO_ASK_AGAIN_ON_HOME = 1100
internal const val ANSWER_MOMENT = 5L

private fun AndroidComposeTestRule<*, *>.waitForColor(area: Rect, color: Color) =
    waitUntil(TIMEOUT) { runCatching { screen().count(area, color) > 0 }.getOrDefault(false) }
