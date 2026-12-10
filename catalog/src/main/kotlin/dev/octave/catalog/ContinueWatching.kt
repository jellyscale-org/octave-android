package dev.octave.catalog

import dev.octave.contract.ContinueWatchingEntry
import dev.octave.contract.Episode
import dev.octave.contract.Film
import dev.octave.contract.Show
import dev.octave.contract.decodeContinueWatching

/** One thing the viewer can carry on with: a film, or a show and the episode to play. */
sealed interface ContinueEntry {
    /** Where Play starts. */
    val positionMs: Int

    /** The length on the same clock; null when unknown, and then no progress is drawn. */
    val lengthMs: Int?

    data class OfFilm(val film: Film, override val positionMs: Int, override val lengthMs: Int?) : ContinueEntry

    data class OfEpisode(
        val show: Show,
        val episode: Episode,
        override val positionMs: Int,
        override val lengthMs: Int?,
    ) : ContinueEntry
}

/** One page of Continue watching; [next] is null at the end of the list. */
data class ContinuePage(val entries: List<ContinueEntry>, val next: String?)

internal fun decodeContinuePage(body: String): ContinuePage {
    val answer = decodeContinueWatching(body)
    return ContinuePage(answer.entries.mapNotNull(::entryOf), answer.next)
}

// An entry that names neither a film nor a show with its episode has nothing to play, so it is left out.
private fun entryOf(entry: ContinueWatchingEntry): ContinueEntry? {
    val length = entry.lengthMs?.takeIf { it > 0 }
    val film = entry.film
    if (film != null) return ContinueEntry.OfFilm(film, entry.positionMs, length)
    val show = entry.show ?: return null
    val episode = entry.episode ?: return null
    return ContinueEntry.OfEpisode(show, episode, entry.positionMs, length)
}
