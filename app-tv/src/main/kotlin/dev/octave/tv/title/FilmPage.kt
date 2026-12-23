package dev.octave.tv.title

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.octave.tv.home.runningTime
import dev.octave.tv.rememberOpenGate
import dev.octave.tv.sample.SampleFilmPage
import dev.octave.design.R as SharedR

// A film's page: its picture, the title, the fact line and the description, then Play and More;
// Down shows the description whole, the facts and the cast under them. The rail lies over the page, under More's
// menu.
@Composable
internal fun FilmPage(state: FilmPageState, rail: @Composable () -> Unit) {
    AboutFocus(state)
    val about = state.aboutShown
    val film = state.page.film
    TitleBackdrop(film.title, state.page.art, state.scroll, about) {
        PageHeading(film.title, filmMeta(state.page), about)
        if (!about) RestingDescription(state.page.note) { state.descriptionCut = it }
        PageButtons(about) {
            if (state.noVersionPlays) CantPlayPill(state) else FilmPlayButton(state)
            if (state.hasMore) MoreButton(state.more, state.moreButton) { state.focused(FilmSpot.More) }
        }
        if (about) {
            AboutSection(
                film.title,
                PageAbout(state.page.note, state.page.facts),
                state.aboutRequesters,
                onFocused = state::focusedAbout,
            )
        }
    }
    rail()
    MoreMenuLayer(state.more, state.moreButton)
    ReasonMenuLayer(state.why, state.playButton)
}

// Once Down has drawn the description under the buttons, it takes focus, and once Up has drawn the page at rest
// again, Play does; the presses held meanwhile go on to it.
@Composable
private fun AboutFocus(state: FilmPageState) {
    val openGate = rememberOpenGate()
    LaunchedEffect(state.aboutShown) {
        if (!state.aboutShown && !state.leavingAbout) return@LaunchedEffect
        withFrameNanos {}
        if (state.aboutShown) state.aboutRequesters.first().requestFocus() else state.focusAfterAbout()
        openGate()
    }
}

// "Play" with "1 h 43 min, ends at 10:12 PM"; Resume where Continue watching has the film.
@Composable
private fun FilmPlayButton(state: FilmPageState) {
    val resume = state.resume
    val place = state.page.film.place?.takeIf { state.hasPlace }
    val words = if (resume != null) resumeFilmWords(resume.minutesLeft) else filmPlayWords(state)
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
private fun filmPlayWords(state: FilmPageState): PlayWords {
    val film = state.page.film
    val place = film.place?.takeIf { state.hasPlace }
    val version = state.namedVersion
    val minutes = version?.minutes ?: film.minutes
    val now = currentMinute()
    val action = stringResource(if (place != null) SharedR.string.action_resume else SharedR.string.action_play)
    val line = playWords(place?.minutesLeft, minutes, now, spoken = false)
    val spoken = playWords(place?.minutesLeft, minutes, now, spoken = true)
    if (version == null) return PlayWords(action, line, spokenPlay(action, spoken))
    return PlayWords(
        action,
        metaLine(listOfNotNull(version.name, line)),
        spokenPlay(action, spoken?.let { twoFacts(version.name, it) } ?: version.name),
    )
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
