package dev.octave.tv.sample

// What a film's or show's page shows beyond its card, whether a server's title or the debug build's invented sample.

// A person in a film's cast or crew, once, with every role. `photo` names a headshot in `sample-art`.
data class SamplePerson(val name: String, val roles: List<String>, val photo: String? = null)

// What jellyscale doesn't serve yet: Sample features, which only a debug build holds (`SampleFeatures`).
data class SampleFilmExtras(
    // In lower case, as the fact line runs them on: "drama", "adventure".
    val genres: List<String>,
    val ageRating: String?,
    val people: List<SamplePerson>,
)

// The pictures a playback can take: the original's, then each lighter one the server offers, heaviest first. A
// Sample feature until jellyscale serves picture steps.
data class SampleQualities(val original: String, val steps: List<Int>)

// What a title's file offers to play, in the server's words, and what plays as the page opens.
data class SampleTracks(
    // The sound tracks; the first plays. None where the file has none.
    val audio: List<String>,
    // The subtitle tracks; none where the file has none.
    val subtitles: List<String>,
    // The subtitle track that starts on, or none for Off.
    val subtitlesOn: Int? = null,
)

data class SampleFilmPage(
    val film: SampleTitle.Film,
    val note: String?,
    val art: SampleArt,
    // None where the server doesn't say what the file offers.
    val tracks: SampleTracks?,
    // Each version's name, the one that plays first. A film with one version has none listed.
    val versions: List<String> = emptyList(),
    val originalTitle: String? = null,
    val extras: SampleFilmExtras? = null,
    // False while the server says the film can't play yet.
    val playable: Boolean = true,
    val qualities: SampleQualities? = null,
)

data class SampleEpisodeFacts(
    val number: Int,
    // None for an episode known by its number alone.
    val title: String?,
    val minutes: Int?,
    val note: String? = null,
    // The still's name in the app's `sample-art` assets.
    val still: String? = null,
    val watched: Boolean = false,
    val place: SampleProgress? = null,
    // Added since the viewer last watched the show.
    val isNew: Boolean = false,
    // The server's id for the episode; none for a sample episode.
    val id: String? = null,
    // False while no version of it is ready to play.
    val ready: Boolean = true,
)

data class SampleSeason(val number: Int, val episodes: List<SampleEpisodeFacts>)

data class SampleShowPage(
    val show: SampleTitle.Show,
    val note: String?,
    val art: SampleArt,
    // None where the server doesn't say.
    val firstYear: Int?,
    // None while it is still running.
    val lastYear: Int?,
    val seasons: List<SampleSeason>,
    // None where the server doesn't say what the episodes offer.
    val tracks: SampleTracks? = null,
    // False where the server gives only the first year, so the page can't say whether it is still running.
    val lastYearKnown: Boolean = true,
    val qualities: SampleQualities? = null,
)


// Where an episode is: its season's place in the show's list and its own in the season's.
data class EpisodeAt(val season: Int, val episode: Int)

// The episode jellyscale names as next: the one under way, else the first not watched, else the first of all.
fun SampleShowPage.nextEpisode(): EpisodeAt {
    episodeWhere { it.place != null && !it.watched }?.let { return it }
    return episodeWhere { !it.watched } ?: EpisodeAt(0, 0)
}

private fun SampleShowPage.episodeWhere(test: (SampleEpisodeFacts) -> Boolean): EpisodeAt? {
    seasons.forEachIndexed { seasonIndex, season ->
        val episode = season.episodes.indexOfFirst(test)
        if (episode >= 0) return EpisodeAt(seasonIndex, episode)
    }
    return null
}

fun SampleShowPage.episode(at: EpisodeAt): SampleEpisodeFacts = seasons[at.season].episodes[at.episode]
