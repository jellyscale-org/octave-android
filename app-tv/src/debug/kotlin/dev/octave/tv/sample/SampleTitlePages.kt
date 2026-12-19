package dev.octave.tv.sample

// What the invented titles' pages show beyond their cards. Only the debug build has it. A title's note and pictures
// are Home's where Home has the title, so the two never disagree.

private val SHOW_TRACKS = SampleTracks(
    audio = listOf("English 5.1, original", "English stereo"),
    subtitles = listOf("English", "English for deaf and hard of hearing"),
)

private val homeCards: List<SampleCard> by lazy { SampleHomeData.cards }

internal fun homeCard(title: String) = homeCards.firstOrNull { it.title == title }

private fun still(number: Int) = "e-saltmarsh-$number.webp"

// The address the sample's facts and stills are said to come from: the design's example, never a real server.
private const val SAMPLE_ADDRESS = "media.example.com"

// Saltmarsh Radio's facts, names alone, as the server gives a cast; nobody is named for directing a show.
private val saltmarshFacts = SampleFacts(
    from = SAMPLE_ADDRESS,
    genres = listOf("Drama"),
    rating = 8.1,
    studio = "Tidewater Television",
    people = listOf(
        SamplePerson("Nell Garrow"),
        SamplePerson("Idris Vane"),
        SamplePerson("Marta Kowal"),
        SamplePerson("Oskar Bell"),
        SamplePerson("Ruth Ellery"),
    ),
)

// Nine Winters North's facts, as a server's TMDB facts would give them, with the headshots and roles the server doesn't
// serve yet. Every person is invented, and their headshots are generated (README).
private val nineWintersFacts = SampleFacts(
    from = SAMPLE_ADDRESS,
    genres = listOf("Drama", "Adventure"),
    rating = 7.6,
    director = "Petra Lind",
    studio = "Northlight Pictures",
    people = listOf(
        SamplePerson("Petra Lind", photo = "h-3.webp", directs = true),
        SamplePerson("Ingrid Hale", listOf("Maren Voss"), "h-1.webp"),
        SamplePerson("Tomas Reyes", listOf("The pilot"), "h-2.webp"),
        SamplePerson("Ama Owusu", listOf("Kari")),
        SamplePerson("Lars Brekke", listOf("Her father"), "h-4.webp"),
        SamplePerson("Sofia Marchetti", listOf("Radio operator"), "h-5.webp"),
        SamplePerson("Jonah Nkemelu", listOf("Erik")),
        SamplePerson("Ola Strand", listOf("Writer"), "h-6.webp"),
    ),
)

private val saltmarshSeasons = listOf(
    SampleSeason(
        1,
        listOf(
            SampleEpisodeFacts(1, "Dead Air", 52, watched = true),
            SampleEpisodeFacts(2, "The Shipping Forecast", 49, watched = true),
            SampleEpisodeFacts(3, "Long Wave", 55, watched = true),
            SampleEpisodeFacts(4, "Static on the Line", 50, watched = true),
            SampleEpisodeFacts(5, "High Water", 53, watched = true),
            SampleEpisodeFacts(6, "Sign-off", 58, watched = true),
        ),
    ),
    SampleSeason(
        2,
        listOf(
            SampleEpisodeFacts(
                1, "Back on Air", 51,
                "The station reopens, and the first caller asks for a song nobody has played in forty years.",
                still(1), watched = true,
            ),
            SampleEpisodeFacts(
                2, "Spring Tide", 53,
                "Flood warnings for the whole coast, and a fisherman who refuses to leave his boat.",
                still(2), watched = true,
            ),
            SampleEpisodeFacts(
                3, "The Lighthouse Keeper", 49,
                "A request line call from the lighthouse, which has been empty since the war.",
                still(3), watched = true,
            ),
            SampleEpisodeFacts(
                4, "The Night Ferry", 54,
                "The night ferry hasn’t run in twenty years. Tonight someone is waiting for it on the slipway.",
                still(4), place = SampleProgress(0.6f, 22),
            ),
            SampleEpisodeFacts(
                5, "Interference", 54,
                "A second signal breaks into the broadcast, on a frequency the station doesn’t own.",
                still(5),
            ),
            SampleEpisodeFacts(
                6, "Last Request", 51,
                "The village gathers round the one wireless that still works, to hear who the last request is for.",
            ),
            SampleEpisodeFacts(7, "Low Pressure", 56, "The storm turns, and the station goes dark for the first time."),
        ),
    ),
    SampleSeason(
        3,
        listOf(
            SampleEpisodeFacts(1, "New Frequency", 55, isNew = true),
            SampleEpisodeFacts(2, "The Second Caller", 52, isNew = true),
        ),
    ),
)

