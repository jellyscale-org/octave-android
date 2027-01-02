package dev.octave.tv.library

import android.content.res.AssetManager
import dev.octave.catalog.Catalog
import dev.octave.catalog.CatalogOrder
import dev.octave.catalog.CatalogRequest
import dev.octave.catalog.CatalogResult
import dev.octave.catalog.CatalogSort
import dev.octave.catalog.PictureMark
import dev.octave.catalog.TitleDetails
import dev.octave.catalog.listsOnlySdr
import dev.octave.catalog.pictureMarkOf
import dev.octave.catalog.pictureSize
import dev.octave.contract.Action
import dev.octave.contract.DeviceStatement
import dev.octave.contract.Film
import dev.octave.contract.FilmDetails
import dev.octave.contract.LanguagePreferences
import dev.octave.contract.SearchEntry
import dev.octave.contract.Season
import dev.octave.contract.Show
import dev.octave.contract.ShowContinueEpisode
import dev.octave.contract.ShowDetails
import dev.octave.contract.Track
import dev.octave.contract.UnconvertedPicturesRequest
import dev.octave.contract.Version
import dev.octave.contract.WidePicture
import dev.octave.contract.audioLanguage
import dev.octave.contract.wantsSubtitles
import dev.octave.design.R as SharedR
import dev.octave.session.SignedInServer
import dev.octave.tv.localeOf
import dev.octave.tv.pictures.LARGEST_PICTURE_PIXELS
import dev.octave.tv.pictures.NoPictures
import dev.octave.tv.pictures.PictureSource
import dev.octave.tv.sample.SampleArt
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleContinue
import dev.octave.tv.sample.SampleEpisodeFacts
import dev.octave.tv.sample.SampleFilmPage
import dev.octave.tv.sample.SampleFirstEpisode
import dev.octave.tv.sample.SampleKind
import dev.octave.tv.sample.SampleRow
import dev.octave.tv.sample.SampleSeason
import dev.octave.tv.sample.SampleShowPage
import dev.octave.tv.sample.SampleTitle
import dev.octave.tv.sample.SampleTracks
import dev.octave.tv.sample.SampleVersion
import java.util.Locale
import java.util.concurrent.CompletableFuture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor

private val newestFirst = CatalogRequest(sort = CatalogSort.ADDED, order = CatalogOrder.DESC)

// How many of the newest films, and of the newest shows, Recently added holds.
private const val RECENTLY_ADDED_EACH = 12

private const val MINUTE_MS = 60_000

// How many titles one page of a search asks for.
private const val SEARCH_PAGE_SIZE = 60

