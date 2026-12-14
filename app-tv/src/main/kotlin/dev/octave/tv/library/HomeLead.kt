package dev.octave.tv.library

import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleFirstEpisode
import dev.octave.tv.sample.SampleKind
import dev.octave.tv.sample.episode
import dev.octave.tv.sample.firstReady

// Home's lead with what its Play needs that the lists don't give, from the title's own page: a film's running time,
// and a show's first episode ready to play. None where the page couldn't be had: the lead keeps what its card says.
internal fun leadWithPlay(lead: SampleCard, page: Loaded<TitleData>): SampleCard? = when (val title = page.readyValue()) {
    null -> null
    is TitleData.Film -> filmPlayed(lead, title)
    is TitleData.Show -> {
        val show = title.page
        val at = show.firstReady()
        val episode = at?.let(show::episode)
        val first = episode?.let { SampleFirstEpisode(show.seasons[at.season].number, it.number, it.minutes, it.id) }
        lead.copy(firstEpisode = first)
    }
}

private fun filmPlayed(lead: SampleCard, title: TitleData.Film): SampleCard {
    val kind = lead.kind as? SampleKind.Film ?: return lead
    return lead.copy(kind = kind.copy(minutes = kind.minutes ?: title.page.film.minutes))
}
