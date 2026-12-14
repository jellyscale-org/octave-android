package dev.octave.tv.home

import dev.octave.tv.player.KIND_EPISODE
import dev.octave.tv.player.KIND_FILM
import dev.octave.tv.player.PlayAsk
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleKind

// What Select on a card asks to play: the title's own film or episode, at the place the card carries, so playback
// starts where the viewer left it. A card without a place asks the server for it, as a page's Play does. A show's card
// plays its episode: the server takes a film's or an episode's id, never a show's.
internal fun playAsk(card: SampleCard): PlayAsk = PlayAsk(
    title = card.title,
    titleId = card.firstEpisode?.id ?: card.id,
    kind = if (card.kind is SampleKind.Film) KIND_FILM else KIND_EPISODE,
    place = card.progress?.watched,
)

// What Play on Home's lead plays, from its start: the film, or a show's first episode ready to play. A sample episode,
// which has no id, is asked for by its show's.
// shortcut: no approved design covers a show lead whose first episode isn't known yet, or has none ready; its Play then
// says "Play" and opens the show's page. Ask the Product Designer once viewers meet it.
internal fun leadPlayAsk(lead: SampleCard): PlayAsk? {
    if (lead.kind is SampleKind.Film) return PlayAsk(lead.title, lead.id, KIND_FILM, fromStart = true, art = lead.art)
    val episode = lead.firstEpisode ?: return null
    return PlayAsk(lead.title, episode.id ?: lead.id, KIND_EPISODE, fromStart = true, art = lead.art)
}
