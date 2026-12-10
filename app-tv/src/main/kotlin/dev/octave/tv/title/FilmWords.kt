package dev.octave.tv.title

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import dev.octave.tv.R
import dev.octave.tv.home.runningTime
import dev.octave.tv.sharedWords
import dev.octave.tv.title.stage.EDGE_RATIO
import dev.octave.tv.title.stage.stageMark
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveCorners
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.cornerShape
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.R as SharedR

private val HEADING_GAP = 12.tvDp
private val FACTS_GAP = 16.tvDp
private val RATING_PADDING_X = 10.tvDp
private val OUTLINE = 2.tvDp

// On an episode's page, which episode it is; then the title, and the fact line: the year and the running time, then
// the age rating in an outlined box. Only what the server reports shows. When it ends is on the play button.
@Composable
internal fun FilmHeading(state: FilmPageState, width: Dp?) {
    Column(verticalArrangement = Arrangement.spacedBy(HEADING_GAP)) {
        state.episode?.let { OctaveText(episodeLine(it), OctaveType.meta, color = OctaveColors.textSecondary) }
        PageTitle(state.page.film.title, width)
        FactLine(state)
    }
}

// "Saltmarsh Radio, season 2, episode 6"; a special is "Saltmarsh Radio, Specials, episode 2".
@Composable
internal fun episodeLine(episode: EpisodeOf): String {
    if (episode.season == 0) return stringResource(R.string.format_show_special, episode.show, episode.episode)
    return stringResource(R.string.format_show_season_episode, episode.show, episode.season, episode.episode)
}

// "2021, 2 h 28 min".
@Composable
internal fun FactLine(state: FilmPageState, modifier: Modifier = Modifier) {
    val film = state.page.film
    val year = film.year?.toString()
    val length = film.minutes?.let { runningTime(it) }
    val line = listOfNotNull(year, length).reduceOrNull { first, second -> twoFacts(first, second) }
    val rating = state.page.extras?.ageRating
    if (line == null && rating == null) return
    FlowRow(
        modifier.drawnOnlyWhole(),
        horizontalArrangement = Arrangement.spacedBy(FACTS_GAP),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        line?.let { OctaveText(it, OctaveType.meta, color = OctaveColors.textSecondary) }
        rating?.let { AgeRating(it) }
    }
}

@Composable
private fun AgeRating(rating: String) {
    val spoken = sharedWords(SharedR.string.a11y_age_rating, "rating" to rating)
    OctaveText(
        rating,
        OctaveType.time.copy(fontWeight = FontWeight.SemiBold),
        Modifier
            .clearAndSetSemantics { contentDescription = spoken }
            .stageMark(OctaveColors.lineStrong, EDGE_RATIO)
            .border(OUTLINE, OctaveColors.lineStrong, cornerShape(OctaveCorners.small))
            .padding(horizontal = RATING_PADDING_X),
    )
}