// Films with more than their card says. Every other film starts in English 5.1 with subtitles off.
private val filmDetails: Map<String, (SampleTitle.Film) -> SampleFilmPage> = mapOf(
    "Nine Winters North" to { film ->
        filmPage(
            film,
            tracks = SampleTracks(
                audio = listOf("English 5.1, original", "English stereo", "English, audio description", "French 5.1"),
                subtitles = listOf("English", "English for deaf and hard of hearing", "French"),
            ),
            versions = listOf(
                SampleVersion("4K HDR", "2160p · HDR10 · 62 GB"),
                SampleVersion("1080p", "1080p · SDR · 14 GB"),
            ),
            originalTitle = "Ni vintrar nord",
            note = NINE_WINTERS_NORTH,
            facts = nineWintersFacts,
        )
    },
    "Tape 7" to { film ->
        filmPage(film, tracks = SampleTracks(audio = listOf("English stereo, original"), subtitles = emptyList()))
    },
    "Moth and Meridian" to { film ->
        filmPage(
            film,
            tracks = SampleTracks(
                audio = listOf("Japanese 5.1, original", "English 5.1"),
                subtitles = listOf("English", "French"),
                subtitlesOn = 0,
            ),
            originalTitle = "蛾と子午線",
            note = "Two clockmakers on opposite sides of a river agree on everything but the time.",
        )
    },
    "潮見坂の郵便番号" to { film ->
        filmPage(film, tracks = SampleTracks(audio = listOf("Japanese 5.1, original"), subtitles = listOf("English")))
    },
    LONG_TITLE to { film ->
        filmPage(
            film,
            note = "For one winter the harbour clock of a small northern port runs backwards, an hour lost for every " +
                "hour gone. The harbourmaster's daughter keeps a ledger of what the town gets back: a drowned " +
                "trawler, a burnt chapel, a brother who left for the south and never wrote. By spring she has to " +
                "decide whether to wind it forward again, and what the town will lose a second time if she does.",
        )
    },
)

private const val LONG_TITLE = "The Unabridged and Complete Account of the Winter the Harbour Clock Ran Backwards"

// Longer than Home's summary of it, so the page cuts it and offers More.
private const val NINE_WINTERS_NORTH =
    "A surveyor sent to map an Arctic coastline loses her team, her bearings and nearly her mind over a single " +
        "impossible winter. Told in letters she never sends. Years later her daughter finds them in a sealed tin " +
        "and follows the map north, one letter at a time, to the hut where the last one was written. Between the " +
        "two winters, the coastline she drew has moved, the hut has a new owner, and the pilot who flew her out is " +
        "the only one left who remembers the route."

private val FILM_TRACKS = SampleTracks(
    audio = listOf("English 5.1, original", "English stereo"),
    subtitles = listOf("English", "French"),
)

private fun filmPage(
    film: SampleTitle.Film,
    tracks: SampleTracks = FILM_TRACKS,
    versions: List<SampleVersion> = emptyList(),
    originalTitle: String? = null,
    note: String? = null,
    facts: SampleFacts? = null,
): SampleFilmPage {
    val card = homeCard(film.title)
    val art = SampleArt(wide = card?.art?.wide, poster = film.poster)
    val qualities = SampleFeatures.qualities(film.title)
    return SampleFilmPage(film, note ?: card?.note, art, tracks, versions, originalTitle, facts, qualities = qualities)
}

