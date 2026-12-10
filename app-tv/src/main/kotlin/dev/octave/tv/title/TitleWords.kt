package dev.octave.tv.title

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dev.octave.tv.R
import dev.octave.tv.grid.MINUTE_MILLIS
import dev.octave.tv.grid.TonightClock
import dev.octave.tv.home.clockTime
import dev.octave.tv.home.runningTime
import dev.octave.tv.home.spokenTimeLeft
import dev.octave.tv.home.timeLeft
import dev.octave.tv.sample.SampleEpisodeFacts
import dev.octave.tv.sample.SampleShowPage
import dev.octave.tv.sharedWords
import kotlinx.coroutines.delay
import dev.octave.design.R as SharedR

private fun minuteNow(): Long {
    val now = TonightClock.now()
    return now - now % MINUTE_MILLIS
}

// The minute now, on the clock Finish by keeps, moved on at each new minute so that when a title ends stays true.
@Composable
internal fun currentMinute(): Long {
    var now by remember { mutableLongStateOf(minuteNow()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(MINUTE_MILLIS - TonightClock.now() % MINUTE_MILLIS)
            now = minuteNow()
        }
    }
    return now
}

// A length in full words, for a screen reader: "2 hours 28 minutes".
@Composable
internal fun spokenLength(minutes: Int): String {
    val inMinutes = pluralStringResource(R.plurals.a11y_minutes, minutes % 60, minutes % 60)
    if (minutes < 60) return inMinutes
    val hours = pluralStringResource(R.plurals.a11y_hours, minutes / 60, minutes / 60)
    if (minutes % 60 == 0) return hours
    return stringResource(R.string.a11y_hours_minutes_left, hours, inMinutes)
}

@Composable
internal fun twoFacts(first: String, second: String): String = stringResource(R.string.format_two_facts, first, second)

// "2023 to now"; "2019 to 2024"; only the first year where the server gives no more; none where it gives none.
@Composable
internal fun showYears(page: SampleShowPage): String? {
    val first = page.firstYear ?: return null
    if (!page.lastYearKnown) return first.toString()
    val last = page.lastYear ?: return stringResource(R.string.format_years_running, first)
    if (last == first) return first.toString()
    return stringResource(R.string.format_years, first, last)
}

// An episode's title, or "Episode 4" for one known by its number alone.
@Composable
internal fun episodeTitle(facts: SampleEpisodeFacts): String =
    facts.title ?: sharedWords(SharedR.string.format_episode_untitled, "episode" to facts.number.toString())

// "Season 2", or for a season numbered 0, "Specials".
@Composable
internal fun seasonName(number: Int): String {
    if (number == 0) return stringResource(SharedR.string.format_specials)
    return sharedWords(SharedR.string.format_season, "season" to number.toString())
}

// An episode row's one meta line: "Watched"; "22 min left, ends at 21:52"; "New, 54 min"; or its running time.
@Composable
internal fun episodeMeta(facts: SampleEpisodeFacts, now: Long): String {
    if (facts.watched) return stringResource(SharedR.string.state_watched)
    val place = facts.place
    if (place != null) return endsAt(timeLeft(place.minutesLeft), now, place.minutesLeft)
    // Nothing where the running time isn't known.
    val length = facts.minutes?.let { runningTime(it) } ?: return ""
    if (facts.isNew) return sharedWords(SharedR.string.format_new_with_duration, "duration" to length)
    return length
}

// "{length}, ends at 21:52", ending `minutes` from now.
@Composable
internal fun endsAt(length: String, now: Long, minutes: Int): String =
    sharedWords(SharedR.string.format_ends_at, "length" to length, "time" to clockTime(now + minutes * MINUTE_MILLIS))

// A row's name for a screen reader: "4, The Night Ferry, 22 minutes left, ends at 21:52, you stopped here".
@Composable
internal fun spokenEpisode(facts: SampleEpisodeFacts, now: Long): String {
    val start = "${facts.number}, ${episodeTitle(facts)}"
    val place = facts.place
    if (facts.watched || place == null) return listOf(start, episodeMeta(facts, now)).filter { it.isNotEmpty() }.joinToString(", ")
    val left = endsAt(spokenTimeLeft(place.minutesLeft), now, place.minutesLeft)
    return "$start, ${sharedWords(SharedR.string.state_you_stopped_here, "timeLeft" to left)}"
}
