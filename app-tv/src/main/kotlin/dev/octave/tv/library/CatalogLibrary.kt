package dev.octave.tv.library

import android.content.res.AssetManager
import dev.octave.catalog.Catalog
import dev.octave.catalog.CatalogOrder
import dev.octave.catalog.CatalogRequest
import dev.octave.catalog.CatalogResult
import dev.octave.catalog.CatalogSort
import dev.octave.catalog.ContinueEntry
import dev.octave.catalog.TitleDetails
import dev.octave.contract.Action
import dev.octave.contract.Film
import dev.octave.contract.FilmDetails
import dev.octave.contract.Season
import dev.octave.contract.Show
import dev.octave.contract.ShowDetails
import dev.octave.contract.Track
import dev.octave.contract.Version
import dev.octave.contract.WidePicture
import dev.octave.tv.pictures.LARGEST_PICTURE_PIXELS
import dev.octave.tv.pictures.NoPictures
import dev.octave.tv.pictures.PictureSource
import dev.octave.tv.sample.SampleArt
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleEpisode
import dev.octave.tv.sample.SampleEpisodeFacts
import dev.octave.tv.sample.SampleFilmPage
import dev.octave.tv.sample.SampleKind
import dev.octave.tv.sample.SampleProgress
import dev.octave.tv.sample.RowProblem
import dev.octave.tv.sample.SampleRow
import dev.octave.tv.sample.SampleSeason
import dev.octave.tv.sample.SampleShowPage
import dev.octave.tv.sample.SampleTitle
import dev.octave.tv.sample.SampleTracks
import dev.octave.tv.sample.SampleVersion
import java.util.Locale
import dev.octave.design.R as SharedR

private val newestFirst = CatalogRequest(sort = CatalogSort.ADDED, order = CatalogOrder.DESC)

// How many of the newest films, and of the newest shows, Recently added holds.
private const val RECENTLY_ADDED_EACH = 12

// Continue watching shows its first page, this long at most.
private const val CONTINUE_WATCHING_MOST = 20

private const val MINUTE_MS = 60_000

// The server's titles, through the Catalog library and so through the one client the app shell gives it, and their
// pictures from `posters`. Only what the server reports is shown: it serves no notes, watched state or running times in
// its lists.
internal class CatalogLibrary(
    private val catalog: Catalog,
    override val plays: Plays = Plays.Nothing,
    private val posters: PictureSource = NoPictures,
) : Library {
    override val atHand = false

    // Continue watching, then Recently added: the newest films, then the newest shows.
    // shortcut: the lists don't say when each title was added, so films and shows can't share one order, and the row
    // says no order; merge them once the server gives one.
    // shortcut: with nothing to continue the row is left out, and Home says "Nothing to continue yet" in the lead's
    // place.
    override fun home(): Loaded<List<SampleRow>> {
        val newest = newestFirst.copy(limit = RECENTLY_ADDED_EACH)
        val continuing = catalog.continueWatchingPage(limit = CONTINUE_WATCHING_MOST).loaded { page ->
            page.entries.map(::continueCard)
        }
        val films = catalog.filmPage(newest).loaded { page -> page.films.map(::filmCard) }
        val shows = catalog.showPage(newest).loaded { page -> page.shows.map(::showCard) }
        listOf(films, shows).firstNotNullOfOrNull { it as? Loaded.Problem }?.let { return it }
        val recent = films.readyValue().orEmpty().plus(shows.readyValue().orEmpty()).takeIf { it.isNotEmpty() }?.let {
            SampleRow(SharedR.string.heading_recently_added, wide = false, cards = it)
        }
        val continueRow = when (continuing) {
            is Loaded.Problem -> failedRow(continuing, others = recent) ?: return continuing
            else -> continuing.readyValue()?.takeIf { it.isNotEmpty() }?.let {
                SampleRow(SharedR.string.heading_continue_watching, wide = true, cards = it)
            }
        }
        return Loaded.Ready(listOfNotNull(continueRow, recent))
    }

    // shortcut: every page of the list is asked for before it shows; load pages as the grid scrolls once a library
    // is large enough for the wait to show.
    override fun films(): Loaded<List<SampleTitle>> = catalog.allFilms(newestFirst).loaded { it.map(::filmTitle) }

    override fun shows(): Loaded<List<SampleTitle>> = catalog.allShows(newestFirst).loaded { it.map(::showTitle) }

    override fun title(id: String): Loaded<TitleData> = catalog.getTitle(id).loaded { details ->
        when (details) {
            is TitleDetails.Film -> TitleData.Film(filmPage(details.details))
            is TitleDetails.Show -> TitleData.Show(showPage(details.details))
            // Lists open films and shows only.
            is TitleDetails.Season, is TitleDetails.Episode -> return Loaded.Problem(GENERAL_REASON, Action.RETRY)
        }
    }

    override fun pictures(assets: AssetManager): PictureSource = posters
}

