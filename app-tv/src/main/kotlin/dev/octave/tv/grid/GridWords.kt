package dev.octave.tv.grid

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.octave.tv.home.clockTime
import dev.octave.tv.home.runningTime
import dev.octave.tv.home.spokenTimeLeft
import dev.octave.tv.home.timeLeft
import dev.octave.tv.sample.SampleTitle
import dev.octave.tv.sharedWords
import dev.octave.design.R as SharedR

// A card's meta: a film's year; a show's new episode, or else how many seasons it has. While a time to finish by is
// chosen, how long it runs and when it ends instead, broken after its comma so that when it ends is never cut.
@Composable
internal fun metaLine(title: SampleTitle, tonight: Tonight): String {
    val ends = tonight.finishBy?.let { endsAtLine(title, tonight) } ?: return factLine(title)
    return ends.replaceFirst(", ", ",\n")
}

@Composable
private fun factLine(title: SampleTitle): String = when (title) {
    is SampleTitle.Film -> title.year?.toString().orEmpty()
    is SampleTitle.Show -> showLine(title)
}

@Composable
private fun showLine(show: SampleTitle.Show): String {
    if (show.newEpisode) return stringResource(SharedR.string.state_new_episode)
    val seasons = show.seasons ?: return show.year?.toString().orEmpty()
    return sharedWords(SharedR.string.format_season_count, "count" to seasons)
}

// The time left from the viewer's place, or the running time, and when it ends if started now. None where the running
// time isn't known.
@Composable
private fun endsAtLine(title: SampleTitle, tonight: Tonight): String? {
    val minutes = title.minutesToGo ?: return null
    val length = if (title.place != null) timeLeft(minutes) else runningTime(minutes)
    val ends = clockTime(tonight.endsAt(minutes))
    return sharedWords(SharedR.string.format_ends_at, "length" to length, "time" to ends)
}

// What a screen reader says for a card: the whole title however the caption is cut, its facts, and the time left or
// when it ends.
@Composable
internal fun spokenName(title: SampleTitle, tonight: Tonight): String {
    val name = if (title.poster == null) {
        sharedWords(SharedR.string.a11y_type_card, "title" to title.title)
    } else {
        title.title
    }
    val time = when {
        tonight.finishBy != null -> endsAtLine(title, tonight)
        title.place != null -> title.minutesToGo?.let { spokenTimeLeft(it) }
        else -> null
    }
    return listOfNotNull(name, factLine(title).ifEmpty { null }, time).joinToString(", ")
}

// "39 films", or with a filter in use "8 of 39 films".
@Composable
internal fun countWords(grid: GridState): String {
    val collection = grid.collection
    val total = sharedWords(collection.countWords, "count" to grid.titles.size)
    if (!grid.filtering) return total
    return sharedWords(SharedR.string.filter_of_total, "shown" to grid.shown.size, "total" to total)
}

// The summary line heading the plate's words while focus is in the grid (LP2): the filters in use, the count and the
// order. After a letter switched the order, it says so until the next change.
@Composable
internal fun summaryLine(grid: GridState): String {
    grid.switchedFor?.let { letter ->
        return sharedWords(SharedR.string.letters_switched_to_title, "letter" to letter.toString())
    }
    val count = countWords(grid)
    val sort = sharedWords(SharedR.string.sort_current, "order" to stringResource(grid.sort.words))
    val filters = filtersInUse(grid)
        ?: return sharedWords(SharedR.string.filter_summary_none, "count" to count, "sort" to sort)
    return sharedWords(SharedR.string.filter_summary, "filters" to filters, "count" to count, "sort" to sort)
}

// The filters in use by their chips' names, joined as a list; none where All is the only one on.
@Composable
private fun filtersInUse(grid: GridState): String? {
    val names = Chip.entries.filter { it != Chip.All && grid.isOn(it) }.map { nameOf(grid, it) }
    if (names.isEmpty()) return null
    return sharedWords(
        SharedR.string.format_episode_list,
        "count" to names.size,
        "first" to names.first(),
        "middle" to names.getOrElse(1) { "" },
        "last" to names.last(),
    )
}

@Composable
private fun nameOf(grid: GridState, chip: Chip): String = when (chip) {
    Chip.All -> stringResource(SharedR.string.filter_all)
    Chip.NotWatched -> stringResource(SharedR.string.filter_not_watched)
    Chip.InProgress -> stringResource(SharedR.string.filter_in_progress)
    Chip.FinishBy -> finishByLabel(grid.tonight.finishBy)
}

@Composable
internal fun finishByLabel(time: Long?): String {
    if (time == null) return stringResource(SharedR.string.filter_finish_by_any)
    return sharedWords(SharedR.string.filter_finish_by, "time" to clockTime(time))
}

// The plate's facts: a film's year and running time, a show's year, seasons and whether it has a new episode; with a
// time to finish by, when the film or the show's next episode ends.
@Composable
internal fun plateFacts(title: SampleTitle, tonight: Tonight): String {
    val detail = when (title) {
        is SampleTitle.Film -> filmDetail(title, tonight)
        is SampleTitle.Show -> showDetail(title, tonight)
    }
    val year = when (title) {
        is SampleTitle.Film -> title.year
        is SampleTitle.Show -> title.year
    }?.toString()
    if (year == null) return detail
    if (detail.isEmpty()) return year
    return sharedWords(SharedR.string.format_title_meta, "year" to year, "detail" to detail)
}

@Composable
private fun filmDetail(film: SampleTitle.Film, tonight: Tonight): String {
    val length = film.minutes?.let { runningTime(it) } ?: return ""
    val minutes = tonight.finishBy?.let { film.minutesToGo } ?: return length
    return sharedWords(SharedR.string.format_ends_at, "length" to length, "time" to clockTime(tonight.endsAt(minutes)))
}

@Composable
private fun showDetail(show: SampleTitle.Show, tonight: Tonight): String {
    val facts = listOfNotNull(
        show.seasons?.let { sharedWords(SharedR.string.format_season_count, "count" to it) },
        stringResource(SharedR.string.state_new_episode).takeIf { show.newEpisode },
    ).joinToString(" · ")
    val minutes = tonight.finishBy?.let { show.minutesToGo } ?: return facts
    if (facts.isEmpty()) return facts
    return sharedWords(SharedR.string.format_ends_at, "length" to facts, "time" to clockTime(tonight.endsAt(minutes)))
}
