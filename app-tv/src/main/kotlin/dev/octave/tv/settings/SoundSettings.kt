package dev.octave.tv.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.octave.player.SoundFormat
import dev.octave.tv.R
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.R as SharedR

private val GROUP_ABOVE = 40.tvDp

// Sound formats: Automatic follows what this TV's sound settings say; Choose them myself lists each format, to send
// to the sound system as it is, or to decode on this TV. Nothing shows below the two choices under Automatic.
@Composable
internal fun ColumnScope.SoundChoices(state: SettingsState, choices: KeptChoices) {
    val listed = choices.soundChosen && state.reported != null
    GroupLabel(stringResource(R.string.settings_sound_formats))
    Rows(ROW_GAP) {
        ChoiceRow(
            state,
            Choice.SoundAutomatic,
            stringResource(R.string.settings_sound_automatic),
            !choices.soundChosen,
            stringResource(R.string.settings_sound_follows_tv),
        )
        ChoiceRow(state, Choice.SoundChosen, stringResource(R.string.settings_sound_choose), choices.soundChosen)
        if (!listed) return@Rows
        Box(Modifier.padding(top = GROUP_ABOVE - ROW_GAP)) { GroupLabel(stringResource(R.string.settings_sound_send_as_is)) }
        SoundFormat.entries.forEach { SoundFormatRow(state, choices, it) }
    }
    if (listed) Note(stringResource(R.string.settings_sound_help), Modifier.padding(top = NOTE_ABOVE - RING_ROOM))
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

// The TV's own sound settings, or its settings where it has no page for sound. Where neither opens, nothing happens.
// shortcut: a press that opens nothing says nothing; upgrade when a TV is found that offers neither.
internal fun openTvSoundSettings(context: Context) {
    listOf(Settings.ACTION_SOUND_SETTINGS, Settings.ACTION_SETTINGS).any { action ->
        try {
            context.startActivity(Intent(action))
            true
        } catch (_: ActivityNotFoundException) {
            false
        }
    }
}
