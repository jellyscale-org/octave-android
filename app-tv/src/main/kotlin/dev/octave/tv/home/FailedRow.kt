package dev.octave.tv.home

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import dev.octave.tv.Message
import dev.octave.tv.MessageButton
import dev.octave.tv.ProblemButton
import dev.octave.tv.buttonFor
import dev.octave.tv.library.Loaded
import dev.octave.tv.reasonBody
import dev.octave.tv.reasonHeading
import dev.octave.tv.sample.RowProblem
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.tvDp
import dev.octave.tv.CONTENT_START
import dev.octave.tv.LocalRailEntry
import dev.octave.tv.leaveForRail
import dev.octave.design.OctaveTokensTvDark as Tokens

// A row the server couldn't give: its heading, then in its place the reason's words and one
// button, as a list's message has: Try again asks once more; OK leaves the words to be read. Up and Down leave it for
// the rows around it, Right goes nowhere, and Left reaches the rail.
@Composable
internal fun FailedRow(
    state: RowState,
    problem: RowProblem,
    onFocus: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    // Where the heading sits in the row's room.
    headingPlace: Modifier = Modifier,
) {
    val shown = Loaded.Problem(problem.reason, problem.action)
    val railEntry = LocalRailEntry.current
    val button = buttonFor(shown)
    Column(
        modifier
            .fillMaxWidth()
            .padding(start = CONTENT_START.tvDp, end = Tokens.sysSpaceInsetX.tvDp)
            .onFocusChanged { if (it.hasFocus) onFocus() }
            // Right goes nowhere; Left reaches the rail.
            .focusProperties {
                onExit = {
                    if (requestedFocusDirection == FocusDirection.Right) cancelFocusChange()
                    if (requestedFocusDirection == FocusDirection.Left) leaveForRail(railEntry)
                }
            }
            .focusGroup(),
        verticalArrangement = Arrangement.spacedBy(Tokens.sysSpaceS.tvDp),
    ) {
        OctaveText(stringResource(state.row.heading), OctaveType.subheading, headingPlace.semantics { heading() })
        Message(
            reasonHeading(shown),
            reasonBody(shown),
            MessageButton(button.words, state.button) { if (button == ProblemButton.TryAgain) onRetry() },
        )
    }
}
