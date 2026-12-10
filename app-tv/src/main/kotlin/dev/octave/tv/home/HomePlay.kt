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
    titleId = card.episodeId ?: card.id,
    kind = if (card.kind is SampleKind.Film) KIND_FILM else KIND_EPISODE,
    place = card.progress?.watched,
)
