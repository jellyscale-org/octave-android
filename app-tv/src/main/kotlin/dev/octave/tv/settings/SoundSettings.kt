package dev.octave.tv.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.octave.player.SoundFormat
import dev.octave.player.watchSoundOutput
import dev.octave.tv.R
import dev.octave.tv.title.LocalShownArea
import dev.octave.tv.title.MoreAbove
import dev.octave.tv.title.drawnOnlyWhole
import dev.octave.tv.ui.theme.tvDp
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import dev.octave.design.R as SharedR

private val GROUP_ABOVE = 40.tvDp

// Sound formats: Automatic follows what this TV's sound settings say; Choose them myself lists each format, to send
// to the sound system as it is, or to decode on this TV. Nothing shows below the two choices under Automatic. The
// formats scroll with the two choices, whole or not at all; the line beneath them stays in view, as no key could scroll
// to a line that takes no focus.
@Composable
internal fun ColumnScope.SoundChoices(state: SettingsState, choices: KeptChoices) {
    val listed = choices.soundChosen && state.reported != null
    // A row takes or loses its switch, or the formats go: focus is given to the row it is on, or the last one left.
    LaunchedEffect(choices.soundChosen, state.reported) { state.keepFocusOnRow() }
    val scroll = rememberScrollState()
    // The cue for more above shares the label's line, so it costs no height.
    Box(Modifier.fillMaxWidth()) {
        GroupLabel(stringResource(R.string.settings_sound_formats))
        MoreAbove(scroll.canScrollBackward, Modifier.align(Alignment.CenterEnd).padding(end = ROW_PADDING_X))
    }
    Rows(ROW_GAP, scroll) {
        ChoiceRow(
            state,
            Choice.SoundAutomatic,
            stringResource(R.string.settings_sound_automatic),
            !choices.soundChosen,
            stringResource(R.string.settings_sound_follows_tv),
        )
        ChoiceRow(state, Choice.SoundChosen, stringResource(R.string.settings_sound_choose), choices.soundChosen)
        if (!listed) return@Rows
        // Reached from below with the choice above it out of view, the first format brings the line between them into
        // view too, so the room kept past the two reaches that choice: focus moving up to it lands on a row in view.
        val withLine = remember { BringIntoViewRequester() }
        val scope = rememberCoroutineScope()
        val shown = LocalShownArea.current
        var choiceAboveEnds by remember { mutableFloatStateOf(0f) }
        val groupAbove = with(LocalDensity.current) { GROUP_ABOVE.toPx() }
        Column(
            Modifier
                .bringIntoViewRequester(withLine)
                .onFocusChanged {
                    val outOfView = shown != null && choiceAboveEnds <= shown.bounds.top
                    if (it.hasFocus && outOfView) scope.launch { withLine.bringIntoView() }
                },
            verticalArrangement = Arrangement.spacedBy(ROW_GAP),
        ) {
            Box(
                Modifier
                    .padding(top = GROUP_ABOVE - ROW_GAP)
                    .onGloballyPositioned { choiceAboveEnds = it.positionInRoot().y - groupAbove }
                    .drawnOnlyWhole(),
            ) {
                GroupLabel(stringResource(R.string.settings_sound_send_as_is))
            }
            SoundFormatRow(state, choices, SoundFormat.entries.first())
        }
        SoundFormat.entries.drop(1).forEach { SoundFormatRow(state, choices, it) }
    }
    if (listed) Note(stringResource(R.string.settings_sound_help), Modifier.padding(top = NOTE_ABOVE - RING_ROOM))
}

// What the TV reports of its sound, read as Settings opens and each time Octave is the one in front: the TV's own sound
// settings may open over Octave, which only pauses it, never stops it
// (https://developer.android.com/guide/components/activities/activity-lifecycle#onpause), so a read at each start would miss
// them. While Octave shows, a change of the sound output is read as it comes.
@Composable
internal fun ReadsTvSound(state: SettingsState) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(state, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { state.readReport() }
    }
    LaunchedEffect(state, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { state.readReportAsOutputChanges() }
    }
}

// Says each time the sound output changes, while collected. Collect it where the main thread is.
internal fun soundOutputChanges(context: Context): Flow<Unit> = callbackFlow {
    val watch = watchSoundOutput(context) { trySend(Unit) }
    awaitClose { watch.close() }
}

// A format this TV reports is a switch, with a line beneath once turned off; one it doesn't has no switch, and says where
// it is turned on.
@Composable
private fun SoundFormatRow(state: SettingsState, choices: KeptChoices, format: SoundFormat) {
    val choice = Choice.Sound(format)
    val name = stringResource(formatName(format))
    if (format !in state.reported.orEmpty()) {
        return OpensRow(state, choice.key, name, under = stringResource(R.string.settings_sound_off_in_tv))
    }
    val off = format in choices.soundOff
    SwitchRow(state, choice, name, stringResource(R.string.settings_sound_turned_off).takeIf { off }, on = !off)
}

private fun formatName(format: SoundFormat): Int = when (format) {
    SoundFormat.DOLBY_DIGITAL -> SharedR.string.tracks_format_ac3
    SoundFormat.DOLBY_DIGITAL_PLUS -> R.string.settings_sound_dolby_digital_plus
    SoundFormat.DOLBY_TRUEHD -> R.string.settings_sound_dolby_truehd
    SoundFormat.DTS -> SharedR.string.tracks_format_dts
    SoundFormat.DTS_HD_MA -> SharedR.string.tracks_format_dts_hd_ma
}

// The section's value beneath its name.
internal fun soundValue(choices: KeptChoices): Int =
    if (choices.soundChosen) R.string.settings_sound_chosen else R.string.settings_sound_automatic

// The TV's settings, for a viewer to find its sound settings in. Octave never starts the TV's own sound page: a TV whose
// Settings app lacks that page's class crashes Settings as it starts, and Android then closes the activity beneath it,
// which is Octave. Where the TV has no settings to open, nothing happens.
// shortcut: a press that opens nothing says nothing; upgrade when a TV is found that offers no settings.
internal fun openTvSoundSettings(context: Context) {
    try {
        context.startActivity(Intent(Settings.ACTION_SETTINGS))
    } catch (_: ActivityNotFoundException) {
    }
}
