package dev.octave.tv

import android.graphics.Bitmap
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.octave.tv.sample.SampleTitle
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.roundToInt

// Long enough for the lift and the page to come to rest.
private const val SETTLED = 1_000L

// The ground between a focused picture's lifted ring and the words under it, in canvas pixels, and how far either
// edge's softened pixels may move it.
private const val CLEAR_OF_THE_RING = 8f
private const val SOFTENED = 3f

// A caption belongs to its picture: on every screen of captioned pictures its words start close under it, just clear of
// the lifted ring the picture has while focused, however tall the picture is.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class CaptionRoomTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun onHome() {
        compose.press(KEYCODE_DPAD_DOWN)

        assertTheCaptionIsCloseAndClear()
    }

    // Home's pictures give way to bigger words, and the ring reaches less under a smaller picture.
    @Test
    @Config(fontScale = 1.29f)
    fun onHomeWithSmallerPictures() {
        compose.press(KEYCODE_DPAD_DOWN)

        assertTheCaptionIsCloseAndClear()
    }

    // Continue watching's cards are wide, and lift the least.
    @Test
    @Config(application = ContinueSampleApp::class)
    fun onContinueWatching() {
        compose.press(KEYCODE_DPAD_DOWN)

        assertTheCaptionIsCloseAndClear()
    }

    @Test
    fun onFilms() {
        compose.openFilms()

        assertTheCaptionIsCloseAndClear()
    }

    @Test
    fun onShows() {
        compose.openShows()

        assertTheCaptionIsCloseAndClear()
    }

    @Test
    fun onSearch() = assertSearchIsCloseAndClear()

    // The one screen that keeps its captions under its pictures at the largest text.
    @Test
    @Config(fontScale = 2f)
    fun onSearchAtTheLargestText() = assertSearchIsCloseAndClear()

    private fun assertSearchIsCloseAndClear() {
        val hum = SampleTitle.Film("Hum", 2019, minutes = null, id = "hum")
        compose.openSearch(SearchingLibrary { _, _ -> found(hum) })
        compose.type("hum")
        compose.waitForCard("Hum")
        compose.focusResults()

        assertTheCaptionIsCloseAndClear()
    }

    private fun assertTheCaptionIsCloseAndClear() {
        compose.mainClock.advanceTimeBy(SETTLED)
        val foot = compose.focusedArea("card-picture").bottom
        val screen = compose.screen()
        val words = screen.firstLineOfWords(compose.focusedArea("card-caption")) - foot
        val ring = screen.lastLineOfRing(compose.focusedArea("card-picture")) - foot

        val drawn = "the ring ends $ring px under the picture, the words start $words px under it"
        assertEquals(drawn, CLEAR_OF_THE_RING, words - ring, SOFTENED)
    }

    private fun Bitmap.firstLineOfWords(caption: Rect): Int =
        (caption.top.roundToInt() until caption.bottom.roundToInt()).first { line ->
            inkIn(Rect(caption.left, line.toFloat(), caption.right, line + 1f)) > 0
        }

    private fun Bitmap.lastLineOfRing(picture: Rect): Int {
        val foot = picture.bottom.roundToInt()
        val middle = picture.center.x.roundToInt()
        return (foot until height).last { line -> isRing(getPixel(middle, line)) }
    }
}
