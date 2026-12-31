package dev.octave.tv

import android.app.Application
import android.content.res.AssetManager
import android.provider.Settings
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import dev.octave.tv.library.Library
import dev.octave.tv.library.SampleLibrary
import dev.octave.tv.pictures.AssetPictures
import dev.octave.tv.pictures.Fetched
import dev.octave.tv.pictures.PictureSource
import dev.octave.tv.pictures.Pictures
import dev.octave.tv.title.stage.SAFE_STRENGTH
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.delay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val ANSWER_LATENCY = 10_000L
private const val FRAMES_TO_ASK_AGAIN = 2000
private const val FRAMES_TO_ARRIVE = 90

// The fade's 320 ms and most of the 250 ms dwell after it, in frames: the shade eases only past these.
private const val FADE_AND_DWELL_FRAMES = 32

// The sample, its wide pictures to be asked for again until the test sends them, white unless the test says otherwise.
internal class LateSampleApp : Application(), LibraryOwner {
    @Volatile var sending = false
    @Volatile var sent = false
    @Volatile var color = Color.White
    val asks = AtomicInteger()

    override fun onCreate() {
        super.onCreate()
        Pictures.forgetAll()
    }

    override val library: Library = object : Library by SampleLibrary {
        override fun pictures(assets: AssetManager): PictureSource = object : PictureSource {
            private val art = AssetPictures(assets)

            override val server = "late-sample"

            override suspend fun fetch(name: String): Fetched {
                if (!name.startsWith("b-")) return art.fetch(name)
                asks.incrementAndGet()
                // A server takes a moment to answer, long enough for the page to be drawn while it loads.
                delay(ANSWER_LATENCY)
                if (!sending) return Fetched.Later
                sent = true
                return Fetched.Bytes(solidPicture(color, 1920, 1080))
            }
        }
    }
}

// Draws the page while its wide picture loads, as a TV does, then lets the server say to wait.
internal fun AndroidComposeTestRule<*, *>.letTheServerSayToWait() {
    onRoot().captureToImage()
    mainClock.advanceTimeBy(ANSWER_LATENCY + 100)
    waitForIdle()
}

// Stops the clock and runs it on until the server has sent the wide picture.
internal fun AndroidComposeTestRule<*, *>.sendTheWidePicture(app: LateSampleApp) {
    mainClock.autoAdvance = false
    app.sending = true
    repeat(FRAMES_TO_ASK_AGAIN) { if (!app.sent) mainClock.advanceTimeByFrame() }
    assertTrue("never asked again", app.sent)
}

// What is read in each of the next frames. The picture is decoded off the main thread, in real time.
internal fun <Seen> AndroidComposeTestRule<*, *>.eachFrame(count: Int = FRAMES_TO_ARRIVE, read: () -> Seen): List<Seen> =
    List(count) {
        Thread.sleep(ANSWER_MOMENT)
        mainClock.advanceTimeByFrame()
        read()
    }

// How light a place on the screen is, of 255. Reading it draws the frame.
internal fun AndroidComposeTestRule<*, *>.light(x: Int, y: Int): Int {
    val pixel = onRoot().captureToImage().asAndroidBitmap().getPixel(x, y)
    return (android.graphics.Color.red(pixel) + android.graphics.Color.green(pixel) + android.graphics.Color.blue(pixel)) / 3
}

// The top of the stage past the words and a lone poster, where the picture shows brightest.
internal fun AndroidComposeTestRule<*, *>.lightPastThePoster() = light(1870, 130)

// Beside the words, under their shade.
private fun AndroidComposeTestRule<*, *>.lightByTheWords() = light(104, 750)

// A title's page whose wide picture comes with the poster already standing.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = LateSampleApp::class)
class LateWideArrivalTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = compose.activity.application as LateSampleApp

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun itFadesInAtRestWithTheWordsShadedInEveryFrame() {
        openAPageLeftWaiting()
        val play = compose.focusedBounds()
        val before = compose.lightPastThePoster()

        compose.sendTheWidePicture(app)
        val seen = compose.eachFrame { compose.lightPastThePoster() to compose.lightByTheWords() }

        val picture = seen.map { it.first }
        val between = picture.distinct().count { it > before && it < picture.last() }
        assertTrue("it cut: $picture", between >= 5)
        val words = seen.map { it.second }
        assertTrue("brighter than it settles at, ${words.last()}: $words", words.max() <= words.last() + 1)
        assertEquals(play, compose.focusedBounds())
    }

    @Test
    fun theShadeIsAlreadyFinalFromTheFirstFrameThePictureShows() {
        app.color = Color.Black
        openAPageLeftWaiting()
        val before = compose.lightPastThePoster()

        compose.sendTheWidePicture(app)
        val seen = compose.eachFrame { compose.lightPastThePoster() to compose.shades().words }

        val firstPictureFrame = seen.firstOrNull { it.first != before }
        assertTrue("expected the wide picture to arrive: $seen", firstPictureFrame != null)
        assertTrue(
            "shade must already be computed on the first frame the picture shows: $firstPictureFrame",
            (firstPictureFrame!!.second ?: SAFE_STRENGTH) < SAFE_STRENGTH,
        )
        compose.mainClock.autoAdvance = true
        assertTrue(compose.settledShades().words!! < SAFE_STRENGTH)
    }

    @Test
    fun withReducedMotionItChangesAtOnce() {
        compose.runOnUiThread {
            Settings.Global.putFloat(compose.activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        }
        openAPageLeftWaiting()

        compose.sendTheWidePicture(app)
        val picture = compose.eachFrame { compose.lightPastThePoster() }

        assertEquals("$picture", 2, picture.distinct().size)
    }

    @Test
    fun aPictureThatComesAsThePageClosesLeavesFocusOnTheCardThatOpenedIt() {
        openAPageLeftWaiting()

        compose.sendTheWidePicture(app)
        compose.eachFrame(count = 3) { compose.lightPastThePoster() }
        compose.mainClock.autoAdvance = true
        compose.press(KEYCODE_BACK)

        compose.assertFocused("Nine Winters North")
    }

    @Test
    fun itIsShadedFromItsFirstFrameUnderTheCast() {
        openAPageLeftWaiting()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.waitForIdle()
        val ground = compose.lightPastThePoster()

        compose.sendTheWidePicture(app)
        val picture = compose.eachFrame { compose.lightPastThePoster() }

        assertTrue("the picture never showed: $picture", picture.last() != ground)
        assertTrue("brighter than it settles at, ${picture.last()}: $picture", picture.max() <= picture.last() + 1)
    }

    private fun openAPageLeftWaiting() {
        compose.openNineWintersNorth()
        compose.letTheServerSayToWait()
    }
}
