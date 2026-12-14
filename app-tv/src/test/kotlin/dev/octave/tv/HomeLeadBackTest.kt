package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.octave.tv.player.Players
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

// Back twice after starting the lead's film from Home: each press and the focus it leaves.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class HomeLeadBackTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val players = mutableListOf<FakePlayer>()
    private val player get() = players.last()
    private val madeBefore = Players.make
    private val linkedBefore = Players.linkContext

    @Before
    fun open() {
        Players.make = { _, _ -> FakePlayer().also { players += it } }
        Players.linkContext = Dispatchers.Main
        compose.openWithRemote(compose.activityRule.scenario)
    }

    @After
    fun restore() {
        Players.make = madeBefore
        Players.linkContext = linkedBefore
    }

    private fun focused(): String? = runCatching { compose.focusedName() }.getOrNull()

    private fun assertOnPlay() = assertTrue("focused ${focused()}", focused()?.startsWith("Play, ") == true)

    // Played from its start, the film shows no band: the first Back leaves it with focus back on Play, the second
    // reaches the rail's Home button, and keys act from there.
    @Test
    fun backTwiceAfterPlayWithIdleBetweenLeavesTheFilmThenReachesTheRailAndKeysAct() {
        assertOnPlay()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForIdle()
        assertEquals(1, players.size)

        compose.press(KEYCODE_BACK)
        compose.waitForIdle()
        assertTrue(player.released)
        assertOnPlay()

        compose.press(KEYCODE_BACK)
        compose.waitForIdle()
        assertEquals("Home", focused())

        compose.press(KEYCODE_DPAD_RIGHT)
        assertOnPlay()
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Details", focused())
        compose.press(KEYCODE_DPAD_LEFT)
        assertOnPlay()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("East of the Orchard")
    }

    @Test
    fun backTwiceTogetherAfterPlayLeavesTheFilmForTheRailAndKeysAct() {
        assertOnPlay()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForIdle()
        assertEquals(1, players.size)

        compose.pressTogether(KEYCODE_BACK, KEYCODE_BACK)
        compose.waitForIdle()
        assertTrue(player.released)
        assertEquals("Home", focused())

        compose.press(KEYCODE_DPAD_RIGHT)
        assertOnPlay()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("East of the Orchard")
    }
}
