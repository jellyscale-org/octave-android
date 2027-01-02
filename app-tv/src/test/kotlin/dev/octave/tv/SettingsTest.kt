package dev.octave.tv

import android.view.KeyEvent
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import dev.octave.tv.player.Players
import dev.octave.tv.settings.KeptSettings
import kotlinx.coroutines.Dispatchers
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
import java.io.File

private const val PLAYBACK = "Playback, Skip by 10 seconds"
private const val ABOUT = "About, Octave 0.1.0"
private const val SKIP_STEP = "Skip back and forward by"

// Settings with the remote: its own page, the sections at the left and the open one's choices at the right. This build
// signs in nowhere, so it has no Shared screen or Signed-in devices.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class SettingsTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val players = mutableListOf<FakePlayer>()
    private val madeBefore = Players.make
    private val storedBefore = KeptSettings.storeContext
    private val linkedBefore = Players.linkContext

    // Choices are kept in step with the screen, so each is kept once its press is handled, whatever the machine. Set
    // here, before the rule opens Octave and its settings.
    init {
        KeptSettings.storeContext = Dispatchers.Main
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
        KeptSettings.storeContext = storedBefore
        Players.linkContext = linkedBefore
        restoreTheClock()
    }

    // The page opens on Playback's short list, with no scrolling; Up goes nowhere, and Down opens Sound, then About.
    @Test
    fun theAccountButtonOpensThePageOnPlaybackWithItsChoicesBeside() {
        compose.openSettings()

        assertEquals(PLAYBACK, compose.focusedName())
        compose.onNode(hasText("Settings")).assertIsDisplayed()
        compose.onNode(hasContentDescription("$SKIP_STEP, 10 seconds")).assertIsDisplayed()
        compose.onNode(hasContentDescription("Picture limit, Best for this TV")).assertIsDisplayed()
        compose.onNode(hasContentDescription("10 seconds")).assertDoesNotExist()
        compose.onNode(hasText("If films keep stopping to load", substring = true)).assertDoesNotExist()
        compose.assertRingAroundControl()
        assertFalse(compose.hasWords("Shared screen"))
        assertFalse(compose.hasWords("Signed-in devices"))
        assertFalse(compose.hasWords("Autoplay next episode"))
        compose.press(KEYCODE_DPAD_UP)
        assertEquals(PLAYBACK, compose.focusedName())

        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("Sound, Automatic", compose.focusedName())
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals(ABOUT, compose.focusedName())
        compose.onNode(hasContentDescription("Licenses")).assertIsDisplayed()
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals(ABOUT, compose.focusedName())
    }

    // Select on Skip back and forward by opens its choices on the step in use; choosing applies at once, returns to
    // the row with the new value, and Back without choosing keeps the old value.
    @Test
    fun aSkipStepAppliesAtOnceAndIsKept() {
        compose.openSettings()

        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("$SKIP_STEP, 10 seconds", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("10 seconds", compose.focusedName())
        compose.onNode(isFocused()).assertIsSelected()
        compose.onNode(hasText(SKIP_STEP)).assertIsDisplayed()
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_BACK)
        assertEquals("$SKIP_STEP, 10 seconds", compose.focusedName())

        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("$SKIP_STEP, 5 seconds", compose.focusedName())
        compose.onNode(hasContentDescription("Playback, Skip by 5 seconds")).assertExists()
        val kept = File(compose.activity.filesDir, "datastore/playback.preferences_pb")
        assertTrue(kept.isFile && kept.length() > 0)

        // Settings stays open as Android rebuilds the screen, on its first section.
        compose.activityRule.scenario.recreate()
        compose.waitForIdle()
        assertEquals("Playback, Skip by 5 seconds", compose.focusedName())
    }

    // Picture limit opens its choices with the one in use focused and its note visible without scrolling; choosing
    // applies at once and returns to the row; Back leaves the limit unchanged.
    @Test
    fun aPictureLimitAppliesAtOnceAndPlaybackSaysItWhileSet() {
        compose.openSettings()
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("Picture limit, Best for this TV", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("Best for this TV", compose.focusedName())
        compose.onNode(isFocused()).assertIsSelected()
        compose.onNode(hasText("Picture limit")).assertIsDisplayed()
        compose.onNode(hasText("If films keep stopping to load, choose a smaller size. A film larger than your limit is converted to fit, and may play without HDR or surround sound.")).assertIsDisplayed()
        compose.onNode(hasText("No limit", substring = true)).assertDoesNotExist()
        compose.onNode(hasText("Mbps", substring = true)).assertDoesNotExist()

        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }
        assertEquals("Up to 720p", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("Picture limit, Up to 720p", compose.focusedName())
        compose.onNode(hasContentDescription("Playback, Skip by 10 seconds · Up to 720p")).assertExists()

        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("Up to 720p", compose.focusedName())
        compose.onNode(isFocused()).assertIsSelected()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_BACK)
        assertEquals("Picture limit, Up to 720p", compose.focusedName())

        compose.press(KEYCODE_DPAD_CENTER)
        repeat(2) { compose.press(KEYCODE_DPAD_UP) }
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("Picture limit, Best for this TV", compose.focusedName())
        compose.onNode(hasContentDescription(PLAYBACK)).assertExists()
    }

    // Playback's short list and both sets of choices fit at the default text size with no scrolling.
    @Test
    fun playbackListAndBothChoiceScreensFitWithNoScrolling() {
        compose.openSettings()
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.saveDeviceShot("tv-Settings-Playback.png")
        val least = with(compose.density) { 48.dp.toPx() }
        listOf(SKIP_STEP to "10 seconds", "Picture limit" to "Best for this TV").forEach { (name, value) ->
            val row = compose.onNode(hasContentDescription("$name, $value")).fetchSemanticsNode()
            assertTrue("$name height was ${row.boundsInRoot.height}", row.boundsInRoot.height >= least)
            listOf(name, value).forEach { text ->
                val layouts = mutableListOf<TextLayoutResult>()
                compose.onNode(hasText(text), useUnmergedTree = true).fetchSemanticsNode()
                    .config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
                assertEquals(text, 1.2.em, layouts.single().layoutInput.style.lineHeight)
            }
        }
        compose.assertNothingMovesAsFocusMoves(KEYCODE_DPAD_DOWN, times = 1)
        compose.press(KEYCODE_DPAD_UP)

        compose.press(KEYCODE_DPAD_CENTER)
        compose.saveDeviceShot("tv-Settings-SkipStep.png")
        compose.press(KEYCODE_DPAD_UP)
        compose.assertNothingMovesAsFocusMoves(KEYCODE_DPAD_DOWN, times = 2)
        compose.onNode(hasText(SKIP_STEP)).assertIsDisplayed()
        compose.press(KEYCODE_BACK)

        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.saveDeviceShot("tv-Settings-PictureLimit.png")
        compose.onNode(hasText("Picture limit")).assertIsDisplayed()
        compose.onNode(hasText("If films keep stopping to load", substring = true)).assertIsDisplayed()
        compose.assertNothingMovesAsFocusMoves(KEYCODE_DPAD_DOWN, times = 5)
        compose.onNode(hasText("Picture limit")).assertIsDisplayed()
        compose.onNode(hasText("If films keep stopping to load", substring = true)).assertIsDisplayed()
    }

    // Each choice is its whole 48 dp touch target, clear of its neighbours', so the ring is round all that can be
    // pressed.
    @Test
    fun everyChoiceIsItsWholeTouchTarget() {
        compose.openSettings()
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)
        val rows = listOf(5, 10, 30).map { seconds -> compose.onNode(hasContentDescription("$seconds seconds")) }
        val targets = rows.map { it.fetchSemanticsNode().touchBoundsInRoot }
        val least = with(compose.density) { 48.dp.toPx() }
        targets.forEach { assertTrue("the target is $it", it.height >= least) }
        rows.zip(targets).forEach { (row, target) -> assertEquals(target, row.fetchSemanticsNode().boundsInRoot) }
        targets.zipWithNext().forEach { (above, below) -> assertTrue("$above reaches $below", above.bottom <= below.top) }
    }

    // Select on a section enters its choices too; nothing moves as focus moves down them.
    @Test
    fun nothingOnThePageMovesAsFocusMovesDownTheChoices() {
        compose.openSettings()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.assertNothingMovesAsFocusMoves(KEYCODE_DPAD_DOWN, times = 1)
        assertEquals("Picture limit, Best for this TV", compose.focusedName())
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("Picture limit, Best for this TV", compose.focusedName())
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Picture limit, Best for this TV", compose.focusedName())

        compose.press(KEYCODE_DPAD_CENTER)
        compose.assertNothingMovesAsFocusMoves(KEYCODE_DPAD_DOWN, times = 5)
        val last = compose.focusedName()
        assertEquals("Up to 240p", last)
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals(last, compose.focusedName())
    }

    // Left from the choices returns to the sections; Left from the sections goes to the menu's Settings row, and
    // Right comes back to the section open.
    @Test
    fun leftGoesBackToTheSectionsThenToTheMenu() {
        compose.openSettings()
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Licenses", compose.focusedName())

        compose.press(KEYCODE_DPAD_LEFT)
        assertEquals(ABOUT, compose.focusedName())
        compose.press(KEYCODE_DPAD_LEFT)
        assertEquals("Settings", compose.focusedName())
        compose.onNode(hasText("Settings") and isHeading()).assertIsDisplayed()
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals(ABOUT, compose.focusedName())

        // Select on the Settings row returns to Settings as it was.
        compose.press(KEYCODE_DPAD_LEFT)
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals(ABOUT, compose.focusedName())
    }

    // Saving fails: the step keeps its old value, and the reason shows under the choices.
    @Test
    fun aChoiceThatCannotBeKeptLeavesTheOldValueAndSaysWhy() {
        val folder = File(compose.activity.filesDir, "datastore")
        folder.mkdirs()
        assertTrue(folder.setWritable(false))
        try {
            compose.openSettings()
            compose.press(KEYCODE_DPAD_RIGHT)
            compose.press(KEYCODE_DPAD_CENTER)
            compose.press(KEYCODE_DPAD_UP)
            compose.press(KEYCODE_DPAD_CENTER)
            compose.onNode(hasText("Something went wrong in Octave. Try again.")).assertIsDisplayed()
            assertEquals("$SKIP_STEP, 10 seconds", compose.focusedName())
        } finally {
            folder.setWritable(true)
        }
    }

    @Test
    fun thePlayerSkipsByTheStepChosenAndShowsItsPair() {
        compose.openSettings()
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_CENTER)
        // Back to the sections, to the menu's Settings row, then Home.
        repeat(3) { compose.press(KEYCODE_BACK) }

        // Films, Nine Winters North, Play.
        compose.openNineWintersNorth()
        compose.press(KEYCODE_DPAD_CENTER)
        val start = players.last().position
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals(start + 5_000, players.last().position)
        val manager = compose.activity.getSystemService(android.view.accessibility.AccessibilityManager::class.java)
        org.robolectric.Shadows.shadowOf(manager).setTouchExplorationEnabled(true)
        try {
            compose.press(KEYCODE_DPAD_CENTER)
            compose.onNode(hasContentDescription("Forward 5 seconds")).assertIsDisplayed()
            compose.onNode(hasContentDescription("Back 5 seconds")).assertIsDisplayed()
        } finally {
            org.robolectric.Shadows.shadowOf(manager).setTouchExplorationEnabled(false)
        }
    }

    // Back from the choices returns to the sections, from the sections to the menu's Settings row, and from there to
    // Home with focus kept on Home's row; Right goes into Home again.
    @Test
    fun backReturnsToTheSectionsThenTheMenuThenHome() {
        compose.openSettings()
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_DOWN)

        compose.press(KEYCODE_BACK)
        assertEquals(PLAYBACK, compose.focusedName())
        compose.press(KEYCODE_BACK)
        assertEquals("Settings", compose.focusedName())
        compose.onNode(hasText("Settings") and isHeading()).assertIsDisplayed()
        compose.press(KEYCODE_BACK)
        compose.waitForIdle()
        assertEquals("Home", compose.focusedName())
        compose.onNode(hasText("Settings") and isHeading()).assertDoesNotExist()

        compose.press(KEYCODE_DPAD_RIGHT)
        assertTrue(compose.focusedName(), compose.focusedName().startsWith("Play, "))
    }

    // About's details are text that takes no focus, with no Copy button; this build has no server to name.
    @Test
    fun aboutShowsTheVersionsAsTextWithNoCopyButton() {
        compose.openSettings()
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }

        listOf("Octave", "0.1.0", "Server", "Unknown", "Contract", "v1").forEach { words ->
            compose.onNode(hasText(words)).assertIsDisplayed()
        }
        compose.onNode(hasText("For help, give these details to whoever runs your server.")).assertIsDisplayed()
        assertFalse(compose.hasWords("Copy details"))
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Licenses", compose.focusedName())
        compose.press(KEYCODE_DPAD_UP)
        assertEquals("Licenses", compose.focusedName())
    }

    // Credits opens the notice as one reading block; Back returns to Credits.
    @Test
    fun creditsOpensTheNotice() {
        compose.openSettings()
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("Credits", compose.focusedName())

        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("This product uses the TMDB API but is not endorsed or certified by TMDB.", compose.focusedName())
        compose.assertRingAroundControl()
        compose.press(KEYCODE_BACK)
        assertEquals("Credits", compose.focusedName())
        compose.press(KEYCODE_BACK)
        assertEquals(ABOUT, compose.focusedName())
    }

    // Leaving a licence's text, focus stays on the page in the same step, before the list it returns to is drawn.
    @Test
    fun focusIsNeverLostBetweenOnePaneAndTheNext() {
        compose.openLicences()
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

    // Every licence opens its whole text, which scrolls; Back steps out a pane at a time.
    @Test
    fun everyLicenceOpensItsWholeTextWhichScrolls() {
        compose.openLicences()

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

        // Back out to the licences, About's choices, the sections.
        compose.press(KEYCODE_BACK)
        assertTrue(compose.focusedName().startsWith("FFmpeg"))
        compose.press(KEYCODE_BACK)
        assertEquals("Licenses", compose.focusedName())
        compose.press(KEYCODE_BACK)
        assertEquals(ABOUT, compose.focusedName())
    }

    // Left from a licence's text goes back to the sections, with About's own choices beside them again.
    @Test
    fun leftFromALicenceReturnsToTheSections() {
        compose.openLicences()
        compose.press(KEYCODE_DPAD_CENTER)

        compose.press(KEYCODE_DPAD_LEFT)
        assertEquals(ABOUT, compose.focusedName())
        compose.onNode(hasContentDescription("Credits")).assertIsDisplayed()
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Licenses", compose.focusedName())
    }

    private fun AndroidComposeTestRule<*, MainActivity>.openLicences() {
        openSettings()
        repeat(2) { press(KEYCODE_DPAD_DOWN) }
        press(KEYCODE_DPAD_RIGHT)
        press(KEYCODE_DPAD_CENTER)
        onNode(hasText("Licenses")).assertIsDisplayed()
    }

    private companion object {
        val LICENCES = listOf(
            "Octave, GNU General Public License 3.0 or later" to "Octave is free software",
            "FFmpeg 9.1, GNU Lesser General Public License 2.1 or later" to "This app contains FFmpeg 9.1",
            "dolby_vision 3.5.0, MIT License" to "Dolby Vision Profile 7 conversion",
            "Rust Standard Library 1.101.0, MIT License, Unicode License v3 and zlib License" to "liboctave_dovi.so statically links",
            "Android Jetpack, with Compose, Media3 and DataStore, Apache License 2.0" to "Android Jetpack (AndroidX)",
            "Kotlin and its kotlinx libraries, Apache License 2.0" to "The Kotlin standard library",
            "Guava, Apache License 2.0" to "Guava: Google Core Libraries",
            "OkHttp, Apache License 2.0" to "OkHttp.",
            "Okio, Apache License 2.0" to "Okio.",
            "ZXing, Apache License 2.0" to "ZXing (\"Zebra Crossing\")",
            "Protocol Buffers, inside DataStore, BSD 3-Clause License" to "Copyright 2008 Google Inc.",
            "Public Suffix List, inside OkHttp, Mozilla Public License 2.0" to "The Public Suffix List, which OkHttp",
            "Phosphor Icons 2.1.1, MIT License" to "MIT License",
            "Geist, SIL Open Font License 1.1" to "Copyright 2024 The Geist Project Authors",
            "Geist Serif, SIL Open Font License 1.1" to "Copyright 2026 The Geist Project Authors",
        )
    }
}

// How far the focused words have scrolled, in pixels.
private fun AndroidComposeTestRule<*, *>.focusedScroll(): Float =
    onNode(isFocused()).fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()

// From a screen's leftmost item: Left to the side menu, down past Films and Shows to Settings at its foot, Select.
internal fun AndroidComposeTestRule<*, MainActivity>.openSettings() {
    press(KEYCODE_DPAD_LEFT)
    repeat(3) { press(KEYCODE_DPAD_DOWN) }
    assertEquals("Settings", focusedName())
    press(KEYCODE_DPAD_CENTER)
}
