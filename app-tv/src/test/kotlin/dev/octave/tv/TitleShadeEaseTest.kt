package dev.octave.tv

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// The title and the words under it need different shades. The one gives way to the other so slowly that no line shows
// across a bright picture.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = BrightAboveTheWordsApp::class)
class TitleShadeEaseTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = compose.activity.application as BrightAboveTheWordsApp

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    // Over white, down to an episode with a still, which scrolls the page.
    @Test
    fun noLineShowsUnderTheTitleOfAScrolledShow() {
        app.bright = Rect(0, 0, 1920, 1080)
        compose.openSaltmarshRadio()
        val shades = compose.settledShades()
        assertTrue("$shades", shades.words!! > shades.title!! + UNLIKE)
        listOf(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_DOWN).forEach(compose::press)

        val light = compose.screen().lightDown(LEFT_OF_THE_WORDS, 0 until tabsTop())

        assertTrue("$light", light.steepest() <= SOFT)
    }

    // White behind the title alone, further right than the line under it runs: the title needs the stronger shade, keeps
    // it down to its foot, and only then does it thin out.
    @Test
    fun aTitleThatNeedsMoreKeepsItToItsFootAndNoLineShowsUnderIt() {
        app.bright = Rect(400, 300, 920, WHITE_ENDS)
        compose.openShowCalled("Harbour Lights")
        val shades = compose.settledShades()
        assertTrue("$shades", shades.title!! > shades.words!! + UNLIKE)
        val title = compose.onNodeWithText("Harbour Lights").fetchSemanticsNode().boundsInRoot

        val light = compose.screen().lightDown(RIGHT_OF_THE_TITLE, title.top.toInt() until WHITE_ENDS)

        val behindTheTitle = light.take(title.height.toInt())
        assertEquals("$behindTheTitle", 1, behindTheTitle.distinct().size)
        assertTrue("$light", light.steepest() <= SOFT)
    }

    private fun tabsTop(): Int = compose.card("Season 2").fetchSemanticsNode().boundsInRoot.top.toInt()

    private fun Bitmap.lightDown(column: Int, lines: IntRange): List<Int> = lines.map { Color.red(getPixel(column, it)) }

    // The most it changes, of 255, within a few lines.
    private fun List<Int>.steepest(): Int = windowed(FEW_LINES) { abs(it.last() - it.first()) }.max()

    private companion object {
        const val LEFT_OF_THE_WORDS = 106
        const val RIGHT_OF_THE_TITLE = 890
        const val WHITE_ENDS = 470
        const val UNLIKE = 0.1f
        const val FEW_LINES = 24
        const val SOFT = 16
    }
}
