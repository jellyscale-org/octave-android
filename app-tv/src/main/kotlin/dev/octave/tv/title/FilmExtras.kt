package dev.octave.tv.title

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import dev.octave.tv.sample.SampleTracks
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.isLargeText
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.R as SharedR

private val PARTS_GAP = 24.tvDp
private val FACT_NAME_GAP = 24.tvDp
private val FACT_ROW_GAP = 12.tvDp

// Under the picture: up to five people.
internal const val PEOPLE_SHOWN = 5

// One fact: its name in secondary text, its value in primary.
internal data class Fact(val name: String, val value: String)

// Under the picture: up to five of the cast and crew, then Genre and the original title. Without people, the facts:
// the original title, and the audio and the subtitles in the film. Nothing here takes focus.
@Composable
internal fun FilmExtras(state: FilmPageState, modifier: Modifier = Modifier) {
    val people = state.page.extras?.people.orEmpty()
    val facts = extrasFacts(state)
    if (people.isEmpty() && facts.isEmpty()) return
    Column(modifier, verticalArrangement = Arrangement.spacedBy(PARTS_GAP)) {
        if (people.isNotEmpty()) People(people.take(PEOPLE_SHOWN), perRow = PEOPLE_SHOWN)
        Facts(facts)
    }
}

// The facts under the people, or in their place.
@Composable
internal fun extrasFacts(state: FilmPageState): List<Fact> {
    if (state.page.extras?.people.isNullOrEmpty()) return factsWithoutPeople(state)
    return factsWithPeople(state)
}

// The facts in two columns: each name, then its value level with it. At large text the value follows its name.
// `firstLine` hangs the first fact's first words on the page's rhythm, where they stand in for the cast's heading.
@Composable
internal fun Facts(facts: List<Fact>, firstLine: Modifier = Modifier) {
    if (facts.isEmpty()) return
    val nameWidth = widestName(facts.map { it.name }, OctaveType.meta)
    Column(verticalArrangement = Arrangement.spacedBy(FACT_ROW_GAP)) {
        facts.forEachIndexed { index, fact ->
            val namePlace = if (index == 0) firstLine else Modifier
            if (isLargeText()) {
                Column(Modifier.drawnOnlyWhole()) {
                    OctaveText(fact.name, OctaveType.meta, namePlace, OctaveColors.textSecondary)
                    OctaveText(fact.value, OctaveType.meta)
                }
                return@forEachIndexed
            }
            Row(Modifier.drawnOnlyWhole(), horizontalArrangement = Arrangement.spacedBy(FACT_NAME_GAP)) {
                OctaveText(fact.name, OctaveType.meta, namePlace.width(nameWidth), OctaveColors.textSecondary)
                OctaveText(fact.value, OctaveType.meta)
            }
        }
    }
}

@Composable
private fun widestName(names: List<String>, style: TextStyle): Dp {
    val measurer = rememberTextMeasurer()
    val widest = names.maxOfOrNull { measurer.measure(it, style).size.width } ?: 0
    return with(LocalDensity.current) { widest.toDp() }
}

// Genre and the original title where it differs.
@Composable
private fun factsWithPeople(state: FilmPageState): List<Fact> = listOfNotNull(genreFact(state), originalTitleFact(state))

// The original title where it differs, then the audio and the subtitles in the film.
@Composable
private fun factsWithoutPeople(state: FilmPageState): List<Fact> =
    listOfNotNull(originalTitleFact(state)) + trackFacts(state.page.tracks)

// About's facts: Genre and age rating where served, the original title where it differs, and the file's tracks.
@Composable
internal fun aboutFacts(state: FilmPageState): List<Fact> {
    val rating = state.page.extras?.ageRating?.let { Fact(stringResource(SharedR.string.details_age_rating), it) }
    return listOfNotNull(genreFact(state), rating, originalTitleFact(state)) + trackFacts(state.page.tracks)
}

@Composable
private fun genreFact(state: FilmPageState): Fact? {
    val locale = LocalConfiguration.current.locales[0]
    val genres = state.page.extras?.genres.orEmpty().joinToString(", ").replaceFirstChar { it.titlecase(locale) }
    if (genres.isEmpty()) return null
    return Fact(stringResource(SharedR.string.details_genre), genres)
}

@Composable
private fun originalTitleFact(state: FilmPageState): Fact? {
    val page = state.page
    val original = page.originalTitle?.takeIf { it != page.film.title } ?: return null
    return Fact(stringResource(SharedR.string.heading_original_title), original)
}

// What the file offers, where the server says: its tracks one after another, or "None in this file".
@Composable
private fun trackFacts(tracks: SampleTracks?): List<Fact> {
    if (tracks == null) return emptyList()
    val none = stringResource(SharedR.string.details_no_subtitles_in_file)
    return listOf(
        Fact(stringResource(SharedR.string.details_audio_in_film), tracks.audio.joinToString(", ").ifEmpty { none }),
        Fact(stringResource(SharedR.string.details_subtitles_in_film), tracks.subtitles.joinToString(", ").ifEmpty { none }),
    )
}
