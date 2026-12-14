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

    @Test
    fun backTwiceAfterResumeWithIdleBetweenReturnsFocusToResumeAndKeysAct() {
        compose.assertFocused("Resume")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForIdle()
        assertEquals(1, players.size)

        compose.press(KEYCODE_BACK)
        compose.waitForIdle()
        // First Back: band hides, film still playing.
        assertTrue(!player.released)

        compose.press(KEYCODE_BACK)
        compose.waitForIdle()
        assertTrue(player.released)
        compose.assertFocused("Resume")

        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Details", focused())
        compose.press(KEYCODE_DPAD_LEFT)
        compose.assertFocused("Resume")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("Nine Winters North")
    }

    @Test
    fun backTwiceTogetherAfterResumeReturnsFocusToResumeAndKeysAct() {
        compose.assertFocused("Resume")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForIdle()
        assertEquals(1, players.size)

        compose.pressTogether(KEYCODE_BACK, KEYCODE_BACK)
        compose.waitForIdle()
        assertTrue(player.released)
        compose.assertFocused("Resume")

        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Details", focused())
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("Nine Winters North")
    }
}
