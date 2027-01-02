package dev.octave.tv.library

import android.content.res.AssetManager
import dev.octave.catalog.PictureMark
import dev.octave.contract.Action
import dev.octave.contract.DeviceStatement
import dev.octave.session.SignIns
import dev.octave.session.SignedInServer
import dev.octave.tv.pictures.PictureSource
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleFilmPage
import dev.octave.tv.sample.SampleRow
import dev.octave.tv.sample.SampleShowPage
import dev.octave.tv.sample.SampleTitle
import dev.octave.tv.sample.SampleVersion

// What the library gave for one request.
internal sealed interface Loaded<out T> {
    data object Loading : Loaded<Nothing>

    data class Ready<T>(val value: T) : Loaded<T>

    // The server's reason and what the viewer may do about it; GENERAL_REASON where it answered as something else,
    // or not at all.
    data class Problem(val reason: String, val action: Action) : Loaded<Nothing>
}

// Not a server reason: it selects the general words.
internal const val GENERAL_REASON = "octave.unknown-reason"

internal const val TITLE_NOT_FOUND = "title-not-found"

internal fun <T> Loaded<T>.readyValue(): T? = (this as? Loaded.Ready)?.value

// One title's page, as its kind needs.
internal sealed interface TitleData {
    data class Film(val page: SampleFilmPage) : TitleData

    data class Show(val page: SampleShowPage) : TitleData
}

// One page of a search's titles, in the server's order, and where the next page starts; none after the last.
internal data class SearchPage(val titles: List<SampleTitle>, val next: String?)

// What Play on one of the library's titles plays.
internal sealed interface Plays {
    // The debug build's test film, for every sample title; nothing in a build without it.
    data object TestFilm : Plays

    // Nothing: plays nothing, as a library with no film to send and no server to ask.
    data object Nothing : Plays

    // The title's own film, from the server the TV is signed in to, so a viewer never sees the test film in place of
    // the title they chose.
    class FromServer(val signIns: SignIns) : Plays
}

// Where Home, Films, Shows and the title pages get their titles. A call blocks while a server answers, so it belongs
// off the main thread unless the library is `atHand`.
internal interface Library {
    // Every answer is already at hand: screens open on it with no wait, as they always have on the sample.
    val atHand: Boolean

    val plays: Plays

    fun home(): Loaded<List<SampleRow>>

    // What the viewer can carry on with, newest first, each card with its place: a film, or a show with the episode
    // to play. None from a library that keeps no viewer's places.
    fun continueWatching(): Loaded<List<SampleCard>> = Loaded.Ready(emptyList())

    // Removes a film, show, episode (hiding its whole show), or special from the active profile's Continue watching.
    fun removeFromContinueWatching(titleId: String): Loaded<Unit> = Loaded.Problem(GENERAL_REASON, Action.RETRY)

    // Marks a film, episode, season, or show as watched or not watched for the active profile.
    fun setTitleWatched(titleId: String, watched: Boolean): Loaded<Unit> = Loaded.Problem(GENERAL_REASON, Action.RETRY)

    // The library's genres A to Z, for narrowing Films and Shows; none where they can't be loaded.
    fun filmGenres(): List<String> = emptyList()

    fun showGenres(): List<String> = emptyList()

    // Genres from the library in daily per-profile order, for Home's unwatched genre rows.
    fun genreCandidates(profileKey: String): List<String> = emptyList()

    // One unwatched genre row excluding `excludedIds`; null when the genre fails or has fewer than six titles left.
    fun genreRow(genre: String, excludedIds: Set<String>, profileKey: String): SampleRow? = null

    // Newest added first, as the grids expect.
    fun films(filters: ListFilters = ListFilters()): Loaded<List<SampleTitle>>

    fun shows(filters: ListFilters = ListFilters()): Loaded<List<SampleTitle>>

    fun title(id: String): Loaded<TitleData>

    // The ready versions of one episode, in the server's order; null where unavailable or not a server library.
    fun episodeVersions(episodeId: String): List<SampleVersion>? = null

    // The films and shows whose name, director or cast match the query, from where `from` says; the first page
    // without one. The query is already cleaned and holds a letter or a digit.
    fun search(query: String, from: String?): Loaded<SearchPage>

    // The library as `account`'s server gives it, whichever account is in use, for loading Home before a profile there
    // is chosen; none for a library at hand.
    fun ofAccount(account: SignedInServer): Library? = null

    // The device statement and profile language hints used to ask for unconverted picture marks; null when unavailable.
    suspend fun pictureContext(): PictureContext? = null

    // For up to 50 films and episodes, asks the server which picture marks play unconverted under `context`.
    // Returns null on failure. Titles left out by the server are omitted from the map; titles mapped to null have no mark.
    fun unconvertedPictures(titleIds: List<String>, context: PictureContext): Map<String, PictureMark?>? = null

    // Where the pictures its titles name come from.
    fun pictures(assets: AssetManager): PictureSource
}

/** The device statement and language hints sent with both Play and unconverted-picture mark requests. */
internal data class PictureContext(
    val device: DeviceStatement,
    val preferredAudioLanguage: String?,
    val preferredSubtitleLanguage: String?,
)
