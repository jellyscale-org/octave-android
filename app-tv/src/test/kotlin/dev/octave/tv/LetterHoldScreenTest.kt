package dev.octave.tv

import android.provider.Settings
import android.view.KeyEvent
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import android.view.KeyEvent.KEYCODE_MEDIA_FAST_FORWARD
import android.view.KeyEvent.KEYCODE_MEDIA_REWIND
import android.view.accessibility.AccessibilityManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.octave.tv.grid.PLATE_FACTS_TAG
import dev.octave.tv.grid.PLATE_TITLE_TAG
import dev.octave.tv.grid.ShownLetterCount
import dev.octave.tv.grid.ShownLetterTitle
import dev.octave.tv.title.PageColor
import dev.octave.tv.title.ShownColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val SETTLE_MS = 1_000L

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class LetterHoldScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() {
        compose.openWithRemote(compose.activityRule.scenario)
        compose.openFilms()
        compose.mainClock.advanceTimeBy(SETTLE_MS)
    }

    @Test
    fun plainPressMovesOneRowWithoutShowingALetter() {
        compose.press(KEYCODE_DPAD_DOWN)

        compose.assertFocused(FILMS_BY_TITLE[6])
        assertNull(shownLetterTitle())
        assertNull(shownLetterCount())
    }

    @Test
    fun holdingDownStepsByClockIgnoresRepeatsAndRestoresTitleAfterRest() {
        // Record the initial page color before holding.
        val initialColor = shownColor()?.color

        // Hold Down with fast 50 ms repeats: only the plain press moves immediately; repeats do not move rows.
        compose.mainClock.autoAdvance = false
        val held = compose.holdDown(KEYCODE_DPAD_DOWN, repeats = 0, everyMillis = 50)
        held.keep(32)
        compose.assertFocused(FILMS_BY_TITLE[6]) // row 1: Grandad’s 80th
        assertNull(shownLetterTitle())

        held.keep(300)
        compose.assertFocused(FILMS_BY_TITLE[6])
        assertNull(shownLetterTitle())

        // Past 500 ms: first letter step lands on M (Midnight Laundromat, index 14, row 2).
        held.keep(240)
        compose.assertFocused("Midnight Laundromat")
        assertEquals("M", shownLetterTitle())
        assertEquals("2 films", shownLetterCount())
        assertEquals("page color must not change while held", initialColor, shownColor()?.color)

        // +200 ms: second letter step lands on O (Orchard Under Glass, index 18, row 3).
        held.keep(200)
        compose.assertFocused("Orchard Under Glass")
        assertEquals("O", shownLetterTitle())
        assertEquals("1 film", shownLetterCount())
        assertEquals("page color must not change while held", initialColor, shownColor()?.color)

        // Release: focus stays on Orchard Under Glass, letter stays through the 300 ms rest, then clears.
        held.release()
        compose.assertFocused("Orchard Under Glass")
        assertEquals("O", shownLetterTitle())
        compose.mainClock.advanceTimeBy(400)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.assertFocused("Orchard Under Glass")
        assertNull(shownLetterTitle())
    }

    @Test
    fun holdingUpStopsAtTopRowAndTakesANewPressToReachSort() {
        // Walk down to row 2 (Lantern Ferry, index 12).
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused(FILMS_BY_TITLE[12])

        compose.mainClock.autoAdvance = false
        val held = compose.holdDown(KEYCODE_DPAD_UP, repeats = 0, everyMillis = 50)
        held.keep(32)
        // Plain press moves to row 1 (Grandad’s 80th, index 6).
        compose.assertFocused(FILMS_BY_TITLE[6])

        // Holding past 500 ms moves to G's start on row 0 (The Glass Sea, index 4) and stops (never jumps to sort line).
        held.keep(1_000)
        compose.assertFocused("The Glass Sea")
        assertEquals("G", shownLetterTitle())
        held.release()
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.assertFocused("The Glass Sea")
        assertEquals(640f, compose.focusedArea("card-picture").top, 1f)

        // A fresh Up press reaches the sort line.
        compose.press(KEYCODE_DPAD_UP)
        compose.assertFocused("Sort: Title, A to Z")
    }

    @Test
    fun movingToAnotherCardDuringRestClearsTheLetterImmediately() {
        compose.mainClock.autoAdvance = false
        pressNoWait(KEYCODE_MEDIA_FAST_FORWARD)
        compose.assertFocused("The Cartographer’s Daughter")
        assertEquals("C", shownLetterTitle())

        pressNoWait(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Copper Sky")
        assertNull(shownLetterTitle())
        compose.mainClock.autoAdvance = true
    }

    @Test
    fun rewindAndFastForwardMoveOneLetterPerPressIncludingWithinSameRow() {
        // Row 0 starts B(0), C(1), C(2), E(3), G(4).
        compose.mainClock.autoAdvance = false
        pressNoWait(KEYCODE_MEDIA_FAST_FORWARD)
        compose.assertFocused("The Cartographer’s Daughter")
        assertEquals("C", shownLetterTitle())
        assertEquals("2 films", shownLetterCount())

        pressNoWait(KEYCODE_MEDIA_FAST_FORWARD)
        compose.assertFocused("East of the Orchard")
        assertEquals("E", shownLetterTitle())
        assertEquals("1 film", shownLetterCount())

        pressNoWait(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("The Glass Sea")
        // Rewind from G goes to E.
        pressNoWait(KEYCODE_MEDIA_REWIND)
        compose.assertFocused("East of the Orchard")
        assertEquals("E", shownLetterTitle())
        compose.mainClock.autoAdvance = true
    }

    @Test
    fun nonTitleOrderDoesNotStepByLettersOrRespondToMediaKeys() {
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_CENTER)
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused(FILMS_NEWEST.first())

        compose.press(KEYCODE_MEDIA_FAST_FORWARD)
        compose.assertFocused(FILMS_NEWEST.first())
        assertNull(shownLetterTitle())
    }

    @Test
    fun reducedMotionJumpsStraightToEachLetterWithNoGlide() {
        compose.runOnUiThread {
            Settings.Global.putFloat(compose.activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        }
        val expectedTop = compose.focusedBounds().top

        val held = compose.holdDown(KEYCODE_DPAD_DOWN, repeats = 0, everyMillis = 0)
        held.keep(540)
        compose.assertFocused("Midnight Laundromat")
        assertEquals(expectedTop, compose.focusedBounds().top, 1f)
        held.release()
    }

    @Test
    fun screenReaderAnnouncesLetterAndCountOnceOnReleaseThenFocusesTitle() {
        val manager = shadowOf(compose.activity.getSystemService(AccessibilityManager::class.java))
        manager.setTouchExplorationEnabled(true)
        try {
            compose.waitForIdle()
            val held = compose.holdDown(KEYCODE_DPAD_DOWN, repeats = 0, everyMillis = 50)
            // Step past 500 ms -> M, then +200 ms -> O.
            held.keep(740)

            // Real focus stays on the original card during hold so intermediate titles are not read aloud.
            compose.assertFocused(FILMS_BY_TITLE[6])
            assertEquals("O", shownLetterTitle())
            assertTrue(
                compose.onAllNodes(hasContentDescription("M, 2 films")).fetchSemanticsNodes().isEmpty(),
            )

            held.release()
            // Live region announces the final letter and count once, then focus moves to the landed title.
            compose.onNode(
                hasContentDescription("O, 1 film") and
                    SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite),
            ).assertExists()
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
            compose.assertFocused("Orchard Under Glass")
        } finally {
            manager.setTouchExplorationEnabled(false)
        }
    }

    private fun pressNoWait(keyCode: Int) {
        compose.runOnUiThread {
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        }
        compose.mainClock.advanceTimeByFrame()
    }

    private fun shownLetterTitle(): String? = compose
        .onNode(hasTestTag(PLATE_TITLE_TAG), useUnmergedTree = true)
        .fetchSemanticsNode()
        .config
        .getOrNull(ShownLetterTitle)

    private fun shownLetterCount(): String? = compose
        .onNode(hasTestTag(PLATE_FACTS_TAG), useUnmergedTree = true)
        .fetchSemanticsNode()
        .config
        .getOrNull(ShownLetterCount)

    private fun shownColor(): ShownColor? = compose
        .onAllNodes(SemanticsMatcher.keyIsDefined(PageColor), useUnmergedTree = true)
        .fetchSemanticsNodes()
        .lastOrNull()
        ?.config
        ?.getOrNull(PageColor)
}
