package dev.octave.tv.player

import dev.octave.catalog.listsOnlySdr
import dev.octave.contract.Episode
import dev.octave.contract.Season
import dev.octave.contract.ShowDetails
import dev.octave.tv.sample.SampleArt

// The episode that follows the one playing now.
internal data class NextEpisode(
    val id: String,
    val showId: String,
    val showName: String,
    // 0 for specials, matching how show pages number them.
    val seasonNumber: Int,
    val seasonSpecials: Boolean,
    val episodeNumber: Int?,
    val title: String?,
    val still: String? = null,
    val inSdr: Boolean = false,
)

// Temporary client-side rule until the server reports the next episode.
// Returns only the very next episode of the show, never offering a special after a regular episode and never skipping
// past an episode that is not ready or an empty season.
internal fun nextEpisodeAfter(show: ShowDetails, currentEpisodeId: String): NextEpisode? {
    val (currentSeason, currentIndex) = findEpisode(show.seasons, currentEpisodeId) ?: return null
    val next = candidateAfter(show.seasons, currentSeason, currentIndex) ?: return null
    if (!next.episode.ready) return null
    val season = next.season
    return NextEpisode(
        id = next.episode.id,
        showId = show.id,
        showName = show.name,
        seasonNumber = if (season.specials) 0 else season.number,
        seasonSpecials = season.specials,
        episodeNumber = next.episode.number,
        title = next.episode.name,
        inSdr = listsOnlySdr(next.episode.pictureFormats),
    )
}

internal fun NextEpisode.toPlayAsk(art: SampleArt, episodesWithoutPress: Int): PlayAsk = PlayAsk(
    title = title ?: showName,
    titleId = id,
    kind = KIND_EPISODE,
    fromStart = true,
    art = art,
    showName = showName,
    seasonNumber = seasonNumber,
    episodeNumber = episodeNumber,
    showId = showId,
    versionChoiceOffered = false,
    listedSdr = inSdr,
    episodesWithoutPress = episodesWithoutPress,
)

private data class LocatedEpisode(val season: Season, val episode: Episode)

private fun findEpisode(seasons: List<Season>, episodeId: String): Pair<Season, Int>? {
    for (season in seasons) {
        val index = season.episodes.indexOfFirst { it.id == episodeId }
        if (index >= 0) return season to index
    }
    return null
}

private fun candidateAfter(seasons: List<Season>, currentSeason: Season, currentIndex: Int): LocatedEpisode? {
    currentSeason.episodes.getOrNull(currentIndex + 1)?.let { return LocatedEpisode(currentSeason, it) }
    if (currentSeason.specials) return null
    val regularSeasons = seasons.filterNot { it.specials }.sortedBy { it.number }
    val seasonIndex = regularSeasons.indexOfFirst { it.id == currentSeason.id }
    if (seasonIndex < 0) return null
    val nextSeason = regularSeasons.getOrNull(seasonIndex + 1) ?: return null
    val firstEpisode = nextSeason.episodes.firstOrNull() ?: return null
    return LocatedEpisode(nextSeason, firstEpisode)
}
