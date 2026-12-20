package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.junit4.v2.createComposeRule
import dev.octave.tv.ui.theme.OctaveTheme
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// The open side menu's names stay inside their rows, clear of their rings: whole at 200% text, and a name too long
// for its row shortened with an ellipsis, never cut through a letter by the row's edge.

// The row's end, which no name reaches, in canvas pixels.
private const val ROW_END = 12f

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, fontScale = 2f)
class RailLargeTextTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun everyNameEndsInsideItsRow() {
        compose.press(KEYCODE_DPAD_LEFT)
        compose.assertFocused("Home")
        compose.mainClock.advanceTimeBy(SETTLE)
        val screen = compose.screen()

        // Home has focus, lifted with its ring; the rows around it stand as they are.
        listOf("Search", "Films", "Shows", "Settings").forEach { name ->
            val row = compose.card(name).fetchSemanticsNode().boundsInRoot
            screen.assertWords(Rect(row.left + NAME_START, row.top, row.right, row.bottom))
            screen.assertNoWords(Rect(row.right - ROW_END, row.top, row.right, row.bottom))
        }
    }

    private companion object {
        // Longer than the menu takes to open.
        const val SETTLE = 500L

        // Past the icon and the gap before the name, in canvas pixels.
        const val NAME_START = 72f
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class RailLongNameTest {
    @get:Rule
    val compose = createComposeRule()

    // A name of capitals, each with an upright from top to foot: shortened, it ends in the ellipsis's dots, on the line
    // the letters stand on, before the row's end.
    @Test
    fun aLongNameEndsInAnEllipsis() {
        compose.setContent {
            OctaveTheme(higherContrast = false, reducedMotion = false) {
                Box(Modifier.fillMaxSize()) {
                    MenuButton(MenuRow.Films, LONG_NAME, top = 0, current = false, RailState(withAccount = false), { 1f }, {}) {}
                }
            }
        }

        val row = compose.onNode(hasContentDescription(LONG_NAME)).captureToImage().asAndroidBitmap()
        val middle = row.height / 2f
        row.assertWords(Rect(0f, 0f, row.width.toFloat(), middle))
        val end = row.width - ROW_END
        row.assertNoWords(Rect(end, 0f, row.width.toFloat(), row.height.toFloat()))
        row.assertNoWords(Rect(end - ELLIPSIS, 0f, end, middle))
        assertTrue("no ellipsis at the name's end", row.inkIn(Rect(end - ELLIPSIS, middle, end, row.height.toFloat())) > 0)
    }

    private companion object {
        val LONG_NAME = "H".repeat(40)

        // Narrower than the ellipsis, in canvas pixels.
        const val ELLIPSIS = 16f
    }
}
