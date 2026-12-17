package dev.octave.tv.title

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.octave.tv.home.runningTime
import dev.octave.tv.rememberOpenGate
import dev.octave.tv.sharedWords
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
        val facts = state.page.facts
        PageHeading(film.title, filmFacts(state), about, facts?.rating, facts?.genres.orEmpty())
        if (!about) RestingDescription(state.page.note) { state.descriptionCut = it }
        PageButtons(about, hasDescriptionAbove = state.page.note != null) {
            FilmPlayButton(state)
            if (state.hasMore) MoreButton(state.more, state.moreButton) { state.focused(FilmSpot.More) }
        }
        if (about) {
            val offset = aboutStopOffset()
            AboutSection(
                film.title,
                PageAbout(state.page.note, state.page.facts),
                state.about,
                onFocused = { state.focused(FilmSpot.About) },
                onStops = { stops -> state.aboutStops = stops.map { it + offset } },
            )
        }
    }
    rail()
    MoreMenuLayer(state.more, state.moreButton)
}

// Once Down has drawn the description under the buttons, it takes focus, and once Up has drawn the page at rest
// again, Play does; the presses held meanwhile go on to it.
@Composable
private fun AboutFocus(state: FilmPageState) {
    val openGate = rememberOpenGate()
    LaunchedEffect(state.aboutShown) {
        if (!state.aboutShown && !state.leavingAbout) return@LaunchedEffect
        withFrameNanos {}
        if (state.aboutShown) state.about.requestFocus() else state.focusAfterAbout()
        openGate()
    }
}

// "Play" with "1 h 43 min, ends at 10:12 PM"; Resume with its place once the release that shows places comes.
@Composable
private fun FilmPlayButton(state: FilmPageState) {
    val film = state.page.film
    val place = film.place?.takeIf { state.hasPlace }
    val now = currentMinute()
    val action = stringResource(if (place != null) SharedR.string.action_resume else SharedR.string.action_play)
    PlayButton(
        action,
        playWords(place?.minutesLeft, film.minutes, now, spoken = false),
        spokenPlay(action, playWords(place?.minutesLeft, film.minutes, now, spoken = true)),
        place?.watched,
        state.playButton,
        Modifier,
        onFocused = { state.focused(FilmSpot.Play) },
        onClick = state::playFromPlay,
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

// "Film · 2022 · 1 h 43 min": the kind, the year and the running time, each where reported. The genres are the chips
// under it.
@Composable
private fun filmFacts(state: FilmPageState): String {
    val film = state.page.film
    val facts = listOfNotNull(
        sharedWords(SharedR.string.kind_film),
        film.year?.toString(),
        film.minutes?.let { runningTime(it) },
    )
    return facts.reduce { first, rest -> factPair(first, rest) }
}
