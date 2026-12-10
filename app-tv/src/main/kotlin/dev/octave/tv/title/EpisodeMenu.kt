package dev.octave.tv.title

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.octave.tv.KeyGate
import dev.octave.tv.home.runningTime
import dev.octave.tv.player.KIND_EPISODE
import dev.octave.tv.player.PlayAsk
import dev.octave.tv.sample.EpisodeAt
import dev.octave.tv.sample.SampleArt
import dev.octave.tv.sample.SampleFilmPage
import dev.octave.tv.sample.SampleTitle
import dev.octave.tv.sample.episode
import dev.octave.tv.sharedWords
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.capLineBelow
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

// An episode under way: its place, unless the server says it is watched. Marking it on this page keeps its place.
private fun ShowPageState.placeOf(at: EpisodeAt) = page.episode(at).let { facts -> facts.place?.takeIf { !facts.watched } }

// The episode menu (the TV supplement, SP12): Play or Resume first, then the title menu's other items in their
// order, each where it applies, then Episode page.
internal fun episodeActions(state: ShowPageState, at: EpisodeAt): List<SheetAction> {
    val underWay = state.placeOf(at) != null
    return listOfNotNull(
        if (underWay) SheetAction.Resume else SheetAction.Play,
        if (state.isWatched(at)) SheetAction.MarkNotWatched else SheetAction.MarkWatched,
        SheetAction.StartOver.takeIf { underWay },
        SheetAction.EpisodePage,
    )
}

// Plays an episode from the viewer's place where it is under way and `fromPlace` asks for it, else from the start.
// From the server, its place for the viewer, unless `fromPlace` is off.
internal fun playShowEpisode(state: ShowPageState, at: EpisodeAt, fromPlace: Boolean) {
    val facts = state.page.episode(at)
    val watched = state.placeOf(at)?.watched?.takeIf { fromPlace }
    val title = facts.title ?: state.page.show.title
    val ask = PlayAsk(
        title,
        episodeId(state, at),
        KIND_EPISODE,
        watched,
        fromStart = !fromPlace,
        art = state.page.art,
        showName = state.page.show.title,
    )
    state.play(ask)
}

// The server's id, or for a sample episode one made from where it is.
private fun episodeId(state: ShowPageState, at: EpisodeAt): String =
    state.page.episode(at).id ?: "${state.page.show.id}/${at.season}/${at.episode}"

// Acts on the item chosen in the episode menu. Marking changes the row at once, says so, and the menu then offers
// the opposite, focused.
internal fun actOnEpisode(state: ShowPageState, action: SheetAction) {
    val at = state.menuFor ?: return
    when (action) {
        SheetAction.Play, SheetAction.Resume -> playClosing(state, at, fromPlace = true)
        SheetAction.StartOver -> playClosing(state, at, fromPlace = false)
        SheetAction.MarkWatched, SheetAction.MarkNotWatched -> markFromMenu(state, at, action)
        SheetAction.EpisodePage -> {
            state.episodeMenu.close()
            state.openEpisodePage(at, state.menuName)
        }
    }
}

// A row's accessibility action: what the menu's item does, with no menu open.
internal fun actFromRow(state: ShowPageState, at: EpisodeAt, name: String, action: SheetAction) {
    when (action) {
        SheetAction.Play, SheetAction.Resume -> state.playEpisode(at, fromPlace = true)
        SheetAction.StartOver -> state.playEpisode(at, fromPlace = false)
        SheetAction.MarkWatched, SheetAction.MarkNotWatched -> markAndSay(state, at, action == SheetAction.MarkWatched)
        SheetAction.EpisodePage -> state.openEpisodePage(at, name)
    }
}

internal fun markAndSay(state: ShowPageState, at: EpisodeAt, watched: Boolean) {
    state.mark(at, watched)
    state.toast.show(if (watched) SharedR.string.toast_marked_watched else SharedR.string.toast_marked_not_watched)
}

private fun playClosing(state: ShowPageState, at: EpisodeAt, fromPlace: Boolean) {
    state.closeEpisodeMenu()
    state.playEpisode(at, fromPlace)
}

private fun markFromMenu(state: ShowPageState, at: EpisodeAt, action: SheetAction) {
    val watched = action == SheetAction.MarkWatched
    markAndSay(state, at, watched)
    val opposite = if (watched) SheetAction.MarkNotWatched else SheetAction.MarkWatched
    state.episodeMenu.show(episodeActions(state, at), focus = opposite)
}

// An episode's page, laid out as a film's (the TV supplement, EP1): the episode's still, or the show's picture where
// it has none, else the show's poster; the show's choices; its watched button marking the row too.
internal fun episodePageFor(state: ShowPageState, at: EpisodeAt, gate: KeyGate, name: String): FilmPageState {
    val page = state.page
    val facts = page.episode(at)
    val film = SampleTitle.Film(
        title = name,
        year = null,
        minutes = facts.minutes,
        watched = state.isWatched(at),
        place = facts.place,
        id = episodeId(state, at),
    )
    val art = SampleArt(wide = facts.still ?: page.art.wide, poster = page.art.poster)
    val shown = SampleFilmPage(film, facts.note, art, page.tracks, qualities = page.qualities)
    val number = page.seasons[at.season].number
    val episode = EpisodeOf(page.show.title, number, facts.number)
    return FilmPageState(shown, gate, state.play, episode) { watched -> state.mark(at, watched) }
}

// The menu by holding Select on a row, the Menu key or a row's accessibility action: which episode it is, its name,
// its running time and when it ends, its whole description, then its actions.
@Composable
internal fun EpisodeMenuSheet(state: ShowPageState) {
    val at = state.menuFor
    val facts = at?.let { state.page.episode(it) }
    val number = at?.let { state.page.seasons[it.season].number } ?: 0
    val kicker = facts?.let { episodeKicker(number, it.number) }
    val now = currentMinute()
    val left = at?.let { state.placeOfMinutes(it) }
    val length = facts?.minutes?.let { minutes -> endsAt(runningTime(minutes), now, left ?: minutes) }
    ActionSheetLayer(
        state.episodeMenu,
        heading = state.menuName,
        kicker = kicker,
        width = WIDE_SHEET,
        underHeading = length,
        // Clear space before the actions, so no ring touches the words.
        header = {
            facts?.note?.let {
                val body = OctaveType.body
                val placed = Modifier.padding(bottom = Tokens.sysSpaceL.tvDp).capLineBelow(0.dp, body)
                OctaveText(it, body, placed, OctaveColors.textPrimary)
            }
        },
        onAction = { actOnEpisode(state, it) },
    )
}

private fun ShowPageState.placeOfMinutes(at: EpisodeAt): Int? = placeOf(at)?.minutesLeft

// "Season 2, episode 6"; a special's is "Specials, Episode 2".
@Composable
private fun episodeKicker(season: Int, episode: Int): String {
    if (season == 0) {
        val numbered = sharedWords(SharedR.string.format_episode_untitled, "episode" to episode.toString())
        return twoFacts(stringResource(SharedR.string.format_specials), numbered)
    }
    return sharedWords(
        SharedR.string.format_season_episode,
        "season" to season.toString(),
        "episode" to episode.toString(),
    )
}
