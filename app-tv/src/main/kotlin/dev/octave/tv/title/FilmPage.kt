package dev.octave.tv.title

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.octave.tv.home.runningTime
import dev.octave.tv.sample.SampleFilmPage
import dev.octave.design.R as SharedR

// A film's page: its picture, the title, the fact line and the description, then Play and More; Down shows the cast and
// details. The rail lies over the page, under More's menu.
@Composable
internal fun FilmPage(state: FilmPageState, rail: @Composable () -> Unit) {
    val film = state.page.film
    val setWatched = LocalSetTitleWatched.current
    SideEffect { state.offersWatched = setWatched != null }
    TitleBackdrop(film.title, state.page.art, state.rows) { widest, opened, lettering ->
        PageWords(film.title, filmMeta(state.page), state.rows, widest, opened, lettering)
        PageButtons {
            if (state.noVersionPlays) CantPlayPill(state) else FilmPlayButton(state)
            if (state.hasStartOver) {
                val startOverLabel = stringResource(SharedR.string.action_start_over)
                RoundButton(
                    icon = SharedR.drawable.ic_start_over,
                    caption = startOverLabel,
                    spoken = startOverLabel,
                    requester = state.startOverButton,
                    onFocused = { state.focused(FilmSpot.StartOver) },
                    onClick = state::startOver,
                )
            }
            if (setWatched != null) FilmWatchedButton(state, setWatched)
            MoreButton(state.more, state.moreButton) { state.focused(FilmSpot.More) }
        }
    }
    RowsFocus(state.rows)
    rail()
    MoreMenuLayer(state.more, state.moreButton)
    ReasonMenuLayer(state.why, state.playButton)
}

// "Play" with "1 h 43 min, ends at 10:12 PM"; Resume where Continue watching has the film.
@Composable
private fun FilmPlayButton(state: FilmPageState) {
    val resume = state.resume
    val place = state.page.film.place?.takeIf { state.hasPlace }
    // A picture limit is said in the place of the version's name.
    val limit = keptLimitName()
    val version = limit ?: state.namedVersion?.name
    val named = if (resume != null) resumeFilmWords(resume.minutesLeft, version) else filmPlayWords(state, version)
    val words = named.wholeParts(limit)
    PlayButton(
        words.action,
        words.line,
        words.spoken,
        resume?.watched ?: place?.watched,
        state.playButton,
        Modifier,
        onFocused = { state.focused(FilmSpot.Play) },
        onClick = state::playFromPlay,
    )
}

// "Play" over "1 h 43 min, ends at 10:12 PM"; where a version can't play on this TV, the line names the one Play
// takes: "1080p · 1 h 43 min, ends at 10:12 PM".
@Composable
private fun filmPlayWords(state: FilmPageState, lead: String?): PlayWords {
    val film = state.page.film
    val place = film.place?.takeIf { state.hasPlace }
    val minutes = state.namedVersion?.minutes ?: film.minutes
    val now = currentMinute()
    val action = stringResource(if (place != null) SharedR.string.action_resume else SharedR.string.action_play)
    val line = playWords(place?.minutesLeft, minutes, now, spoken = false)
    val spoken = playWords(place?.minutesLeft, minutes, now, spoken = true)
    return namedPlayWords(action, lead, line, spoken)
}

// From the start, the running time and when it ends: "1 h 43 min, ends at 10:12 PM"; from a place, its own words.
@Composable
internal fun playWords(minutesLeft: Int?, minutes: Int?, now: Long, spoken: Boolean): String? {
    if (minutesLeft == null && minutes != null) {
        val length = if (spoken) spokenLength(minutes) else runningTime(minutes)
        return endsAt(length, now, minutes)
    }
    if (spoken) return spokenPlayLine(minutesLeft, minutes, now)
    return playLine(minutesLeft, minutes, now)
}

// The meta line, "Drama, Adventure · 2021": the genres, then the year, each where reported; none where neither is. Play
// carries the running time.
@Composable
private fun filmMeta(page: SampleFilmPage): String? = metaLine(
    listOfNotNull(genreWords(page.facts?.genres), page.film.year?.toString()),
)
