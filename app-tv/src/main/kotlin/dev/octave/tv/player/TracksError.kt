package dev.octave.tv.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import dev.octave.tv.grid.Icon
import dev.octave.tv.sharedWords
import dev.octave.tv.signin.ButtonLook
import dev.octave.tv.signin.SignInButton
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

private val ALERT = 28.tvDp
private val ALERT_GAP = Tokens.sysSpaceXs.tvDp
private val ERROR_PADDING_X = 24.tvDp
private val ERROR_GAP = Tokens.sysSpaceM.tvDp

// The title's tracks didn't load: where the rows would be, the alert and what didn't load, announced as a status, then
// Try again on the control tone. `both`: subtitles and audio, in one message across both columns. Focus on Try again
// counts as the column's one row, so the remote moves to it and from it as to a row.
@Composable
internal fun TracksError(controls: PlayerControls, column: TrackColumn, both: Boolean) {
    val message = if (both) SharedR.string.tracks_not_loaded else SharedR.string.tracks_audio_not_loaded
    val spoken = if (both) SharedR.string.tracks_try_again_both else SharedR.string.tracks_try_again_audio
    Column(
        Modifier.padding(horizontal = ERROR_PADDING_X),
        verticalArrangement = Arrangement.spacedBy(ERROR_GAP),
    ) {
        Row(
            Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            horizontalArrangement = Arrangement.spacedBy(ALERT_GAP),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(SharedR.drawable.ic_alert, ALERT, OctaveColors.textPrimary)
            OctaveText(sharedWords(message), OctaveType.meta, color = OctaveColors.textPrimary)
        }
        SignInButton(
            sharedWords(SharedR.string.action_try_again),
            controls.rowRequester(TrackRow.TryAgain),
            ButtonLook.Secondary,
            Modifier
                .focusProperties { canFocus = controls.shown == Shown.Tracks && !controls.failed }
                .onFocusChanged { if (it.isFocused) controls.focusedRow(column, 0) },
            roomForLift = false,
            spoken = sharedWords(spoken),
        ) { controls.choose(TrackRow.TryAgain) }
    }
}
