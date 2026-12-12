package dev.octave.tv

import androidx.activity.ComponentActivity
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.octave.tv.sample.SampleArt
import dev.octave.tv.sample.SampleFilmPage
import dev.octave.tv.sample.SampleProgress
import dev.octave.tv.sample.SampleTitle
import dev.octave.tv.sample.SampleTracks
import dev.octave.tv.title.FilmButton
import dev.octave.tv.title.FilmPageState
import dev.octave.tv.title.StageActions
import dev.octave.tv.ui.theme.OctaveTheme
import dev.octave.tv.ui.theme.tvDp
import dev.octave.tv.ui.theme.liftedRingReach
import dev.octave.tv.ui.theme.BUTTON_LIFT
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.roundToInt

// The actions by measured width: on one row while Resume, the watched button and More fit the words'
// column, else the round buttons on the line under Resume, where Right and Left from Resume stay on their own line.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, fontScale = 2f)
class StageActionsTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val state = FilmPageState(longFilm, KeyGate(), play = {})
    private var focused: FilmButton? by mutableStateOf(null)

    // A column narrower than any the sample's own titles draw, so the branch the design allows is taken.
    @Test
    fun aNarrowColumnTakesTheRoundButtonsUnderResume() {
        compose.setContent { StageActionsIn(400.dp) }

        compose.waitForIdle()
        assertTrue("the actions did not split", state.actionsSplit)
        val play = compose.bounds("Resume").bottom
        val watched = compose.bounds("Watched").top
        assertTrue("the watched button at $watched, Resume's foot at $play", watched >= play)
    }

    // The words' column at 200%, which the sample's longest film fills without wrapping.
    @Test
    fun aWideColumnKeepsThemOnOneRow() {
        compose.setContent { StageActionsIn(698.dp) }

        compose.waitForIdle()
        assertFalse("the actions split", state.actionsSplit)
        assertTrue("the watched button below Resume", compose.bounds("Watched").top < compose.bounds("Resume").bottom)
    }

    // The split is decided with the gaps the row had before it widened for the lift: 16 canvas pixels between
    // each button. At exactly that width the actions stay on one row, Right from Resume reaches the watched
    // button and the round buttons end inside the column; a pixel narrower they split, Right stays on Resume and
    // Down reaches the watched button on the line under it.
    @Test
    fun theSplitComesAtTheOriginalWidth() {
        // A TV is never in touch mode, where the buttons could not take focus.
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        compose.activityRule.scenario.recreate()
        var column by mutableStateOf(698.dp)
        compose.setContent { StageActionsIn(column) }
        compose.waitForIdle()
        val narrowGap = compose.density.run { 8.dp.roundToPx() }
        val buttons = compose.bounds("Resume").width + compose.bounds("Watched").width + compose.bounds("More").width
        val threshold = buttons.roundToInt() + 2 * narrowGap

        compose.runOnIdle { column = compose.density.run { threshold.toDp() } }
        compose.waitForIdle()
        assertFalse("the actions split at the original width", state.actionsSplit)
        assertRoundsInside(threshold)
        assertTrue("the watched button not beside Resume", compose.bounds("Watched").left >= compose.bounds("Resume").right)
        assertEquals("Right did not reach the watched button", "Watched", focusedAfter(Key.DirectionRight))

        compose.runOnIdle { column = compose.density.run { (threshold - 1).toDp() } }
        compose.waitForIdle()
        assertTrue("the actions did not split a pixel under the original width", state.actionsSplit)
        assertRoundsInside(threshold - 1)
        assertTrue("the watched button not under Resume", compose.bounds("Watched").top >= compose.bounds("Resume").bottom)
        assertEquals("Right left Resume", "Resume", focusedAfter(Key.DirectionRight))
        assertEquals("Down did not reach the watched button", "Watched", focusedAfter(Key.DirectionDown))
    }

    // A film with no place has Play and the watched button only. Play's lifted ring takes room at its start that the
    // row did not have before the lift, so near the original width the button can only stay beside Play by passing
    // the column: there it goes under Play. Wherever the row sits, the button stays inside the column, and Right and
    // Down from Play follow where it is drawn.
    @Test
    fun aLoneWatchedButtonStaysInsideTheColumn() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        compose.activityRule.scenario.recreate()
        val unplaced = FilmPageState(filmWithoutPlace, KeyGate(), play = {})
        var column by mutableStateOf(698.dp)
        compose.setContent {
            OctaveTheme(higherContrast = false, reducedMotion = false) {
                Column(Modifier.width(column)) { StageActions(unplaced, Modifier) }
            }
        }
        compose.waitForIdle()
        val narrowGap = compose.density.run { 8.dp.roundToPx() }
        val threshold = (compose.bounds("Play").width + compose.bounds("Watched").width).roundToInt() + narrowGap
        val playRoom = compose.density.run { liftedRingReach(compose.bounds("Play").width.toDp(), BUTTON_LIFT).tvDp.roundToPx() }

        (threshold - 1..threshold + playRoom).forEach { width ->
            compose.runOnIdle { column = compose.density.run { width.toDp() } }
            compose.waitForIdle()
            val watched = compose.bounds("Watched")
            assertTrue("the watched button ends at ${watched.right}, past the $width px column", watched.right <= width)
            val under = watched.top >= compose.bounds("Play").bottom
            assertEquals("split at $width px but drawn ${if (under) "under" else "beside"} Play", under, unplaced.actionsSplit)
        }
    }

    @Test
    fun rightFromResumeStaysOnItsLineWhileSplit() {
        state.actionsSplit = true
        compose.setContent { FocusTargets() }
        focusResume()

        compose.runOnIdle { state.press(Key.DirectionRight) }
        compose.waitForIdle()
        assertEquals("focus left Resume", FilmButton.Primary, focused)

        compose.runOnIdle { state.press(Key.DirectionDown) }
        compose.waitForIdle()
        assertEquals("Down did not reach the round buttons", FilmButton.Watched, focused)
    }

    @Test
    fun rightFromResumeReachesWatchedWhileSideBySide() {
        state.actionsSplit = false
        compose.setContent { FocusTargets() }
        focusResume()

        compose.runOnIdle { state.press(Key.DirectionRight) }
        compose.waitForIdle()
        assertEquals("Right did not reach the watched button", FilmButton.Watched, focused)
    }

    @Composable
    private fun StageActionsIn(width: Dp) {
        OctaveTheme(higherContrast = false, reducedMotion = false) {
            Column(Modifier.width(width)) { StageActions(state, Modifier) }
        }
    }

    // The two actions' focus targets on their own: the page's rules are what a press is read by, not the tree.
    @Composable
    private fun FocusTargets() {
        OctaveTheme(higherContrast = false, reducedMotion = false) {
            Column {
                Target(state, FilmButton.Primary)
                Target(state, FilmButton.Watched)
            }
        }
    }

    @Composable
    private fun Target(state: FilmPageState, button: FilmButton) {
        Box(
            Modifier
                .size(8.dp)
                .focusRequester(state.buttonRequesters.getValue(button))
                .onFocusChanged { if (it.isFocused) focused = button }
                .focusable(),
        )
    }

    private fun assertRoundsInside(column: Int) {
        val end = compose.bounds("More").right
        assertTrue("More ends at $end, past the $column px column", end <= column)
    }

    // Focuses Resume, presses `key` as the page reads it, and names what has focus then.
    private fun focusedAfter(key: Key): String {
        focusResume()
        compose.runOnIdle { state.press(key) }
        compose.waitForIdle()
        val node = compose.onNode(isFocused()).fetchSemanticsNode()
        return node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().first().substringBefore(",")
    }

    private fun focusResume() {
        compose.runOnIdle { state.buttonRequesters.getValue(FilmButton.Primary).requestFocus() }
        compose.waitForIdle()
    }

    private fun ComposeContentTestRule.bounds(name: String) =
        onNode(control(name)).fetchSemanticsNode().boundsInRoot

    companion object {
        private val filmWithoutPlace = SampleFilmPage(
            film = SampleTitle.Film("A Surveyor's Coastline", 2021, 148),
            note = "A surveyor sent to map an Arctic coastline loses her team, her bearings and nearly her mind.",
            art = SampleArt(),
            tracks = SampleTracks(audio = listOf("English 5.1, original"), subtitles = listOf("Off")),
        )

        private val longFilm = SampleFilmPage(
            film = SampleTitle.Film(
                "A Surveyor's Coastline",
                2021,
                148,
                place = SampleProgress(watched = 0.2f, minutesLeft = 72),
            ),
            note = "A surveyor sent to map an Arctic coastline loses her team, her bearings and nearly her mind.",
            art = SampleArt(),
            tracks = SampleTracks(
                audio = listOf("English 5.1, original", "English stereo"),
                subtitles = listOf("Off", "English"),
            ),
        )
    }
}
