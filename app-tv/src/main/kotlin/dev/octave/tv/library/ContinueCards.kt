package dev.octave.tv.library

import dev.octave.catalog.ContinueEntry
import dev.octave.tv.sample.SampleArt
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleFirstEpisode
import dev.octave.tv.sample.SampleKind
import dev.octave.tv.sample.SampleProgress

private const val MINUTE_MS = 60_000

// A Continue watching entry as Home's card: a film, or a show carrying the episode to play, each with the viewer's
// place. The place's share and the minutes left are known only where the server gives the length.
// shortcut: an episode the server gives no number is left out, since nothing yet words where it sits; show it once
// Resume and its card name an unnumbered episode.
internal fun continueCard(entry: ContinueEntry): SampleCard? = when (entry) {
    is ContinueEntry.OfFilm -> SampleCard(
        entry.film.name,
        SampleKind.Film(entry.film.year),
        note = null,
        progress = placeOf(entry),
        art = SampleArt(poster = entry.film.poster, wide = wideName(entry.film.widePicture)),
        id = entry.film.id,
    )
    is ContinueEntry.OfEpisode -> episodeCard(entry)
}

private fun episodeCard(entry: ContinueEntry.OfEpisode): SampleCard? {
    val episode = entry.episode
    val number = episode.number ?: return null
    // Specials are season 0, as a show's page numbers them.
    val season = if (episode.seasonSpecials) 0 else episode.seasonNumber
    return SampleCard(
        entry.show.name,
        SampleKind.Show(seasons = null, year = entry.show.year),
        note = null,
        progress = placeOf(entry),
        art = SampleArt(poster = entry.show.poster, wide = wideName(entry.show.widePicture)),
        id = entry.show.id,
        firstEpisode = SampleFirstEpisode(season, number, minutes = null, id = episode.id, name = episode.name),
    )
}

private fun placeOf(entry: ContinueEntry): SampleProgress {
    val length = entry.lengthMs ?: return SampleProgress(watched = null, minutesLeft = null)
    val position = entry.positionMs.coerceIn(0, length)
    val minutesLeft = (length - position + MINUTE_MS / 2) / MINUTE_MS
    return SampleProgress(position.toFloat() / length, minutesLeft)
}
