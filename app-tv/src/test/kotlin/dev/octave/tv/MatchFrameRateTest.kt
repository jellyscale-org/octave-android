package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.octave.tv.player.Players
import dev.octave.tv.settings.KeptSettings
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val MATCH_FRAME_RATE = "Match frame rate"
private const val WHAT_IT_DOES = "Switches the TV to the frame rate of what you play, for smoother motion. The screen may " +
    "go dark, and playback starts a few seconds later. Turn this off to start sooner, with less smooth motion."

// Before Android 12 the TV changes its display mode for a film unless the viewer turns Match frame rate off in
// Playback; from Android 12 the system's own setting decides, and Playback does not offer it.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [30], qualifiers = TV_1080P)
class MatchFrameRateTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val players = mutableListOf<FakePlayer>()
    private val madeBefore = Players.make
    private val storedBefore = KeptSettings.storeContext
    private val linkedBefore = Players.linkContext

    // Choices are kept in step with the screen. Set here, before the rule opens Octave and its settings.
    init {
        KeptSettings.storeContext = Dispatchers.Main
    }

    @Before
    fun open() {
        Players.make = { _, _ -> FakePlayer().also { players += it } }
        Players.linkContext = Dispatchers.Main
        compose.openWithRemote(compose.activityRule.scenario)
        compose.setTheEvening()
    }

    @After
    fun restore() {
        Players.make = madeBefore
        KeptSettings.storeContext = storedBefore
        Players.linkContext = linkedBefore
        restoreTheClock()
    }

    @Test
    fun onAndroid11ItIsOnUntilTheViewerTurnsItOffAndThenTheFilmIsToldSo() {
        compose.openSettings()
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("$MATCH_FRAME_RATE, On, $WHAT_IT_DOES", compose.focusedName())
        compose.saveDeviceShot("tv-Settings-Playback-API30.png")
        // The section's value stays the skip step.
        compose.onNode(hasContentDescription("Playback, Skip by 10 seconds")).assertExists()
        compose.assertRingAroundControl()
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("$MATCH_FRAME_RATE, Off, $WHAT_IT_DOES", compose.focusedName())
        // To the sections, to the menu on Settings, then Home.
        repeat(3) { compose.press(KEYCODE_BACK) }
        compose.press(KEYCODE_DPAD_RIGHT)

        compose.openNineWintersNorth()
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals(false, players.last().media?.matchFrameRate)
    }

    @Test
    @Config(sdk = [31, 36])
    fun fromAndroid12PlaybackDoesNotOfferIt() {
        compose.openSettings()
        compose.press(KEYCODE_DPAD_RIGHT)
        // Past Skip back and forward by comes Picture limit, with no switch between them.
        compose.press(KEYCODE_DPAD_DOWN)

        assertEquals("Picture limit, Best for this TV", compose.focusedName())
        assertTrue(compose.onAllNodes(hasContentDescription(MATCH_FRAME_RATE, substring = true)).fetchSemanticsNodes().isEmpty())
    }
}
