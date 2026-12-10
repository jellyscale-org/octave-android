package dev.octave.tv

import android.view.KeyEvent
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.octave.design.R as SharedR
import dev.octave.tv.home.HomeState
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleKind
import dev.octave.tv.sample.SampleRow
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private val longNote = List(12) { "The tide goes out further every night, and the choir follows it." }.joinToString(" ")

// At large text a card's note shows whole on the focused card, or not at all: one too long for the screen gives way
// to the hint that holding Select shows it.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, fontScale = 2f)
class LargeTextNoteTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun aNoteTooLongForTheScreenGivesWayToTheHint() {
        val cards = listOf(
            SampleCard("Low Water Choir", SampleKind.Film(2020, 90), "A choir that only meets at low water."),
            SampleCard("The Long Tide", SampleKind.Film(2021, 95), longNote),
        )
        val home = HomeState.of(listOf(SampleRow(SharedR.string.heading_recently_added, false, cards)))
        compose.showToRemote(compose.activityRule.scenario, home)
        compose.mainClock.autoAdvance = true

        assertTrue("the short note is not shown", isShownOnFocusedCard("card-note"))
        assertFalse("the hint is shown for a short note", isShownOnFocusedCard("card-hint"))

        compose.send(KeyEvent(KeyEvent.ACTION_DOWN, KEYCODE_DPAD_RIGHT))
        compose.send(KeyEvent(KeyEvent.ACTION_UP, KEYCODE_DPAD_RIGHT))
        compose.waitForIdle()

        assertTrue("the hint is not shown", isShownOnFocusedCard("card-hint"))
        assertFalse("the long note is shown, cut", isShownOnFocusedCard("card-note"))
        compose.screen().assertWords(compose.focusedArea("card-hint"))
    }

    // Both are laid out; only the one placed is shown.
    private fun isShownOnFocusedCard(tag: String): Boolean =
        compose.onAllNodes(hasTestTag(tag) and hasAnyAncestor(isFocused()), useUnmergedTree = true)
            .fetchSemanticsNodes()
            .any { it.layoutInfo.isPlaced }
}
