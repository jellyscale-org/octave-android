package dev.octave.tv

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
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.v2.createComposeRule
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// The actions by measured width: on one row while Resume, the watched button and More fit the words'
// column, else the round buttons on the line under Resume, where Right and Left from Resume stay on their own line.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, fontScale = 2f)
class StageActionsTest {
    @get:Rule
    val compose = createComposeRule()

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

    // Between the two gaps: the column fits Resume and the round buttons with the narrow gap the split was
    // decided by before the placement gap widened, but not with the wide one, so they stay on one row and Right
    // from Resume still reaches the watched button; 4 dp under that width they split.
    @Test
    fun aColumnBetweenTheGapsKeepsTheActionsSideBySide() {
        var column by mutableStateOf(698.dp)
        compose.setContent { StageActionsIn(column) }
        compose.waitForIdle()
        val density = compose.density
        val play = density.run { compose.bounds("Resume").width.toDp() }
        val watched = compose.bounds("Watched")
        val rounds = density.run { (compose.bounds("More").right - watched.left).toDp() }
        // The decision gap is 16 canvas pixels (8 dp); the placement gap is 40 (20 dp).
        val threshold = play + rounds + 8.dp

        compose.runOnIdle { column = threshold + 4.dp }
        compose.waitForIdle()
        assertFalse("the actions split between the gaps", state.actionsSplit)

        compose.runOnIdle { column = threshold - 4.dp }
        compose.waitForIdle()
        assertTrue("the actions did not split under the threshold", state.actionsSplit)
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

    private fun focusResume() {
        compose.runOnIdle { state.buttonRequesters.getValue(FilmButton.Primary).requestFocus() }
        compose.waitForIdle()
    }

    private fun ComposeContentTestRule.bounds(name: String) =
        onNode(control(name)).fetchSemanticsNode().boundsInRoot

    companion object {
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