// The server's titles, through the Catalog library and so through the one client the app shell gives it, and their
// pictures from `posters`. Only what the server reports is shown: it serves no notes, watched state or running times in
// its lists. `address` is the signed-in server's, as a viewer reads it, which a page names under the facts it takes
// from TMDB; without one the page shows none of them.
internal class CatalogLibrary(
    private val catalog: Catalog,
    override val plays: Plays = Plays.Nothing,
    private val address: () -> String? = { null },
    private val accounts: (SignedInServer) -> Library? = { null },
    private val device: (() -> DeviceStatement)? = null,
    private val languages: (suspend () -> LanguagePreferences?)? = null,
    private val posters: PictureSource = NoPictures,
) : Library {
    override val atHand = false

    override fun ofAccount(account: SignedInServer): Library? = accounts(account)

    // Recently added: the newest films, then the newest shows, asked for in parallel so Home waits for the slower
    // of the two instead of their sum.
    // shortcut: the lists don't say when each title was added, so films and shows can't share one order, and the row
    // says no order; merge them once the server gives one.
    override fun home(): Loaded<List<SampleRow>> {
        val newest = newestFirst.copy(limit = RECENTLY_ADDED_EACH)
        val filmsFuture = CompletableFuture.supplyAsync(
            { catalog.filmPage(newest).loaded { page -> page.films.map(::filmCard) } },
            Dispatchers.IO.asExecutor(),
        )
        val shows = catalog.showPage(newest).loaded { page -> page.shows.map(::showCard) }
        val films = filmsFuture.join()
        listOf(films, shows).firstNotNullOfOrNull { it as? Loaded.Problem }?.let { return it }
        val recent = films.readyValue().orEmpty() + shows.readyValue().orEmpty()
        if (recent.isEmpty()) return Loaded.Ready(emptyList())
        return Loaded.Ready(listOf(SampleRow(SharedR.string.heading_recently_added, wide = false, cards = recent)))
    }

    // The first page of the viewer's Continue watching.
    // shortcut: only the first page, of at most 60, is asked for, so a title past it shows Play on its page; ask for
    // the next pages once viewers carry on with more.
    override fun continueWatching(): Loaded<List<SampleCard>> =
        catalog.continueWatchingPage().loaded { page -> page.entries.map(::continueCard) }

    override fun removeFromContinueWatching(titleId: String): Loaded<Unit> =
        catalog.removeFromContinueWatching(titleId).loaded { }

    override fun setTitleWatched(titleId: String, watched: Boolean): Loaded<Unit> =
        catalog.setTitleWatched(titleId, watched).loaded { }

    override fun filmGenres(): List<String> = (catalog.filmFilters() as? CatalogResult.Ok)?.value?.genres.orEmpty()

    override fun showGenres(): List<String> = (catalog.showFilters() as? CatalogResult.Ok)?.value?.genres.orEmpty()

    override fun genreCandidates(profileKey: String): List<String> {
        val filmGenres = filmGenres()
        val showGenres = showGenres()
        if (filmGenres.isEmpty() && showGenres.isEmpty()) return emptyList()
        return mergeAndShuffleGenres(filmGenres, showGenres, profileKey, currentLocalDayKey())
    }

    override fun genreRow(genre: String, excludedIds: Set<String>, profileKey: String): SampleRow? {
        val request = newestFirst.copy(limit = GENRE_SOURCE_LIMIT, genre = genre, watched = false)
        val films = catalog.filmPage(request) as? CatalogResult.Ok ?: return null
        val shows = catalog.showPage(request) as? CatalogResult.Ok ?: return null
        val combined = films.value.films.map(::filmCard) + shows.value.shows.map(::showCard)
        return buildGenreRow(genre, combined, excludedIds, profileKey, currentLocalDayKey())
    }

    // shortcut: every page of the list is asked for before it shows; load pages as the grid scrolls once a library
    // is large enough for the wait to show.
    override fun films(filters: ListFilters): Loaded<List<SampleTitle>> =
        catalog.allFilms(narrowed(filters)).loaded { it.map(::filmTitle) }

    override fun shows(filters: ListFilters): Loaded<List<SampleTitle>> =
        catalog.allShows(narrowed(filters)).loaded { it.map(::showTitle) }

    private fun narrowed(filters: ListFilters): CatalogRequest =
        newestFirst.copy(genre = filters.genre, watched = if (filters.notWatched) false else null)

    override fun title(id: String): Loaded<TitleData> = catalog.getTitle(id).loaded { details ->
        when (details) {
            is TitleDetails.Film -> TitleData.Film(filmPage(details.details, address()))
            is TitleDetails.Show -> TitleData.Show(showPage(details.details, address()))
            // Lists open films and shows only.
            is TitleDetails.Season, is TitleDetails.Episode -> return Loaded.Problem(GENERAL_REASON, Action.RETRY)
        }
    }

    override fun episodeVersions(episodeId: String): List<SampleVersion>? {
        val details = (catalog.getTitle(episodeId) as? CatalogResult.Ok)?.value as? TitleDetails.Episode ?: return null
        return details.details.versions.filter { it.state == "ready" }.mapNotNull(::versionOf)
    }

    override fun search(query: String, from: String?): Loaded<SearchPage> =
        catalog.searchPage(query, from, SEARCH_PAGE_SIZE).loaded { page ->
            SearchPage(page.entries.mapNotNull(::searchTitle), page.next)
        }

    override suspend fun pictureContext(): PictureContext? {
        val readDevice = device ?: return null
        val readLanguages = languages ?: return null
        val prefs = readLanguages() ?: return null
        return PictureContext(
            device = readDevice(),
            preferredAudioLanguage = prefs.audioLanguage,
            preferredSubtitleLanguage = prefs.preferredSubtitleLanguage.takeIf { prefs.wantsSubtitles },
        )
    }

    override fun unconvertedPictures(titleIds: List<String>, context: PictureContext): Map<String, PictureMark?>? {
        val request = UnconvertedPicturesRequest(
            device = context.device,
            preferredAudioLanguage = context.preferredAudioLanguage,
            preferredSubtitleLanguage = context.preferredSubtitleLanguage,
            titleIds = titleIds,
        )
        val answer = (catalog.unconvertedPictures(request) as? CatalogResult.Ok)?.value ?: return null
        val marks = answer.titles.associate { it.id to pictureMarkOf(it.pictureFormats) }
        return marks.takeIf { it.size == answer.titles.size }
    }

    override fun pictures(assets: AssetManager): PictureSource = posters
}

