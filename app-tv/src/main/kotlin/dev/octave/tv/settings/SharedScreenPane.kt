package dev.octave.tv.settings

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.res.stringResource
import dev.octave.tv.R

// Whether Octave opens on Who's watching? or straight to the profile in use, and what going straight shows. One choice
// for the whole TV: on a profile the TV doesn't go straight to, the one it does shows checked below.
@Composable
internal fun ColumnScope.SharedScreenChoices(state: SettingsState) {
    val name = state.profileName.orEmpty()
    val goesStraight = state.goesStraight
    val toAnother = state.goesStraightToAnother
    LaunchedEffect(toAnother) {
        // Its row went, or came.
        state.keepFocusOnRow()
        state.readStraightProfile()
    }
    GroupLabel(stringResource(R.string.settings_when_octave_opens))
    val note = stringResource(R.string.settings_shared_screen_help)
    Rows(ROW_GAP) {
        val asks = !goesStraight && !toAnother
        ChoiceRow(state, Choice.AskWhosWatching, stringResource(R.string.settings_ask_whos_watching), asks)
        ChoiceRow(state, Choice.GoStraight, stringResource(R.string.settings_go_straight_to, name), goesStraight)
        if (toAnother) StraightToAnotherRow(state)
        val lastKey = if (toAnother) Choice.StraightToAnother.key else Choice.GoStraight.key
        val lastFocused = state.inChoices && state.pane == Pane.Choices && state.focusedKey() == lastKey
        NoteAfterLastRow(note, lastFocused)
    }
}

@Composable
internal fun sharedScreenWords(state: SettingsState): String = when {
    state.goesStraight -> stringResource(R.string.settings_straight_to, state.profileName.orEmpty())
    state.goesStraightToAnother -> stringResource(R.string.settings_straight_to_another)
    else -> stringResource(R.string.settings_ask_whos_watching)
}
