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
import dev.octave.tv.sample.SampleEpisodeFacts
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

// "{length}, ends at 21:52", ending `minutes` from now.
@Composable
internal fun endsAt(length: String, now: Long, minutes: Int): String =
    sharedWords(SharedR.string.format_ends_at, "length" to length, "time" to clockTime(now + minutes * MINUTE_MILLIS))
