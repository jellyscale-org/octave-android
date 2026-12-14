package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.octave.design.OctaveTokensTvDark
import dev.octave.tv.grid.SORT_CARET_TAG
import dev.octave.tv.grid.SORT_WORDS_TAG
import dev.octave.tv.ui.theme.tokenColor
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

// The sort pill's words sit in its middle, and the pill's open state swaps the tones as a TV menu's button does.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class SortPillTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() {
        compose.openWithRemote(compose.activityRule.scenario)
        compose.openFilms()
        compose.press(KEYCODE_DPAD_UP)
    }

    @Test
    fun theWordsSitInThePillsMiddle() {
        val pill = compose.onNode(control("Sort: Title, A to Z")).fetchSemanticsNode().boundsInRoot
        val words = compose.onNode(hasTestTag(SORT_WORDS_TAG), useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        val caret = compose.onNode(hasTestTag(SORT_CARET_TAG), useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot

        assertTrue("the words centre is ${words.center.y}, the pill's is ${pill.center.y}", abs(words.center.y - pill.center.y) <= 1f)
        assertTrue("the caret centre is ${caret.center.y}, the pill's is ${pill.center.y}", abs(caret.center.y - pill.center.y) <= 1f)
    }

    @Test
    fun theOpenPillStandsAboveTheDim() {
        val pill = compose.onNode(control("Sort: Title, A to Z")).fetchSemanticsNode().boundsInRoot
        val closed = compose.screen()
        assertTrue("no words on the closed pill", closed.count(pill, StandardColors.textPrimary) > WORD_PIXELS)

        compose.press(KEYCODE_DPAD_CENTER)

        // The menu dims everything else by 30% black; the open pill draws at full strength above it.
        val open = compose.screen()
        val words = tokenColor(OctaveTokensTvDark.refColorAmbientNeutralGround)
        assertTrue("the open pill is not filled in the text tone", open.count(pill, StandardColors.textPrimary) > 0)
        assertTrue("no dark words on the open pill", open.count(pill, words) > WORD_PIXELS)
    }
}

private const val WORD_PIXELS = 100
