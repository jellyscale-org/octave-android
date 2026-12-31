package dev.octave.tv.library

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleRow
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Home's rows, its Continue watching and the two lists, each asked for once as Octave opens and again on Try again. A
// library at hand answers at once, so its screens open as they always have.
internal class LibraryLists(
    private val library: Library,
    private val scope: CoroutineScope,
    private val profileKey: String = "",
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    var home by mutableStateOf(firstAnswer(library::home))
        private set
    var continuing by mutableStateOf(firstAnswer(library::continueWatching))
        private set
    var genreRows by mutableStateOf<List<SampleRow>>(emptyList())
        private set
    var films by mutableStateOf(firstAnswer(library::films))
        private set
    var shows by mutableStateOf(firstAnswer(library::shows))
        private set

    var continuingFailures by mutableStateOf(0)
        private set

    // Genre rows load once after the rows above settle and Home's initial visible pictures finish their first attempt.
    private var genreRowsStarted = false
    // Whether background work (films, shows, genre rows) has been released after Home's initial visible pictures
    // finished their first attempt.
    private var backgroundReleased = false
    private var filmsStarted = false
    private var showsStarted = false

    // Whether Continue watching's Try again is asking, which meanwhile does nothing more.
    private var retrying = false

    // Continue watching's asks, counted: only the newest one's answer is kept, whatever order the answers come in.
    private var continuingAsks = 0

    // Whether Home, as it is next built, opens on its first row: Try again brought Continue watching while it still
    // had focus.
    private var opensOnRows = false

    // Whether Try again still had focus when its latest Ready answer arrived (including an empty list).
    private var retryFocusWaited = false

    // Whether the most recent Continue watching answer came from pressing Try again (rather than a post-play refresh).
    private var answeredByRetry = false

    init {
        if (library.atHand) {
            backgroundReleased = true
            filmsStarted = true
            showsStarted = true
        } else {
            loadHome()
        }
    }

    private fun <T> firstAnswer(ask: () -> Loaded<T>): Loaded<T> = if (library.atHand) ask() else Loaded.Loading

    // Home shows Continue watching, so its Try again asks for both. If Home has no rows or failed, background lists
    // start right away because HomeScreen will not mount to release them.
    fun loadHome() {
        load(library::home) {
            home = it
            if (it is Loaded.Problem || (it is Loaded.Ready && it.value.isEmpty())) {
                releaseBackground()
            }
            maybeLoadGenreRows()
        }
        continuing = Loaded.Loading
        askContinuing {
            continuing = it
            maybeLoadGenreRows()
        }
    }

    // Starts background work once Home's initial visible pictures finish their first attempt.
    fun releaseBackground() {
        if (backgroundReleased) return
        backgroundReleased = true
        if (!filmsStarted) loadFilms()
        if (!showsStarted) loadShows()
        maybeLoadGenreRows()
    }

    fun ensureFilms() {
        if (!filmsStarted && films == Loaded.Loading) loadFilms()
    }

    fun ensureShows() {
        if (!showsStarted && shows == Loaded.Loading) loadShows()
    }

    fun loadFilms() {
        filmsStarted = true
        load(library::films) { films = it }
    }

    fun loadShows() {
        showsStarted = true
        load(library::shows) { shows = it }
    }

    // Continue watching asked again after a play, with Home still showing what it had, which the answer replaces.
    // `after` runs first, off the main thread, for what must reach the server before it is asked.
    fun refreshContinuing(after: CoroutineDispatcher = io) = askContinuing(after) {
        answeredByRetry = false
        continuing = it
    }

    // Removes an entry from the active profile's Continue watching and refreshes the row on success.
    suspend fun removeFromContinueWatching(titleId: String): Loaded<Unit> {
        val result = withContext(Dispatchers.IO) { library.removeFromContinueWatching(titleId) }
        if (result is Loaded.Ready) refreshContinuing()
        return result
    }

    // Marks a film or episode as watched/not watched for the active profile and refreshes Continue watching on success.
    // Runs on the lists scope so leaving the page or overlay mid-request still finishes the mark and refreshes Home.
    suspend fun setTitleWatched(titleId: String, watched: Boolean): Loaded<Unit> = scope.async {
        val result = withContext(Dispatchers.IO) { library.setTitleWatched(titleId, watched) }
        if (result is Loaded.Ready) refreshContinuing()
        result
    }.await()

    // Continue watching's Try again: Home keeps what it has until the answer. Once it comes, `focusWaits` says whether
    // Try again still has focus, which moves to the first card of Continue watching (or Play if empty).
    fun retryContinuing(focusWaits: () -> Boolean) {
        if (retrying) return
        askContinuing { answer ->
            answeredByRetry = true
            if (answer is Loaded.Problem) {
                continuingFailures++
            }
            val waited = answer is Loaded.Ready && focusWaits()
            retryFocusWaited = waited
            opensOnRows = answer is Loaded.Ready && answer.value.isNotEmpty() && waited
            continuing = answer
        }
        retrying = true
    }

    // Whether Home opens on its first row, asked once as it is built.
    fun takeOpensOnRows(): Boolean = opensOnRows.also { opensOnRows = false }

    // Whether Try again had focus when its latest Ready answer arrived (empty or non-empty), consumed once on update.
    fun takeTryAgainHadFocus(): Boolean = retryFocusWaited.also { retryFocusWaited = false }

    // Whether the latest Continue watching answer came from Try again, consumed once when HomeState updates.
    fun takeAnsweredByRetry(): Boolean = answeredByRetry.also { answeredByRetry = false }

    // Asks for Continue watching, `after` first, off the main thread, for what must reach the server before it is
    // asked. A newer ask makes this one's answer stale, and ends a Try again still asking.
    private fun askContinuing(
        after: CoroutineDispatcher = io,
        answered: (Loaded<List<SampleCard>>) -> Unit,
    ) {
        val asked = ++continuingAsks
        retrying = false
        scope.launch {
            withContext(after) {}
            val answer = withContext(io) { library.continueWatching() }
            if (asked != continuingAsks) return@launch
            retrying = false
            answered(answer)
        }
    }

    // Loads up to four unwatched genre rows below Recently added once background work is released and Home and
    // Continue watching have answered. Tries at most eight genres and appends each found row beneath without
    // disturbing focus above.
    private fun maybeLoadGenreRows() {
        if (!backgroundReleased) return
        if (genreRowsStarted) return
        if (home.readyValue().isNullOrEmpty()) return
        if (continuing == Loaded.Loading) return
        genreRowsStarted = true
        val excluded = continuing.readyValue().orEmpty().map { it.id }.toMutableSet()
        scope.launch {
            val candidates = withContext(io) { library.genreCandidates(profileKey) }
            val found = mutableListOf<SampleRow>()
            for (genre in candidates.take(GENRE_TRIES_MAX)) {
                if (found.size >= GENRE_ROWS_MAX) break
                val row = withContext(io) { library.genreRow(genre, excluded.toSet(), profileKey) } ?: continue
                excluded.addAll(row.cards.map { it.id })
                found.add(row)
                genreRows = found.toList()
            }
        }
    }

    private fun <T> load(ask: () -> Loaded<T>, answered: (Loaded<T>) -> Unit) {
        answered(Loaded.Loading)
        scope.launch { answered(withContext(io) { ask() }) }
    }
}

// Where Continue watching has the title, the card that says where the viewer is in it; none otherwise.
internal fun Loaded<List<SampleCard>>.placeIn(titleId: String): SampleCard? =
    readyValue()?.firstOrNull { it.id == titleId }
