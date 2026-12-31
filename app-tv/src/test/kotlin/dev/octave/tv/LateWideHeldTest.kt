package dev.octave.tv

import android.provider.Settings
import android.view.KeyEvent
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// A viewer reading the open description while the page waits for its wide picture: the picture waits for the
// description to close, so that the words and the picture never move together.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = LateSampleApp::class)
class LateWideHeldTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = compose.activity.application as LateSampleApp

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun itComesOnceLessHasClosedTheDescription() {
        compose.openNineWintersNorth()

        assertComesOnlyAfterClosing(KEYCODE_DPAD_CENTER)
    }

    @Test
    fun itComesOnceBackHasClosedTheDescription() {
        compose.openNineWintersNorth()

        assertComesOnlyAfterClosing(KEYCODE_BACK)
    }

    @Test
    fun withReducedMotionItComesOnceTheDescriptionCloses() {
        compose.runOnUiThread {
            Settings.Global.putFloat(compose.activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        }
        compose.openNineWintersNorth()

        assertComesOnlyAfterClosing(KEYCODE_DPAD_CENTER)
    }

    // From Less, Down is the buttons, where the description stays open, and Down again the cast.
    @Test
    fun itComesOnceTheViewerGoesOnToTheCast() {
        compose.openNineWintersNorth()

        assertComesAfterGoingOn(stopsStillOpen = 1)
    }

    // From Less, Down is the buttons and then the season tabs, where it stays open, and Down again the episodes.
    @Test
    fun itComesOnceTheViewerGoesOnToTheEpisodes() {
        compose.openSaltmarshRadio()

        assertComesAfterGoingOn(stopsStillOpen = 2)
    }

    // The picture is in the app and held: it stays out and the open words stay put until `close` is pressed, stays out
    // while they move back, then comes without being asked for again.
    private fun assertComesOnlyAfterClosing(close: Int) {
        openTheDescription()
        val standing = compose.lightPastThePoster()
        val less = compose.focusedBounds()
        sendAndLetItDecode()
        val asked = app.asks.get()
        assertEquals(standing, compose.lightPastThePoster())
        assertEquals(less, compose.focusedBounds())

        compose.runOnUiThread {
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, close))
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, close))
        }
        val closing = compose.eachFrame { compose.focusedBounds() to compose.lightPastThePoster() }

        val rest = closing.last().first
        val together = closing.filter { (word, picture) -> word != rest && picture != standing }
        assertTrue("moved together: $together", together.isEmpty())
        assertTrue("never came: ${closing.map { it.second }}", closing.last().second != standing)
        assertEquals(asked, app.asks.get())
    }

    private fun assertComesAfterGoingOn(stopsStillOpen: Int) {
        openTheDescription()
        repeat(stopsStillOpen) { compose.press(KEYCODE_DPAD_DOWN) }
        val standing = compose.lightPastThePoster()
        sendAndLetItDecode()
        val asked = app.asks.get()
        assertEquals(standing, compose.lightPastThePoster())

        compose.mainClock.autoAdvance = true
        compose.press(KEYCODE_DPAD_DOWN)
        compose.mainClock.autoAdvance = false
        val seen = compose.eachFrame { compose.lightPastThePoster() }

        assertTrue("never came: $seen", seen.last() != standing)
        assertEquals(asked, app.asks.get())
    }

    private fun openTheDescription() {
        compose.letTheServerSayToWait()
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals(READ_LESS, compose.focusedName())
    }

    private fun sendAndLetItDecode() {
        compose.sendTheWidePicture(app)
        compose.eachFrame { compose.lightPastThePoster() }
    }
}
