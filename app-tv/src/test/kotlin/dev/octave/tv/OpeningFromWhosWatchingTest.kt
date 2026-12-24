package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import org.junit.After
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

private const val PLAY_PLACE = "Play, Loading"
private const val PLAY = "Play, 1 hour 35 minutes"
private const val FIRST_FILM = "The Quiet Coast, "

// Past the half second the other placeholders wait, and past any slide of the menu.
private const val WHILE = 45

// A profile chosen on Who's watching? opens Home as a fresh opening does, read frame by frame: the menu closed, and the
// ring on Play's place from the first frame until Play arrives there.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = AnswersWhenToldSignedInApp::class)
class OpeningFromWhosWatchingTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<AnswersWhenToldSignedInApp>()

    @Before
    fun open() {
        compose.openWithRemote(compose.activityRule.scenario)
        compose.waitForFocusedName("Maya")
        compose.mainClock.autoAdvance = false
    }

    @After
    fun answer() = app.answer()

    private fun press(key: Int, frames: Int = WHILE): List<ShownFrame> {
        compose.pressUndrawn(key)
        return compose.watch(frames)
    }

    // Select on the disc with focus, watched from Home's first frame, and its titles' arrival. Who's watching? has no
    // menu to be seen.
    private fun assertOpensHome() {
        val loading = press(KEYCODE_DPAD_CENTER).dropWhile { it.menuWidth == null }
        assertTrue("Home never opened", loading.isNotEmpty())
        assertTrue("${loading.last()}", loading.last().focus.orEmpty().startsWith(PLAY_PLACE))

        app.answer()
        val all = loading + compose.watch(WHILE)
        all.assertMenuStaysClosed()
        all.assertFocusNeverMoves()
        assertTrue("${all.last()}", all.last().focus.orEmpty().startsWith(PLAY))
    }

    @Test
    fun aProfileChosenAsOctaveOpensGoesStraightToHome() = assertOpensHome()

    // From another screen and an open menu: neither comes along.
    @Test
    fun aProfileSwitchedToFromFilmsGoesStraightToHome() {
        app.answer()
        press(KEYCODE_DPAD_CENTER)
        press(KEYCODE_DPAD_LEFT)
        press(KEYCODE_DPAD_DOWN, frames = 2)
        assertTrue(press(KEYCODE_DPAD_CENTER).last().focus.orEmpty().startsWith(FIRST_FILM))

        press(KEYCODE_DPAD_LEFT)
        repeat(3) { press(KEYCODE_DPAD_UP, frames = 2) }
        assertFalse(compose.watch(1).single().menuClosed)
        press(KEYCODE_DPAD_CENTER)
        press(KEYCODE_DPAD_RIGHT, frames = 2)
        assertEquals("Sam", compose.focusedName())

        app.holdAgain()
        assertOpensHome()
    }
}