// An entry holds a film or a show; one with neither is left out.
private fun searchTitle(entry: SearchEntry): SampleTitle? = entry.film?.let(::filmTitle) ?: entry.show?.let(::showTitle)

private inline fun <T, R> CatalogResult<T>.loaded(transform: (T) -> R): Loaded<R> = when (this) {
    is CatalogResult.Ok -> Loaded.Ready(transform(value))
    is CatalogResult.Refused -> Loaded.Problem(reason, action)
    CatalogResult.Failed -> Loaded.Problem(GENERAL_REASON, Action.RETRY)
}

// A title's pictures are its poster and its wide picture, by their paths on the server, which are the pictures' names.
private fun filmTitle(film: Film) = SampleTitle.Film(
    film.name,
    film.year,
    minutes = null,
    poster = film.poster,
    id = film.id,
    wide = wideName(film.widePicture),
    label = film.label,
    watched = film.watched == true,
)

private fun showTitle(show: Show) = SampleTitle.Show(
    show.name,
    seasons = null,
    episodeMinutes = null,
    poster = show.poster,
    id = show.id,
    year = show.year,
    wide = wideName(show.widePicture),
)

private fun filmCard(film: Film) = SampleCard(
    film.name,
    SampleKind.Film(film.year),
    note = null,
    art = artOf(film.poster, film.widePicture),
    id = film.id,
)

private fun showCard(show: Show) = SampleCard(
    show.name,
    SampleKind.Show(seasons = null, year = show.year),
    note = null,
    art = artOf(show.poster, show.widePicture),
    id = show.id,
)

// The ready versions with a picture, in the server's order, as a film's or episode's page lists them for Version.
internal fun readyVersionIds(details: TitleDetails): List<String> = when (details) {
    is TitleDetails.Film -> details.details.versions.readyIds()
    is TitleDetails.Episode -> details.details.versions.readyIds()
    is TitleDetails.Show, is TitleDetails.Season -> emptyList()
}

private fun List<Version>.readyIds(): List<String> =
    filter { it.state == "ready" && it.picture != null }.map { it.id }

// The first version that can play gives the running time and the tracks; every version ready to play is offered. The
// description and the other facts from TMDB show with the address they come from.
private fun filmPage(details: FilmDetails, from: String?): SampleFilmPage {
    val version = details.versions.firstOrNull { it.state == "ready" } ?: details.versions.firstOrNull()
    val minutes = version?.lengthMs?.let(::wholeMinutes)
    val film = SampleTitle.Film(
        details.name,
        details.year,
        minutes,
        poster = details.poster,
        id = details.id,
        watched = details.watched == true,
    )
    val art = artOf(details.poster, details.widePicture)
    val versions = details.versions.filter { it.state == "ready" }.mapNotNull(::versionOf)
    return SampleFilmPage(
        film,
        note = filmDescription(details, from),
        art = art,
        tracks = version?.let(::tracksOf),
        versions = versions,
        facts = filmFacts(details, from),
        playable = details.ready,
    )
}

// A version named by its picture, "4K HDR", over what it holds, "2160p · HDR10"; none where it reports no picture.
// shortcut: the contract gives no file size, so a server's version says no size; add it once the server reports one.
private fun versionOf(version: Version): SampleVersion? {
    val picture = version.picture ?: return null
    val size = pictureSize(picture.width, picture.height).label
    val range = RANGES[picture.hdr] ?: picture.hdr.uppercase(Locale.ROOT)
    val inSdr = picture.hdr == "sdr"
    val name = if (inSdr) size else "$size HDR"
    return SampleVersion(name, "${picture.height}p · $range", version.id, version.lengthMs?.let(::wholeMinutes), inSdr = inSdr)
}

