package dev.octave.tv.home

import dev.octave.tv.player.KIND_EPISODE
import dev.octave.tv.player.KIND_FILM
import dev.octave.tv.player.PlayAsk
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleKind

// What Select on a card asks to play: the title's own film or episode, at the place the card carries, so playback
// starts where the viewer left it. A card without a place asks the server for it, as a page's Play does. A show's card
// plays its episode, named as the show's page names it: the server takes a film's or an episode's id, never a show's.
internal fun playAsk(card: SampleCard): PlayAsk {
    val episode = card.firstEpisode
    // An episode's own card says where it sits, as a show's says where its first episode does.
    val sits = (card.kind as? SampleKind.Episode)?.episode
    val film = card.kind is SampleKind.Film
    val show = card.kind as? SampleKind.Show
    return PlayAsk(
        title = episode?.name ?: card.title,
        titleId = episode?.id ?: card.id,
        kind = if (film) KIND_FILM else KIND_EPISODE,
        place = card.progress?.watched,
        art = card.art,
        showName = if (show != null) card.title else null,
        seasonNumber = episode?.season ?: sits?.season,
        episodeNumber = episode?.number ?: sits?.number,
        showId = if (show != null) card.id else null,
        versionChoiceOffered = film,
        listedSdr = episode?.inSdr ?: ((card.kind as? SampleKind.Film)?.inSdr == true),
    )
}

// What Start over on Home's lead plays: the same film or resumed episode from 0:00.
internal fun startOverPlayAsk(card: SampleCard): PlayAsk =
    playAsk(card).copy(place = null, fromStart = true)

// What Play on Home's lead plays, from its start: the film, or a show's first episode ready to play. A sample episode,
// which has no id, is asked for by its show's. None for a show whose page couldn't be had or has no episode ready:
// its Play opens the show's page, which says why. A lead from Continue watching resumes where its card is.
internal fun leadPlayAsk(lead: SampleCard): PlayAsk? {
    if (lead.progress != null) return playAsk(lead)
    if (lead.kind is SampleKind.Film) {
        return PlayAsk(lead.title, lead.id, KIND_FILM, fromStart = true, art = lead.art, listedSdr = lead.kind.inSdr)
    }
    val episode = lead.firstEpisode ?: return null
    return PlayAsk(
        lead.title,
        episode.id ?: lead.id,
        KIND_EPISODE,
        fromStart = true,
        art = lead.art,
        seasonNumber = episode.season,
        episodeNumber = episode.number,
        showId = lead.id,
        versionChoiceOffered = false,
        listedSdr = episode.inSdr,
    )
}
