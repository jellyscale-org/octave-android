package dev.octave.tv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.provider.Settings
import android.view.KeyEvent
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.core.graphics.createBitmap
import androidx.test.core.app.ApplicationProvider
import dev.octave.tv.pictures.KeptColours
import dev.octave.tv.title.PageColor
import dev.octave.tv.title.ShownColor
import dev.octave.tv.ui.theme.TitleColour
import dev.octave.tv.ui.theme.colourOf
import dev.octave.tv.ui.theme.nameColour
import java.time.Duration
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

private const val HIGH_TEXT_CONTRAST = "high_text_contrast_enabled"
private const val NINE_WINTERS_POSTER = "p-nine-winters.webp"
private const val SALTMARSH_POSTER = "p-saltmarsh.webp"

// A second of frames: past the page showing after Select, and past a color's crossfade.
private const val FRAMES_WATCHED = 60

// How long to wait, in real time, for a color worked out off the main thread to come in.
private const val SETTLE_WAIT_SECONDS = 10L

// The app's own sample pictures are told apart from a server's by no server at all.
private const val APP_PICTURES = ""

// A title's page takes its title's color: its poster's, an episode's its show's, a title with no picture its name's;
// a color known already is there as the page opens.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = TV_1080P)
class TitleColorTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() {
        compose.openWithRemote(compose.activityRule.scenario)
        KeptColours.forgetAll()
    }

    @After
    fun forget() {
        KeptColours.forgetAll()
        setHighTextContrast(false)
        setAnimatorDurationScale(1f)
    }

    @Test
    fun aFilmsPageTakesItsPostersColor() {
        compose.openNineWintersNorth()

        val shown = settledColor()

        assertNotEquals(TitleColour.Neutral, shown)
        assertEquals(KeptColours.kept(APP_PICTURES, NINE_WINTERS_POSTER), shown)
    }

    // The cards on Films have drawn the poster, so its color is kept before the page asks.
    @Test
    fun aCardsDrawnPosterKeepsItsColorForThePage() {
        compose.onNineWintersNorthsCard()
        compose.waitUntil(timeoutMillis = 5_000) { KeptColours.kept(APP_PICTURES, NINE_WINTERS_POSTER) != null }
    }

    @Test
    fun aKeptColorIsThereAsThePageOpens() {
        val kept = runBlocking { KeptColours.keepFrom(APP_PICTURES, NINE_WINTERS_POSTER, solid(0xff2f6fd0.toInt())) }
        compose.onNineWintersNorthsCard()

        val first = colorInFirstFrameAfter(KEYCODE_DPAD_CENTER)

        assertEquals(ShownColor(kept, 1f), first)
    }

    // Not kept as the page opens: neutral, then the poster's color comes in once, over frames, and stays.
    @Test
    fun aColorThatArrivesAfterThePageOpensComesInOnce() {
        compose.onNineWintersNorthsCard()
        awaitKeptPosterColor()
        KeptColours.forgetAll()

        val shown = colorsInFramesUntilSettled(KEYCODE_DPAD_CENTER)

        val shares = shown.map { it.share }
        assertEquals(ShownColor(TitleColour.Neutral, 0f), shown.first())
        assertTrue("it came in at once: $shares", shares.any { it > 0f && it < 1f })
        assertEquals("it went back: $shares", shares, shares.sorted())
        assertEquals(ShownColor(checkNotNull(KeptColours.kept(APP_PICTURES, NINE_WINTERS_POSTER)), 1f), shown.last())
    }

    // With reduced motion a color that arrives after the page opens comes in at once, in one frame.
    @Test
    fun withReducedMotionAColorComesInAtOnce() {
        setAnimatorDurationScale(0f)
        compose.onNineWintersNorthsCard()
        awaitKeptPosterColor()
        KeptColours.forgetAll()

        val shares = colorsInFramesUntilSettled(KEYCODE_DPAD_CENTER).map { it.share }.distinct()

        assertEquals(listOf(0f, 1f), shares)
    }

    @Test
    fun aTitleWithNoPictureTakesItsNamesColor() {
        compose.openFilmCalled("Rust Valley Lullaby")
        compose.waitForIdle()

        assertEquals(ShownColor(nameColour("Rust Valley Lullaby"), 1f), shownColor())
    }

    // The episode's page opens inside its show's, and keeps the show's color.
    @Test
    fun anEpisodesPageTakesItsShowsColor() {
        compose.openSaltmarshRadio()
        val show = settledColor()
        assertEquals(KeptColours.kept(APP_PICTURES, SALTMARSH_POSTER), show)

        repeat(3) { compose.press(KEYCODE_DPAD_DOWN) }
        repeat(2) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.holdSelect()
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.onNode(hasText("Last Request")).assertIsDisplayed()

        assertEquals(ShownColor(show, 1f), shownColor())
    }

    @Test
    fun withMoreContrastAPageKeepsTheNeutralRow() {
        setHighTextContrast(true)
        compose.openNineWintersNorth()
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()

        assertEquals(ShownColor(TitleColour.Neutral, 1f), shownColor())
    }

    private fun shownColor(): ShownColor? = compose
        .onNode(SemanticsMatcher.keyIsDefined(PageColor), useUnmergedTree = true)
        .fetchSemanticsNode()
        .config
        .getOrNull(PageColor)

    // Waits for the poster's color to come in whole.
    private fun settledColor(): TitleColour {
        compose.waitUntil(timeoutMillis = 10_000) {
            compose.mainClock.advanceTimeBy(100)
            shownColor()?.share == 1f
        }
        return checkNotNull(shownColor()).color
    }

    // The color in the first frame the page shows after a press.
    private fun colorInFirstFrameAfter(key: Int): ShownColor? = colorsInFramesAfter(key).firstOrNull()

    // The card's poster color, worked out off the main thread: wait until that work is done, so forgetting it
    // afterwards leaves nothing in flight to keep it again before the page opens.
    private fun awaitKeptPosterColor() {
        compose.waitUntil(timeoutMillis = 5_000) { KeptColours.kept(APP_PICTURES, NINE_WINTERS_POSTER) != null }
    }

    // The color in each frame after a press until it settles whole, then in a full second of frames after, each with
    // the page's own color whole, with the clock stopped. The poster's color is worked out off the main thread, so
    // the wait for it to settle is a real-time deadline, not a frame count: frames here cost no real time, and
    // decoding can take longer than any count of them under load. A frame without the color, or one not whole,
    // starts the second again; failing to see it within the deadline fails the test.
    private fun colorsInFramesUntilSettled(key: Int): List<ShownColor> {
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread {
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
        }
        val deadline = System.nanoTime() + Duration.ofSeconds(SETTLE_WAIT_SECONDS).toNanos()
        val shown = mutableListOf<ShownColor>()
        var settledFrames = 0
        try {
            while (settledFrames <= FRAMES_WATCHED) {
                if (settledFrames == 0) {
                    assertTrue("never settled for a second: ${shown.map { it.share }}", System.nanoTime() < deadline)
                }
                ShadowLooper.idleMainLooper()
                compose.mainClock.advanceTimeByFrame()
                val color = pageColorIfShown()
                color?.let { shown += it }
                settledFrames = if (color?.share == 1f) settledFrames + 1 else 0
            }
        } finally {
            compose.mainClock.autoAdvance = true
        }
        return shown
    }

    // The color in each frame the page shows after a press, with the clock stopped, for a second of frames.
    private fun colorsInFramesAfter(key: Int): List<ShownColor> {
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread {
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
        }
        val shown = List(FRAMES_WATCHED) {
            ShadowLooper.idleMainLooper()
            compose.mainClock.advanceTimeByFrame()
            pageColorIfShown()
        }
        compose.mainClock.autoAdvance = true
        return shown.filterNotNull()
    }

    private fun pageColorIfShown(): ShownColor? = compose
        .onAllNodes(SemanticsMatcher.keyIsDefined(PageColor), useUnmergedTree = true)
        .fetchSemanticsNodes()
        .firstOrNull()
        ?.config
        ?.getOrNull(PageColor)

    // A poster of one color, other than the sample poster's.
    private fun solid(argb: Int): Bitmap {
        val picture = createBitmap(240, 360).apply { eraseColor(argb) }
        val real = ApplicationProvider.getApplicationContext<Context>().assets
            .open("sample-art/$NINE_WINTERS_POSTER").use { BitmapFactory.decodeStream(it) }
        assertNotNull(real)
        assertNotEquals("pick a color the sample poster doesn't have", colourOf(real), colourOf(picture))
        return picture
    }

    private fun AndroidComposeTestRule<*, MainActivity>.onNineWintersNorthsCard() {
        openFilms()
        repeat(2) { press(KEYCODE_DPAD_DOWN) }
        repeat(3) { press(KEYCODE_DPAD_RIGHT) }
        assertFocused("Nine Winters North")
    }

    private fun setAnimatorDurationScale(scale: Float) {
        compose.runOnUiThread {
            Settings.Global.putFloat(compose.activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, scale)
        }
        compose.waitForIdle()
    }

    private fun setHighTextContrast(enabled: Boolean) {
        val resolver = ApplicationProvider.getApplicationContext<Context>().contentResolver
        Settings.Secure.putInt(resolver, HIGH_TEXT_CONTRAST, if (enabled) 1 else 0)
        ShadowLooper.idleMainLooper()
    }
}
