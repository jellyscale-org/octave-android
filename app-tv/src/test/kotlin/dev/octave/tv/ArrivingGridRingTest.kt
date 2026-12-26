package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val FIRST_FILM = "The Quiet Coast, "

// Past the half second the other placeholders wait, and past any slide of the menu.
private const val WHILE = 45

// Past the answer's landing.
private const val ARRIVING = 20

// Past the frames in which what arrives draws the ring before focus shows there.
private const val LEAVING = 4

// A viewer quick enough to leave the first card in the frame it arrives in takes the ring along: only one is drawn.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = AnswersWhenToldApp::class)
class ArrivingGridRingTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<AnswersWhenToldApp>()

    @After
    fun answer() = app.answer()

    @Test
    fun theRingLeavesTheFirstCardWithTheViewer() {
        openFilmsStillLoading()
        app.answer()
        app.awaitFilms()
        val card = firstCardAsItArrives()

        compose.pressUndrawn(KEYCODE_DPAD_UP)
        repeat(LEAVING) { frame ->
            val shown = compose.watch(1).single()
            assertTrue("focus is still on the card on frame $frame", !shown.focus.orEmpty().startsWith(FIRST_FILM))
            assertNull("the card's ring on frame $frame, with focus on ${shown.focus}", compose.drawnRing(card.at!!))
        }
        assertTrue("the sort pill has no ring", compose.drawnRing() != null)
    }

    private fun openFilmsStillLoading() {
        compose.openWithRemote(compose.activityRule.scenario)
        compose.mainClock.autoAdvance = false
        compose.activityRule.scenario.recreate()
        compose.watch(WHILE)
        listOf(KEYCODE_DPAD_LEFT, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_CENTER).forEach { key ->
            compose.pressUndrawn(key)
            compose.watch(WHILE)
        }
    }

    // The first frame in which the first film has focus.
    private fun firstCardAsItArrives(): ShownFrame {
        repeat(ARRIVING) {
            val shown = compose.watch(1).single()
            if (shown.focus.orEmpty().startsWith(FIRST_FILM)) return shown
        }
        throw AssertionError("the first film never arrived")
    }
}
