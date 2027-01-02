package dev.octave.tv.library

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleFirstEpisode
import dev.octave.tv.sample.SampleKind
import dev.octave.tv.sample.allInSdr
import dev.octave.tv.sample.episode
import dev.octave.tv.sample.firstReady
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// How many of the newest titles Home asks about, in order, for a lead that plays.
private const val LEAD_TRIES = 3

// Home's lead, with what its Play needs from the title's page: the newest of the first `LEAD_TRIES` recently added
// that plays, a film or a show with a first episode ready. A page refused, or not answered in time, ends the search:
// that title leads as its card has it, a film playing by its id and a show opening its page. Where none of them
// plays, the newest leads, and its Play opens its page. None where there are no titles.
// shortcut: the pages are asked one after another, so a server that never answers makes Home wait for each in turn;
// ask them together if viewers meet it.
internal fun chooseLead(recent: List<SampleCard>, page: (String) -> Loaded<TitleData>): SampleCard? {
    val tried = recent.take(LEAD_TRIES)
    for (card in tried) {
        val played = leadWithPlay(card, page(card.id)) ?: return card
        if (played.kind is SampleKind.Film || played.firstEpisode != null) return played
    }
    return tried.firstOrNull()
}

// Home's lead, chosen from `recent`'s pages: at once from a library at hand, else Loading until they have answered.
@Composable
internal fun rememberLead(library: Library, recent: List<SampleCard>): Loaded<SampleCard?> {
    val lead = remember(library, recent) {
        val atOnce = if (library.atHand) Loaded.Ready(chooseLead(recent, library::title)) else Loaded.Loading
        mutableStateOf<Loaded<SampleCard?>>(atOnce)
    }
    LaunchedEffect(lead) {
        if (lead.value != Loaded.Loading) return@LaunchedEffect
        lead.value = Loaded.Ready(withContext(Dispatchers.IO) { chooseLead(recent, library::title) })
    }
    return lead.value
}

// The lead with what its Play needs that the lists don't give, from the title's own page: a film's running time,
// and a show's first episode ready to play. None where the page couldn't be had.
private fun leadWithPlay(lead: SampleCard, page: Loaded<TitleData>): SampleCard? = when (val title = page.readyValue()) {
    null -> null
    is TitleData.Film -> filmPlayed(lead, title)
    is TitleData.Show -> {
        val show = title.page
        val at = show.firstReady()
        val episode = at?.let(show::episode)
        val first = episode?.let {
            SampleFirstEpisode(show.seasons[at.season].number, it.number, it.minutes, it.id, inSdr = it.inSdr)
        }
        lead.copy(firstEpisode = first)
    }
}

private fun filmPlayed(lead: SampleCard, title: TitleData.Film): SampleCard {
    val kind = lead.kind as? SampleKind.Film ?: return lead
    val minutes = kind.minutes ?: title.page.film.minutes
    return lead.copy(kind = kind.copy(minutes = minutes, inSdr = title.page.versions.allInSdr()))
}
