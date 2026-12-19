package dev.octave.tv.library

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.octave.tv.sample.SampleCard
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Home's rows, its Continue watching and the two lists, each asked for once as Octave opens and again on Try again. A
// library at hand answers at once, so its screens open as they always have.
internal class LibraryLists(private val library: Library, private val scope: CoroutineScope) {
    var home by mutableStateOf(firstAnswer(library::home))
        private set
    var continuing by mutableStateOf(firstAnswer(library::continueWatching))
        private set
    var films by mutableStateOf(firstAnswer(library::films))
        private set
    var shows by mutableStateOf(firstAnswer(library::shows))
        private set

    // Whether Continue watching's Try again is asking, which meanwhile does nothing more.
    private var retrying = false

    // Whether Home, as it is next built, opens on its first row: Try again brought Continue watching while it still
    // had focus.
    private var opensOnRows = false

    init {
        if (!library.atHand) {
            loadHome()
            loadFilms()
            loadShows()
        }
    }

    private fun <T> firstAnswer(ask: () -> Loaded<T>): Loaded<T> = if (library.atHand) ask() else Loaded.Loading

    // Home shows Continue watching, so its Try again asks for both.
    fun loadHome() {
        load(library::home) { home = it }
        load(library::continueWatching) { continuing = it }
    }

    fun loadFilms() = load(library::films) { films = it }

    fun loadShows() = load(library::shows) { shows = it }

    // Continue watching asked again after a play, with Home still showing what it had, which the answer replaces.
    // `after` runs first, off the main thread, for what must reach the server before it is asked.
    fun refreshContinuing(after: CoroutineDispatcher = Dispatchers.IO) {
        scope.launch {
            withContext(after) {}
            continuing = withContext(Dispatchers.IO) { library.continueWatching() }
        }
    }

    // Continue watching's Try again: Home keeps what it has until the answer. Once it comes, `focusWaits` says whether
    // Try again still has focus, which then moves to the first row's first card.
    fun retryContinuing(focusWaits: () -> Boolean) {
        if (retrying) return
        retrying = true
        scope.launch {
            val answer = withContext(Dispatchers.IO) { library.continueWatching() }
            retrying = false
            opensOnRows = answer is Loaded.Ready && focusWaits()
            continuing = answer
        }
    }

    // Whether Home opens on its first row, asked once as it is built.
    fun takeOpensOnRows(): Boolean = opensOnRows.also { opensOnRows = false }

    private fun <T> load(ask: () -> Loaded<T>, answered: (Loaded<T>) -> Unit) {
        answered(Loaded.Loading)
        scope.launch { answered(withContext(Dispatchers.IO) { ask() }) }
    }
}

// Where Continue watching has the title, the card that says where the viewer is in it; none otherwise.
internal fun Loaded<List<SampleCard>>.placeIn(titleId: String): SampleCard? =
    readyValue()?.firstOrNull { it.id == titleId }
