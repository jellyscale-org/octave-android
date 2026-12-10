package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.octave.tv.player.Players
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// The TV supplement's press counts for a show's page (browse.md, after SP13): from Resume, with Season 2 open at
// episode 4, every count including the final Select. The counts through the episode menu are in EpisodeMenuTest.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class ShowPressesTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val players = mutableListOf<FakePlayer>()
    private val madeBefore = Players.make
    private val linkedBefore = Players.linkContext

    @Before
    fun open() {
        Players.make = { _, _ -> FakePlayer().also { players += it } }
        // The episode's link is read in step with the screen, so the player opens once the press is handled.
        Players.linkContext = Dispatchers.Main
        compose.openWithRemote(compose.activityRule.scenario)
        compose.setTheEvening()
        compose.openSaltmarshRadio()
    }

    @After
    fun restore() {
        Players.make = madeBefore
        Players.linkContext = linkedBefore
        restoreTheClock()
    }

    // Resume: 1, Select. It plays episode 4 from the viewer's place.
    @Test
    fun resume() {
        compose.press(KEYCODE_DPAD_CENTER)

        assertEquals("The Night Ferry", compose.focusedName())
        assertNotEquals(0L, players.single().position)
    }

    // Mark episode 4 watched: 2, Right, Select. Its card says so; the action still resumes it.
    @Test
    fun markEpisodeFourWatched() {
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)

        compose.onNode(isFocused()).assertIsOn()
        compose.onNode(hasText("Marked as watched.")).assertIsDisplayed()
        compose.onNode(hasText("Episode 4, 54 min, Watched")).assertExists()
        compose.onNode(hasText("Resume episode 4")).assertExists()
    }

    // Play episode 6: 6, Down three times, Right twice, Select. From its start.
    @Test
    fun playEpisodeSix() {
        repeat(3) { compose.press(KEYCODE_DPAD_DOWN) }
        repeat(2) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.press(KEYCODE_DPAD_CENTER)

        assertEquals("Last Request", compose.focusedName())
        assertEquals(0L, players.single().position)
    }

    // See Season 3 from episode 6: 2, Up, Right.
    @Test
    fun seeSeasonThreeFromEpisodeSix() {
        repeat(3) { compose.press(KEYCODE_DPAD_DOWN) }
        repeat(2) { compose.press(KEYCODE_DPAD_RIGHT) }

        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.mainClock.advanceTimeBy(DWELL)

        compose.card("Season 3").assertIsSelected()
        compose.onNode(hasText("Episode 2, New, 52 min")).assertExists()
    }

    // Play Season 3, episode 2: 6, Down twice, Right, Down, Right, Select.
    @Test
    fun playSeasonThreeEpisodeTwo() {
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)

        assertEquals("The Second Caller", compose.focusedName())
    }

    // Subtitles to English: 5, Down, Right, Select, Down, Select.
    @Test
    fun subtitlesToEnglish() {
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)

        assertEquals("Subtitles, English", compose.focusedName())
    }

    // Quality to the first lighter step: 7, Down, Right twice, Select, Down twice, Select. The episode's original is
    // 1080p, so the first lighter step is 720p.
    @Test
    fun qualityToTheFirstLighterStep() {
        compose.press(KEYCODE_DPAD_DOWN)
        repeat(2) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.press(KEYCODE_DPAD_CENTER)
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_DPAD_CENTER)

        assertEquals("Quality, 720p", compose.focusedName())
    }

    private companion object {
        // The dwell, and a little more.
        const val DWELL = 300L
    }
}
