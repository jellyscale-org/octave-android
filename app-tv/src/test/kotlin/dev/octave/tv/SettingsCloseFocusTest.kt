package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// Settings closing over a grid hands focus to the account button without it falling on the grid first, so the grid
// keeps the card the viewer left: Right from the rail returns there, and Back then reaches the rail.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class SettingsCloseFocusTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    // Settings opened beside a grid and closed by choosing the grid again on the menu returns to the card left.
    @Test
    fun choosingTheGridUnderSettingsReturnsToTheCardLeft() {
        compose.openShows()
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_LEFT)
        compose.assertFocused(CARD_LEFT)
        compose.press(KEYCODE_DPAD_LEFT)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)

        compose.press(KEYCODE_BACK)
        assertEquals("Settings", compose.focusedName())
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForFocus(CARD_LEFT)
        compose.press(KEYCODE_BACK)
        assertEquals("Shows", compose.focusedName())
    }

    // Settings chosen on the menu beside a title's page takes the page's place, as any screen chosen there does;
    // choosing Films again returns to the card the page was opened from.
    @Test
    fun settingsBesideATitlesPageTakesThePagesPlace() {
        compose.openFilms()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForPagePlay()
        compose.press(KEYCODE_DPAD_LEFT)
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }
        assertEquals("Settings", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        compose.onNode(hasText("Settings") and isHeading()).assertIsDisplayed()
        compose.onNode(hasText(PAGE_TITLE)).assertDoesNotExist()

        compose.press(KEYCODE_DPAD_LEFT)
        repeat(2) { compose.press(KEYCODE_DPAD_UP) }
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForFocus(PAGE_TITLE)
    }

    // Over a grid, the sections lie where the grid's closed sort menu would hang below its pill: a tap on a section
    // reaches Settings, and Select opens its choices.
    @Test
    fun settingsOverAGridTakesItsOwnTaps() {
        compose.openShows()
        compose.press(KEYCODE_DPAD_LEFT)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }
        assertEquals("About, Octave 0.1.0", compose.focusedName())

        compose.onNode(isFocused()).performClick()
        assertEquals("Licenses", compose.focusedName())
    }

    private companion object {
        const val CARD_LEFT = "Atlas of Small Things"
        const val PAGE_TITLE = "Bumper Cars"
    }
}
