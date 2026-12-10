package dev.octave.tv.library

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Home's rows and the two lists, each asked for once as Octave opens and again on Try again. A library at hand
// answers at once, so its screens open as they always have.
internal class LibraryLists(private val library: Library, private val scope: CoroutineScope) {
    var home by mutableStateOf(firstAnswer(library::home))
        private set
    var films by mutableStateOf(firstAnswer(library::films))
        private set
    var shows by mutableStateOf(firstAnswer(library::shows))
        private set

    init {
        if (!library.atHand) {
            loadHome()
            loadFilms()
            loadShows()
        }
    }

    private fun <T> firstAnswer(ask: () -> Loaded<T>): Loaded<T> = if (library.atHand) ask() else Loaded.Loading

    fun loadHome() = load(library::home) { home = it }

    fun loadFilms() = load(library::films) { films = it }

    fun loadShows() = load(library::shows) { shows = it }

    private fun <T> load(ask: () -> Loaded<T>, answered: (Loaded<T>) -> Unit) {
        answered(Loaded.Loading)
        scope.launch { answered(withContext(Dispatchers.IO) { ask() }) }
    }
}