// Continue watching that failed holds its row's place with the reason, the other rows working.
// Not where the server says to sign in, which ends what Home shows, or where no other row has cards: then
// Home fails as a whole.
private fun failedRow(problem: Loaded.Problem, others: SampleRow?): SampleRow? {
    if (problem.action == Action.SIGN_IN || others == null) return null
    val failed = RowProblem(problem.reason, problem.action)
    return SampleRow(SharedR.string.heading_continue_watching, wide = true, cards = emptyList(), problem = failed)
}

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
    art = SampleArt(poster = film.poster, wide = wideName(film.widePicture)),
    id = film.id,
)

private fun showCard(show: Show) = SampleCard(
    show.name,
    SampleKind.Show(seasons = null, year = show.year),
    note = null,
    art = SampleArt(poster = show.poster, wide = wideName(show.widePicture)),
    id = show.id,
)

// A film, or a show at the episode to play, with the viewer's place where the server knows the length. The card
// shows the show's poster: the server gives an episode no picture.
// shortcut: an episode the server gives no number is shown as its show, and Specials as season 0, until the cards
// have approved words for them.
private fun continueCard(entry: ContinueEntry): SampleCard {
    val progress = progressOf(entry)
    return when (entry) {
        is ContinueEntry.OfFilm -> filmCard(entry.film).copy(progress = progress)
        is ContinueEntry.OfEpisode -> {
            val card = showCard(entry.show).copy(episodeId = entry.episode.id)
            val number = entry.episode.number ?: return card.copy(progress = progress)
            val season = if (entry.episode.seasonSpecials) 0 else entry.episode.seasonNumber
            val episode = SampleEpisode(season, number, entry.episode.name)
            card.copy(kind = SampleKind.Episode(episode), progress = progress)
        }
    }
}

// No length, no place line: the contract draws no progress then.
private fun progressOf(entry: ContinueEntry): SampleProgress? {
    val length = entry.lengthMs ?: return null
    val position = entry.positionMs.coerceIn(0, length)
    val minutesLeft = (length - position + MINUTE_MS - 1) / MINUTE_MS
    return SampleProgress(watched = position.toFloat() / length, minutesLeft = minutesLeft)
}

// The first version that can play gives the running time and the tracks; every version ready to play is offered.
private fun filmPage(details: FilmDetails): SampleFilmPage {
    val version = details.versions.firstOrNull { it.state == "ready" } ?: details.versions.firstOrNull()
    val minutes = version?.lengthMs?.let { (it + MINUTE_MS / 2) / MINUTE_MS }
    val film = SampleTitle.Film(details.name, details.year, minutes, poster = details.poster, id = details.id)
    val art = SampleArt(poster = details.poster, wide = wideName(details.widePicture))
    val versions = details.versions.filter { it.state == "ready" }.mapNotNull(::versionOf)
    return SampleFilmPage(
        film,
        note = null,
        art = art,
        tracks = version?.let(::tracksOf),
        versions = versions,
        playable = details.ready,
    )
}

// A version named by its picture, "4K HDR", over what it holds, "2160p · HDR10"; none where it reports no picture.
// shortcut: the contract gives no file size, so a server's version says no size; add it once the server reports one.
private fun versionOf(version: Version): SampleVersion? {
    val picture = version.picture ?: return null
    val size = if (picture.height >= UHD_HEIGHT) "4K" else "${picture.height}p"
    val range = RANGES[picture.hdr] ?: picture.hdr.uppercase(Locale.ROOT)
    val name = if (picture.hdr == "sdr") size else "$size HDR"
    return SampleVersion(name, "${picture.height}p · $range", version.id)
}

private const val UHD_HEIGHT = 2160

// The picture's range as viewers know it.
private val RANGES = mapOf(
    "sdr" to "SDR",
    "hdr10" to "HDR10",
    "hdr10-plus" to "HDR10+",
    "hlg" to "HLG",
    "dolby-vision" to "Dolby Vision",
)

// The wide picture the TV can show: none whose file carries the title's lettering, since the TV has no rule yet for a
// name printed beside it, and none with more pixels than the decoder holds. Either way the title keeps its poster.
private fun wideName(picture: WidePicture?): String? {
    val shown = picture ?: return null
    if (shown.lettering) return null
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
    return Locale.forLanguageTag(language).displayLanguage.takeIf { it.isNotBlank() && it != language }
}

// A show with no episode yet has no season to show.
// shortcut: an episode's last number (a double episode) isn't shown yet, and an episode with no number takes its place
// in the season.
private fun showPage(details: ShowDetails): SampleShowPage {
    val seasons = details.seasons.filter { it.episodes.isNotEmpty() }.map(::season)
    val show =
        SampleTitle.Show(details.name, seasons.size, episodeMinutes = null, poster = details.poster, id = details.id)
    return SampleShowPage(
        show,
        note = null,
        art = SampleArt(poster = details.poster, wide = wideName(details.widePicture)),
        firstYear = details.year,
        lastYear = null,
        seasons = seasons,
        tracks = null,
        lastYearKnown = false,
    )
}

// Specials are numbered 0, which the page names Specials.
private fun season(season: Season): SampleSeason {
    val number = if (season.specials) 0 else season.number
    val episodes = season.episodes.mapIndexed { index, episode ->
        SampleEpisodeFacts(
            number = episode.number ?: (index + 1),
            title = episode.name,
            minutes = null,
            id = episode.id,
            ready = episode.ready,
        )
    }
    return SampleSeason(number, episodes, name = season.name)
}