// A show the sample has no episodes written for: six to a season, each known by its number and running the show's
// usual time, watched as its card says.
private fun numbersOnly(show: SampleTitle.Show, place: EpisodeAt?): List<SampleSeason> =
    (1..show.seasonCount).map { season ->
        val episodes = (1..EPISODES_A_SEASON).map { number ->
            val at = EpisodeAt(season - 1, number - 1)
            val partWayWatched = show.partWay && season == 1 && number <= EPISODES_A_SEASON / 2
            SampleEpisodeFacts(
                number = number,
                title = null,
                minutes = show.episodeMinutes,
                watched = show.watched || partWayWatched || at.isBefore(place),
                place = if (at == place) show.place else null,
                isNew = show.newEpisode && season == show.seasons && number == EPISODES_A_SEASON,
            )
        }
        SampleSeason(season, episodes)
    }

private const val EPISODES_A_SEASON = 6
private const val LATEST_YEAR = 2026

private fun EpisodeAt.isBefore(other: EpisodeAt?): Boolean {
    if (other == null) return false
    if (season != other.season) return season < other.season
    return episode < other.episode
}

// Where a show's card puts the viewer, for the shows whose episode under way Home names.
private val placeEpisodes = mapOf(
    "Harbour Lights" to (EpisodeAt(0, 2) to "Slack Water"),
    "Signal Fires" to (EpisodeAt(0, 5) to "The Last Beacon"),
)

private fun showPage(show: SampleTitle.Show): SampleShowPage {
    val card = homeCard(show.title)
    val art = SampleArt(wide = card?.art?.wide, poster = show.poster)
    if (show.title == "Saltmarsh Radio") {
        val qualities = SampleFeatures.qualities(show.title)
        return SampleShowPage(
            show, card?.note, art, firstYear = 2023, lastYear = null, seasons = saltmarshSeasons,
            tracks = SHOW_TRACKS, qualities = qualities, facts = saltmarshFacts,
            versions = listOf(
                SampleVersion("1080p", "1080p · SDR · 3.1 GB"),
                SampleVersion("720p", "720p · SDR · 1.4 GB"),
            ),
        )
    }
    val named = placeEpisodes[show.title]
    val seasons = numbersOnly(show, named?.first).named(named)
    val firstYear = LATEST_YEAR - show.seasonCount
    // A show with a new episode is still running.
    val lastYear = if (show.newEpisode) null else firstYear + show.seasonCount - 1
    val versions = if (show.title == "The Understudies") understudiesVersions else emptyList()
    return SampleShowPage(show, card?.note, art, firstYear, lastYear, seasons, tracks = SHOW_TRACKS, versions = versions)
}

// A show with nothing under way, in two versions: More stands beside its Play.
private val understudiesVersions = listOf(
    SampleVersion("1080p", "1080p · SDR · 2.2 GB"),
    SampleVersion("720p", "720p · SDR · 1.0 GB"),
)

// Every sample show says how many seasons it has.
private val SampleTitle.Show.seasonCount: Int get() = seasons ?: 0

private fun List<SampleSeason>.named(named: Pair<EpisodeAt, String>?): List<SampleSeason> {
    val (at, title) = named ?: return this
    return mapIndexed { index, season ->
        if (index != at.season) return@mapIndexed season
        season.copy(episodes = season.episodes.mapIndexed { number, episode ->
            if (number == at.episode) episode.copy(title = title) else episode
        })
    }
}

object SampleTitlePages {
    fun film(title: String): SampleFilmPage? {
        val film = SampleGridData.films.firstOrNull { it.title == title } as? SampleTitle.Film ?: return null
        return filmDetails[title]?.invoke(film) ?: filmPage(film)
    }

    fun show(title: String): SampleShowPage? {
        val show = SampleGridData.shows.firstOrNull { it.title == title } as? SampleTitle.Show ?: return null
        return showPage(show)
    }
}
