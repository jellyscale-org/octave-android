package dev.octave.tv

import android.view.KeyEvent
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.octave.tv.player.Players
import dev.octave.tv.settings.PlaybackSettings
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
import java.io.File

private const val AUTOPLAY = "Autoplay next episode"
private const val SKIP_STEP = "Skip back and forward by"
private const val PLAYBACK = "Playback, How films and episodes play, everywhere you watch."

// Settings with the remote, written from the TV supplement's Settings (ST1 to ST4) and screen 08 (its commonest
// tasks, B1 to B4 and B14): a panel at the right, a third of the screen, one level at a time.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class SettingsTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val players = mutableListOf<FakePlayer>()
    private val madeBefore = Players.make
    private val storedBefore = PlaybackSettings.storeContext
    private val linkedBefore = Players.linkContext

    // Choices are kept in step with the screen, so each is kept once its press is handled, whatever the machine. Set
    // here, before the rule opens Octave and its settings.
    init {
        PlaybackSettings.storeContext = Dispatchers.Main
    }

    @Before
    fun open() {
        Players.make = { _, _ -> FakePlayer().also { players += it } }
        // The film's link is read in step with the screen, so the player opens once the press is handled.
        Players.linkContext = Dispatchers.Main
        compose.openWithRemote(compose.activityRule.scenario)
        compose.setTheEvening()
    }

    @After
    fun restore() {
        Players.make = madeBefore
        PlaybackSettings.storeContext = storedBefore
        Players.linkContext = linkedBefore
        restoreTheClock()
    }

    // The panel opens on its first group in the right third, over Home; nothing in it moves focus out: not Up from
    // the first row, nor Left or Right.
    @Test
    fun theAccountButtonOpensThePanelOnItsFirstGroup() {
        compose.openSettings()

        assertEquals(PLAYBACK, compose.focusedName())
        compose.onNode(hasText("Settings")).assertIsDisplayed()
        assertTrue(compose.focusedBounds().left >= PANEL_LEFT)
        compose.assertRingAroundControl()
        listOf(KEYCODE_DPAD_UP, KEYCODE_DPAD_LEFT, KEYCODE_DPAD_RIGHT).forEach { key ->
            compose.press(key)
            assertEquals(PLAYBACK, compose.focusedName())
        }
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("About Octave", compose.focusedName())
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("About Octave", compose.focusedName())
    }

    @Test
    fun nothingInThePanelMovesAsFocusMovesDownIt() {
        compose.openSettings()

        compose.assertNothingMovesAsFocusMoves(KEYCODE_DPAD_DOWN, times = 1)
        assertEquals("About Octave", compose.focusedName())
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.assertNothingMovesAsFocusMoves(KEYCODE_DPAD_DOWN, times = 1)
    }

    // Screen 08's commonest task: Select opens Playback, with "Settings" above its heading and what each setting
    // does under its name; Select turns the next episode off in place, kept on the device.
    @Test
    fun theNextEpisodeTurnsOffInPlaceAndStaysOffAfterOctaveIsRebuilt() {
        compose.openSettings()

        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("$AUTOPLAY, On", compose.focusedName())
        compose.onNode(hasText("Playback")).assertIsDisplayed()
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("$AUTOPLAY, Off", compose.focusedName())
        // Kept on the device.
        val kept = File(compose.activity.filesDir, "datastore/playback.preferences_pb")
        assertTrue(kept.isFile && kept.length() > 0)

        // Settings stays open as Android rebuilds the screen, on its first group.
        compose.activityRule.scenario.recreate()
        compose.waitForIdle()
        assertEquals(PLAYBACK, compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        compose.onNode(hasContentDescription("$AUTOPLAY, Off", substring = true)).assertIsDisplayed()
    }

    // Saving fails: the switch keeps its old value, and the reason shows under the list.
    @Test
    fun aChoiceThatCannotBeKeptLeavesTheOldValueAndSaysWhy() {
        val folder = File(compose.activity.filesDir, "datastore")
        folder.mkdirs()
        assertTrue(folder.setWritable(false))
        try {
            compose.openSettings()
            compose.press(KEYCODE_DPAD_CENTER)
            compose.press(KEYCODE_DPAD_CENTER)
            compose.onNode(hasText("Something went wrong in Octave. Try again.")).assertIsDisplayed()
            assertEquals("$AUTOPLAY, On", compose.focusedName())
        } finally {
            folder.setWritable(true)
        }
    }

    // A setting's choices replace its group's settings, the one in use checked and focused; Back changes nothing,
    // Select keeps a step and returns.
    @Test
    fun aChosenSkipStepIsCheckedAndBackChangesNothing() {
        compose.openSettings()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_DOWN)

        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("10 seconds", compose.focusedName())
        compose.onNode(isFocused()).assertIsSelected()
        compose.onNode(hasContentDescription("5 seconds")).assertIsNotSelected()
        compose.onNode(hasText("Settings, Playback")).assertIsDisplayed()
        compose.onNode(hasText(SKIP_STEP)).assertIsDisplayed()
        compose.press(KEYCODE_DPAD_LEFT)
        assertEquals("10 seconds", compose.focusedName())
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_BACK)
        assertEquals("$SKIP_STEP, 10 seconds", compose.focusedName())

        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("$SKIP_STEP, 30 seconds", compose.focusedName())
    }

    @Test
    fun thePlayerSkipsByTheStepChosenAndShowsItsPair() {
        compose.openSettings()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("$SKIP_STEP, 5 seconds", compose.focusedName())
        repeat(2) { compose.press(KEYCODE_BACK) }
        compose.press(KEYCODE_DPAD_DOWN)

        // Films, Nine Winters North, Resume.
        compose.openNineWintersNorth()
        compose.press(KEYCODE_DPAD_CENTER)
        val start = players.last().position
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals(start + 5_000, players.last().position)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.onNode(hasContentDescription("Forward 5 seconds")).assertIsDisplayed()
        compose.onNode(hasContentDescription("Back 5 seconds")).assertIsDisplayed()
    }

    // Back steps out a level at a time; from the groups it closes the panel, on the account button, and Down goes
    // into Home again.
    @Test
    fun backStepsOutALevelAtATimeThenClosesOnTheAccountButton() {
        compose.openSettings()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("Version, 0.1.0", compose.focusedName())
        compose.onNode(hasText("About Octave")).assertIsDisplayed()

        compose.press(KEYCODE_BACK)
        assertEquals("About Octave", compose.focusedName())
        compose.press(KEYCODE_BACK)
        compose.waitForIdle()
        assertEquals("Account", compose.focusedName())
        compose.onNode(hasText("Settings")).assertDoesNotExist()

        compose.press(KEYCODE_DPAD_DOWN)
        assertTrue(compose.focusedName(), compose.focusedName().startsWith("Resume"))
    }

    // Leaving a licence's text, focus stays in Settings in the same step, before the list it returns to is drawn.
    @Test
    fun focusIsNeverLostBetweenOneLevelAndTheNext() {
        compose.openSettings()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_CENTER)
        assertTrue(compose.focusedName().startsWith("Octave, GNU General Public License"))

        compose.mainClock.autoAdvance = false
        compose.runOnUiThread {
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KEYCODE_BACK))
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KEYCODE_BACK))
        }
        assertEquals(1, compose.onAllNodes(isFocused()).fetchSemanticsNodes().size)

        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals("Octave, GNU General Public License 3.0 or later", compose.focusedName())
    }

    // Read FFmpeg's licence: 7 presses once Settings is open.
    @Test
    fun everyLicenceOpensItsWholeTextWhichScrolls() {
        compose.openSettings()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("Licenses", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        compose.onNode(hasText("Settings, About Octave")).assertIsDisplayed()

        LICENCES.forEachIndexed { index, (name, start) ->
            if (index > 0) compose.press(KEYCODE_DPAD_DOWN)
            assertEquals(name, compose.focusedName())
            compose.press(KEYCODE_DPAD_CENTER)
            assertTrue(compose.focusedName(), compose.focusedName().startsWith("$name. $start"))
            compose.press(KEYCODE_BACK)
            assertEquals(name, compose.focusedName())
        }

        // The FFmpeg notice, then the whole LGPL, a screenful at a time.
        repeat(LICENCES.size - 2) { compose.press(KEYCODE_DPAD_UP) }
        compose.press(KEYCODE_DPAD_CENTER)
        assertTrue(compose.focusedName().endsWith("That's all there is to it!"))
        assertEquals(0f, compose.focusedScroll())
        compose.press(KEYCODE_DPAD_DOWN)
        val screenful = compose.focusedScroll()
        assertTrue("scrolled $screenful", screenful > 0f)
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals(2 * screenful, compose.focusedScroll(), 1f)
        compose.press(KEYCODE_DPAD_UP)
        assertEquals(screenful, compose.focusedScroll(), 1f)
        compose.press(KEYCODE_DPAD_LEFT)
        assertEquals(screenful, compose.focusedScroll(), 1f)

        // Back out to the licences, About's settings, the groups.
        compose.press(KEYCODE_BACK)
        assertTrue(compose.focusedName().startsWith("FFmpeg"))
        compose.press(KEYCODE_BACK)
        assertEquals("Licenses", compose.focusedName())
        compose.press(KEYCODE_BACK)
        assertEquals("About Octave", compose.focusedName())
    }

    private companion object {
        // The panel's third of the screen, and the padding before its rows.
        const val PANEL_LEFT = 1920 - 640
        val LICENCES = listOf(
            "Octave, GNU General Public License 3.0 or later" to "Octave is free software",
            "FFmpeg 7.1.6, GNU Lesser General Public License 2.1 or later" to "This app contains FFmpeg 7.1.6",
            "Android Jetpack, with Compose, Media3 and DataStore, Apache License 2.0" to "Android Jetpack (AndroidX)",
            "Kotlin and its kotlinx libraries, Apache License 2.0" to "The Kotlin standard library",
            "Guava, Apache License 2.0" to "Guava: Google Core Libraries",
            "OkHttp, Apache License 2.0" to "OkHttp.",
            "Protocol Buffers, inside DataStore, BSD 3-Clause License" to "Copyright 2008 Google Inc.",
            "Public Suffix List, inside OkHttp, Mozilla Public License 2.0" to "The Public Suffix List, which OkHttp",
            "Geist, SIL Open Font License 1.1" to "Copyright 2024 The Geist Project Authors",
            "Geist Serif, SIL Open Font License 1.1" to "Copyright 2026 The Geist Project Authors",
        )
    }
}

// How far the focused words have scrolled, in pixels.
private fun AndroidComposeTestRule<*, *>.focusedScroll(): Float =
    onNode(isFocused()).fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()

// From Home's opening focus: Up, Right past Films, Shows and Search to the account button, Select.
internal fun AndroidComposeTestRule<*, MainActivity>.openSettings() {
    press(KEYCODE_DPAD_UP)
    repeat(4) { press(KEYCODE_DPAD_RIGHT) }
    assertEquals("Account", focusedName())
    press(KEYCODE_DPAD_CENTER)
}

