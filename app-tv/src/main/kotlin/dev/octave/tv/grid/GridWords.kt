package dev.octave.tv.grid

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.octave.tv.home.runningTime
import dev.octave.tv.home.spokenTimeLeft
import dev.octave.tv.library.LocalPictureMarks
import dev.octave.tv.sample.SampleTitle
import dev.octave.tv.sharedWords
import dev.octave.tv.spokenWithPictureMark
import dev.octave.design.R as SharedR

// A card's meta line: a film's year; a show's new episode, or else how many seasons it has.
@Composable
internal fun metaLine(title: SampleTitle): String = when (title) {
    is SampleTitle.Film -> title.year?.toString().orEmpty()
    is SampleTitle.Show -> showLine(title)
}

@Composable
private fun showLine(show: SampleTitle.Show): String {
    if (show.newEpisode) return stringResource(SharedR.string.state_new_episode)
    val seasons = show.seasons ?: return show.year?.toString().orEmpty()
    return sharedWords(SharedR.string.format_season_count, "count" to seasons)
}

// What a screen reader says for a card: the whole title however the caption is cut, and the plate's facts, which the
// card is the only place to read; with watched state shown, the time left too. The plate's own words are not in the
// screen's reading order.
@Composable
internal fun spokenName(title: SampleTitle): String {
    val name = if (title.poster == null) {
        sharedWords(SharedR.string.a11y_type_card, "title" to title.title)
    } else {
        title.title
    }
    val left = title.place?.takeIf { WATCH_CONTROLS_OFFERED }?.minutesLeft?.let { spokenTimeLeft(it) }
    val base = listOfNotNull(name, plateFacts(title).ifEmpty { null }, left).joinToString(", ")
    val mark = if (title is SampleTitle.Film) LocalPictureMarks.current?.markOf(title.id) else null
    return spokenWithPictureMark(base, mark)
}

// "39 films".
@Composable
internal fun countWords(grid: GridState): String = sharedWords(grid.collection.countWords, "count" to grid.titles.size)

// The plate's facts: a film's year and how long it runs, a show's year, its seasons and whether it has a new episode.
@Composable
internal fun plateFacts(title: SampleTitle): String {
    val year = when (title) {
        is SampleTitle.Film -> title.year
        is SampleTitle.Show -> title.year
    }?.toString()
    val detail = when (title) {
        is SampleTitle.Film -> title.minutes?.let { runningTime(it) }.orEmpty()
        is SampleTitle.Show -> showDetail(title)
    }
    if (year == null) return detail
    if (detail.isEmpty()) return year
    return sharedWords(SharedR.string.format_fact_pair, "first" to year, "rest" to detail)
}

@Composable
private fun showDetail(show: SampleTitle.Show): String = listOfNotNull(
    show.seasons?.let { sharedWords(SharedR.string.format_season_count, "count" to it) },
    stringResource(SharedR.string.state_new_episode).takeIf { show.newEpisode },
).joinToString(" · ")
