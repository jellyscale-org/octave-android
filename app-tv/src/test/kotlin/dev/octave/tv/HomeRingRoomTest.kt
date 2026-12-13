package dev.octave.tv

import android.graphics.Bitmap
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.octave.tv.home.PICTURE_TAG
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.math.roundToInt

// A 4K Android TV: the same 960x540 dp as 1080p, at four pixels to the dp.
private const val TV_4K = "w960dp-h540dp-land-television-xxxhdpi-notouch-dpad"

// How far a drawn pixel may be from its color: the edges of a lifted ring fall between pixels.
private const val SHADE = 24

private const val ROW = "Continue watching"
private const val CARD = "Nine Winters North"

// A focused card's lifted ring stays clear of its row's heading, the heading's descenders included, on a 1080p TV
// and on a 4K one.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeRingRoomTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    @Config(sdk = [36], qualifiers = TV_1080P)
    fun theRingClearsTheRowHeadingAt1080p() = assertRingClearsTheHeading()

    @Test
    @Config(sdk = [36], qualifiers = TV_4K)
    fun theRingClearsTheRowHeadingAt4k() = assertRingClearsTheHeading()

    private fun assertRingClearsTheHeading() {
        // Focus on the lead's Resume: the row rests, and its heading is drawn whole.
        compose.assertFocused("Resume")
        val inkAbove = picture().top - headingInkFoot(compose.screen())

        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused(CARD)
        val ringAbove = picture().top - ringTop(compose.screen())

        assertTrue(
            "the ring reaches $ringAbove px above the picture, the heading's words end $inkAbove px above it",
            ringAbove < inkAbove,
        )
    }

    // Where the card's picture is laid out: the lift scales only the drawing.
    private fun picture(): Rect =
        compose.onAllNodes(hasTestTag(PICTURE_TAG) and hasAnyAncestor(hasContentDescription(CARD, substring = true)), useUnmergedTree = true)
            .fetchSemanticsNodes().first().boundsInRoot

    // The lowest line of pixels with the heading's words in it.
    private fun headingInkFoot(screen: Bitmap): Float {
        val heading = compose.onNode(hasText(ROW), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val top = heading.top.roundToInt()
        val foot = picture().top.roundToInt()
        return (top until foot).last { line ->
            screen.inkIn(Rect(heading.left, line.toFloat(), heading.right, line + 1f)) > 0
        }.toFloat()
    }

    // The highest line of the ring, down the middle of the picture.
    private fun ringTop(screen: Bitmap): Float {
        val shown = picture()
        val column = shown.center.x.roundToInt()
        val top = shown.top.roundToInt()
        val above = (top - (shown.height / 4).roundToInt())..top
        return above.first { screen.isShade(column, it, StandardColors.focusRing) }.toFloat()
    }

    private fun Bitmap.isShade(x: Int, y: Int, color: Color): Boolean {
        val pixel = getPixel(x, y)
        val wanted = color.toArgb()
        return listOf(16, 8, 0).all { shift -> abs((pixel shr shift and 0xFF) - (wanted shr shift and 0xFF)) <= SHADE }
    }
}
