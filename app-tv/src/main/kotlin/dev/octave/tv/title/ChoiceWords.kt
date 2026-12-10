package dev.octave.tv.title

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.octave.tv.sample.SampleQualities
import dev.octave.tv.sample.SampleTracks
import dev.octave.tv.sharedWords
import dev.octave.design.R as SharedR

// What a title's page offers to choose: its file's tracks, its versions and its pictures.
internal data class ChoiceSource(
    val tracks: SampleTracks?,
    val versions: List<String> = emptyList(),
    val qualities: SampleQualities? = null,
)

@Composable
internal fun choiceName(kind: ChoiceKind): String = when (kind) {
    ChoiceKind.Audio -> stringResource(SharedR.string.heading_audio)
    ChoiceKind.Subtitles -> stringResource(SharedR.string.heading_subtitles)
    ChoiceKind.Version -> stringResource(SharedR.string.settings_version)
    ChoiceKind.Quality -> stringResource(SharedR.string.heading_quality)
}

// What a row's menu offers, in order.
@Composable
internal fun choiceValues(source: ChoiceSource, kind: ChoiceKind): List<ChoiceValue> = when (kind) {
    ChoiceKind.Audio, ChoiceKind.Subtitles -> trackValues(source.tracks, kind).map { ChoiceValue(it) }
    ChoiceKind.Version -> source.versions.map { ChoiceValue(it) }
    ChoiceKind.Quality -> source.qualities?.let { qualityValues(it) }.orEmpty()
}

// The value a row shows: the one in use.
@Composable
internal fun choiceValue(source: ChoiceSource, choice: Choice): String =
    choiceValues(source, choice.kind).getOrNull(choice.chosen)?.words.orEmpty()

// The values a track row offers: the file's sound tracks; Off and its subtitle tracks. "None in this file" alone
// where it has none.
@Composable
private fun trackValues(known: SampleTracks?, kind: ChoiceKind): List<String> {
    // A file the server says nothing of offers no menus.
    val tracks = known ?: return emptyList()
    val none = stringResource(SharedR.string.details_no_subtitles_in_file)
    if (kind == ChoiceKind.Audio) return tracks.audio.ifEmpty { listOf(none) }
    if (tracks.subtitles.isEmpty()) return listOf(none)
    return listOf(stringResource(SharedR.string.state_off)) + tracks.subtitles
}

// Automatic, the original with its picture, then each lighter step, heaviest first (the TV supplement, QU2).
@Composable
private fun qualityValues(qualities: SampleQualities): List<ChoiceValue> {
    val stepHelp = stringResource(SharedR.string.quality_step_help)
    val automatic = ChoiceValue(
        stringResource(SharedR.string.quality_automatic),
        stringResource(SharedR.string.quality_automatic_help),
    )
    val original = ChoiceValue(
        sharedWords(SharedR.string.quality_original, "resolution" to qualities.original),
        stringResource(SharedR.string.quality_original_help),
    )
    val steps = qualities.steps.map { height ->
        ChoiceValue(sharedWords(SharedR.string.quality_step, "height" to height.toString()), stepHelp)
    }
    return listOf(automatic, original) + steps
}
