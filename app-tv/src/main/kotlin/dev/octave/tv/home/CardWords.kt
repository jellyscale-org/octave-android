package dev.octave.tv.home

import android.text.format.DateFormat
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dev.octave.design.R as SharedR
import dev.octave.tv.R
import dev.octave.tv.sample.SampleArt
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleKind
import dev.octave.tv.sample.SampleProgress
import dev.octave.tv.sharedWords
import kotlinx.coroutines.delay
import java.util.Date

private const val MINUTE_MILLIS = 60_000L

@Composable
internal fun timeLeft(minutes: Int): String {
    if (minutes < 60) return sharedWords(SharedR.string.format_minutes_left, "minutes" to minutes)
    return sharedWords(SharedR.string.format_hours_minutes_left, "hours" to minutes / 60, "minutes" to minutes % 60)
}

@Composable
internal fun runningTime(minutes: Int): String =
    sharedWords(SharedR.string.format_duration, "hours" to minutes / 60, "minutes" to minutes % 60)

// The clock, moved on at each new minute, so that when a title ends stays true.
@Composable
private fun currentMinute(): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(MINUTE_MILLIS - now % MINUTE_MILLIS)
            now = System.currentTimeMillis()
        }
    }
    return now
}

// A clock time in the device's locale and its 12- or 24-hour setting.
@Composable
internal fun clockTime(at: Long): String = DateFormat.getTimeFormat(LocalContext.current).format(Date(at))

// The time left from the viewer's place, or the running time from the start, and when it ends if started now.
// Nothing where the time left or the running time is not known.
@Composable
internal fun endsAtLine(card: SampleCard): String? {
    val progress = card.progress
    if (progress?.started == true) return progress.minutesLeft?.let { endsAt(timeLeft(it), it) }
    if (progress != null) return progress.minutesLeft?.let { endsAt(runningTime(it), it) }
    val minutes = (card.kind as? SampleKind.Film)?.minutes ?: return null
    return endsAt(runningTime(minutes), minutes)
}

@Composable
private fun endsAt(length: String, minutes: Int): String {
    val ends = clockTime(currentMinute() + minutes * MINUTE_MILLIS)
    return sharedWords(SharedR.string.format_ends_at, "length" to length, "time" to ends)
}

// What the title is, where there is room for words: Home's lead and a large card.
@Composable
internal fun leadLine(card: SampleCard): String = when (val kind = card.kind) {
    is SampleKind.Film -> kindLine(SharedR.string.kind_film, kind.year?.toString())
    is SampleKind.Show -> kindLine(SharedR.string.kind_show, seasons(kind))
    is SampleKind.Episode -> episodeLine(kind)
}

@Composable
private fun kindLine(@StringRes kind: Int, detail: String?): String {
    if (detail == null) return stringResource(kind)
    return stringResource(R.string.format_kind_detail, stringResource(kind), detail)
}

// How many seasons, else the show's year where the server gives only that, else nothing.
@Composable
private fun seasons(show: SampleKind.Show): String? {
    val count = show.seasons ?: return show.year?.toString()
    return sharedWords(SharedR.string.format_season_count, "count" to count)
}

@Composable
private fun episodeLine(kind: SampleKind.Episode): String {
    val episode = kind.episode
    val season = "season" to episode.season.toString()
    val number = "episode" to episode.number.toString()
    val title = episode.title ?: return sharedWords(SharedR.string.format_season_episode, season, number)
    return sharedWords(SharedR.string.format_episode_long, season, number, "title" to title)
}

@Composable
internal fun spokenTimeLeft(minutes: Int): String {
    val minutesLeft = pluralStringResource(R.plurals.a11y_minutes_left, minutes % 60, minutes % 60)
    if (minutes < 60) return minutesLeft
    val hours = pluralStringResource(R.plurals.a11y_hours, minutes / 60, minutes / 60)
    return stringResource(R.string.a11y_hours_minutes_left, hours, minutesLeft)
}

// Whether a card in a row of this shape shows a type card, which a screen reader is told.
private fun hasNoPicture(art: SampleArt, wide: Boolean): Boolean {
    if (art.poster != null) return false
    return !wide || art.wide == null
}

// What a screen reader says for a card, in full words: the title, what it is and the time left from a place.
@Composable
internal fun spokenName(card: SampleCard, wide: Boolean): String {
    val title = if (hasNoPicture(card.art, wide)) {
        sharedWords(SharedR.string.a11y_type_card, "title" to card.title)
    } else {
        card.title
    }
    val kind = when (val kind = card.kind) {
        is SampleKind.Episode ->
            stringResource(R.string.a11y_season_episode, kind.episode.season, kind.episode.number)
        is SampleKind.Film -> kind.year?.toString()
        is SampleKind.Show -> seasons(kind)
    }
    val left = card.progress?.takeIf { it.started }?.minutesLeft?.let { spokenTimeLeft(it) }
    val facts = listOfNotNull(title, kind, left)
    return facts.joinToString(", ")
}

// A card's one line of meta, with a place or without: a film's year or a show's seasons.
@Composable
internal fun metaLine(card: SampleCard): String = when (val kind = card.kind) {
    is SampleKind.Film -> kind.year?.toString().orEmpty()
    is SampleKind.Show -> seasons(kind).orEmpty()
    is SampleKind.Episode -> leadLine(card)
}

// What Select does on a Continue watching card: resumes from the place, or plays a title not yet started.
@StringRes
internal fun continueAction(progress: SampleProgress): Int =
    if (progress.started) SharedR.string.action_resume else SharedR.string.action_play
