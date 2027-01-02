package dev.octave.tv.library

import dev.octave.catalog.ContinueEntry
import dev.octave.catalog.listsOnlySdr
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleFirstEpisode
import dev.octave.tv.sample.SampleKind
import dev.octave.tv.sample.SampleProgress

private const val MINUTE_MS = 60_000

// A Continue watching entry as Home's card: a film, or a show carrying the episode to play, each with the viewer's
// place. The place's share and the minutes left are known only where the server gives the length.
internal fun continueCard(entry: ContinueEntry): SampleCard = when (entry) {
    is ContinueEntry.OfFilm -> SampleCard(
        entry.film.name,
        SampleKind.Film(entry.film.year, inSdr = listsOnlySdr(entry.film.pictureFormats)),
        note = null,
        progress = placeOf(entry),
        art = artOf(entry.film.poster, entry.film.widePicture),
        id = entry.film.id,
    )
    is ContinueEntry.OfEpisode -> episodeCard(entry)
}

private fun episodeCard(entry: ContinueEntry.OfEpisode): SampleCard {
    val episode = entry.episode
    // Specials are season 0, as a show's page numbers them.
    val season = if (episode.seasonSpecials) 0 else episode.seasonNumber
    return SampleCard(
        entry.show.name,
        SampleKind.Show(seasons = null, year = entry.show.year),
        note = null,
        progress = placeOf(entry),
        art = artOf(entry.show.poster, entry.show.widePicture),
        id = entry.show.id,
        firstEpisode = SampleFirstEpisode(
            season,
            episode.number,
            minutes = null,
            id = episode.id,
            name = episode.name,
            inSdr = listsOnlySdr(episode.pictureFormats),
        ),
    )
}

// A title at its very start has no place: nothing to draw, and Play rather than Resume.
private fun placeOf(entry: ContinueEntry): SampleProgress = progressOf(entry.lengthMs, entry.positionMs)

internal fun progressOf(lengthMs: Int?, positionMs: Int): SampleProgress {
    val started = positionMs > 0
    val length = lengthMs ?: return SampleProgress(watched = null, minutesLeft = null, started)
    val position = positionMs.coerceIn(0, length)
    val minutesLeft = (length - position + MINUTE_MS / 2) / MINUTE_MS
    val watched = (position.toFloat() / length).takeIf { started }
    return SampleProgress(watched, minutesLeft, started)
}
