package dev.octave.tv.sample

// What a film's or show's page shows beyond its card, whether a server's title or the debug build's invented sample.

// A person in a film's cast or crew, once: whether they directed it, and their other roles, such as a character's
// name. The server names people alone; `photo`, a headshot in `sample-art`, and `roles` are the debug build's.
data class SamplePerson(
    val name: String,
    val roles: List<String> = emptyList(),
    val photo: String? = null,
    val directs: Boolean = false,
    val creates: Boolean = false,
)

// The facts a server takes from TMDB, each plain text and only where it has one; the description is the page's note.
// `from` is the address they come from, which the page names under them.
data class SampleFacts(
    val from: String,
    val genres: List<String> = emptyList(),
    val director: String? = null,
    val creator: String? = null,
    val studio: String? = null,
    // The director or creator first, where named, then the cast.
    val people: List<SamplePerson> = emptyList(),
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

// A version of a title: its name ("4K HDR"), what it holds ("2160p · HDR10 · 62 GB") where that is known, and the
// server's id, none for a sample's.
data class SampleVersion(
    val name: String,
    val facts: String? = null,
    val id: String? = null,
    val minutes: Int? = null,
    // Whether the server says this version plays on this TV; null where it hasn't said.
    val playsHere: Boolean? = null,
    val inSdr: Boolean = false,
)

// Whether these versions are all listed in SDR, so that whichever plays doesn't turn the TV to HDR.
fun List<SampleVersion>.allInSdr(): Boolean = isNotEmpty() && all { it.inSdr }

data class SampleFilmPage(
    val film: SampleTitle.Film,
    val note: String?,
    val art: SampleArt,
    // None where the server doesn't say what the file offers.
    val tracks: SampleTracks?,
    // Each version, the one that plays first first. A film with one version may list none.
    val versions: List<SampleVersion> = emptyList(),
    val originalTitle: String? = null,
    // None where the server gives no facts from TMDB.
    val facts: SampleFacts? = null,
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
    // The still's path on the server, or its name in the debug build's `sample-art` assets.
    val still: String? = null,
    val watched: Boolean = false,
    val place: SampleProgress? = null,
    // Added since the viewer last watched the show.
    val isNew: Boolean = false,
    // The server's id for the episode; none for a sample episode.
    val id: String? = null,
    // False while no version of it is ready to play.
    val ready: Boolean = true,
    // As on a film's card.
    val inSdr: Boolean = false,
)

// `name` is the season's own name where the server gives one ("The Last Winter").
data class SampleSeason(
    val number: Int,
    val episodes: List<SampleEpisodeFacts>,
    val name: String? = null,
    val id: String? = null,
)

// The server's next episode to play or resume for a show, paired with the viewer's progress in it.
data class SampleContinue(
    val episode: SampleFirstEpisode,
    val progress: SampleProgress,
)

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
    // The versions of the episode Play plays; with two or more, More offers them.
    val versions: List<SampleVersion> = emptyList(),
    // Where the episodes' stills and descriptions come from; none where the server gives neither.
    val facts: SampleFacts? = null,
    // The episode the server says to carry on with, whether or not the show is in Continue watching.
    val continueEpisode: SampleContinue? = null,
)

// Where an episode is: its season's place in the show's list and its own in the season's.
data class EpisodeAt(val season: Int, val episode: Int)

// The episode jellyscale names as next: the one under way, else the first not watched, else the first of all.
fun SampleShowPage.nextEpisode(): EpisodeAt {
    episodeWhere { it.place != null && !it.watched }?.let { return it }
    return episodeWhere { !it.watched } ?: EpisodeAt(0, 0)
}

// True when the show has at least one regular episode (season > 0) and every regular episode is watched.
fun SampleShowPage.allRegularEpisodesWatched(): Boolean {
    val regular = seasons.filter { it.number > 0 }.flatMap { it.episodes }
    return regular.isNotEmpty() && regular.all { it.watched }
}

// True when the season has at least one episode and every episode in it is watched.
fun SampleSeason.allWatched(): Boolean = episodes.isNotEmpty() && episodes.all { it.watched }

// The first episode ready to play, season by season; none where none is.
fun SampleShowPage.firstReady(): EpisodeAt? = episodeWhere { it.ready }

private fun SampleShowPage.episodeWhere(test: (SampleEpisodeFacts) -> Boolean): EpisodeAt? {
    seasons.forEachIndexed { seasonIndex, season ->
        val episode = season.episodes.indexOfFirst(test)
        if (episode >= 0) return EpisodeAt(seasonIndex, episode)
    }
    return null
}

fun SampleShowPage.episode(at: EpisodeAt): SampleEpisodeFacts = seasons[at.season].episodes[at.episode]