private fun wholeMinutes(lengthMs: Int): Int = (lengthMs + MINUTE_MS / 2) / MINUTE_MS

// The picture's range as viewers know it.
private val RANGES = mapOf(
    "sdr" to "SDR",
    "hdr10" to "HDR10",
    "hdr10-plus" to "HDR10+",
    "hlg" to "HLG",
    "dolby-vision" to "Dolby Vision",
)

// A title's poster and the wide picture the TV can show, which may carry the title's own lettering.
internal fun artOf(poster: String?, picture: WidePicture?): SampleArt {
    val wide = wideName(picture)
    return SampleArt(wide, poster, lettered = wide != null && picture?.lettering == true)
}

// The wide picture the TV can show: none with more pixels than the decoder holds, and then the title keeps its poster.
private fun wideName(picture: WidePicture?): String? {
    val shown = picture ?: return null
    if (shown.width.toLong() * shown.height > LARGEST_PICTURE_PIXELS) return null
    return shown.link
}

// The sound tracks with the one that plays by default first, and the subtitles with the one on by default.
private fun tracksOf(version: Version): SampleTracks? {
    val tracks = version.tracks ?: return null
    // A track the server gives no name or language for is left out: the page shows only what is reported.
    val named = tracks.filter { trackName(it) != null }
    val audio = named.filter { it.kind == "audio" }.sortedByDescending { it.default }
    val subtitles = named.filter { it.kind == "subtitle" }
    val on = subtitles.indexOfFirst { it.default }.takeIf { it >= 0 }
    return SampleTracks(audio.mapNotNull(::trackName), subtitles.mapNotNull(::trackName), on)
}

// shortcut: the server's title, else its language's name; the track marks (forced, for the deaf and hard of hearing,
// commentary) wait for the title page redesign.
private fun trackName(track: Track): String? {
    track.title?.let { return it }
    val language = track.language ?: return null
    val locale = localeOf(language)
    return locale.displayLanguage.takeIf { it.isNotBlank() && it != locale.language }
}

// A show with no episode yet has no season to show.
// shortcut: an episode's last number (a double episode) isn't shown yet, and an episode with no number takes its place
// in the season.
private fun showPage(details: ShowDetails, from: String?): SampleShowPage {
    val seasons = details.seasons.filter { it.episodes.isNotEmpty() }.map { season(it, from) }
    val show =
        SampleTitle.Show(details.name, seasons.size, episodeMinutes = null, poster = details.poster, id = details.id)
    return SampleShowPage(
        show,
        note = showDescription(details, from),
        art = artOf(details.poster, details.widePicture),
        firstYear = details.year,
        lastYear = null,
        seasons = seasons,
        tracks = null,
        lastYearKnown = false,
        facts = showFacts(details, from),
        continueEpisode = showContinue(details.continueEpisode),
    )
}

private fun showContinue(continueEpisode: ShowContinueEpisode?): SampleContinue? {
    val entry = continueEpisode ?: return null
    val episode = entry.episode
    // Specials are season 0, matching the show page's season numbering.
    val season = if (episode.seasonSpecials) 0 else episode.seasonNumber
    return SampleContinue(
        SampleFirstEpisode(season, episode.number, minutes = null, id = episode.id, name = episode.name),
        progressOf(entry.lengthMs, entry.positionMs),
    )
}

// Specials are numbered 0, which the page names Specials.
private fun season(season: Season, from: String?): SampleSeason {
    val number = if (season.specials) 0 else season.number
    val episodes = season.episodes.mapIndexed { index, episode ->
        SampleEpisodeFacts(
            number = episode.number ?: (index + 1),
            title = episode.name,
            minutes = episode.lengthMs?.takeIf { it > 0 }?.let(::wholeMinutes)?.takeIf { it > 0 },
            note = from?.let { plainFact(episode.description) },
            still = episode.still?.takeIf { it.isNotBlank() },
            watched = episode.watched == true,
            id = episode.id,
            ready = episode.ready,
            inSdr = listsOnlySdr(episode.pictureFormats),
        )
    }
    return SampleSeason(number, episodes, name = season.name, id = season.id)
}
