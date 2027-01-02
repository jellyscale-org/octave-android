package dev.octave.tv.library

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.octave.tv.sample.SampleTitle
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// What the viewer narrows Films or Shows to: a title must match both.
internal data class ListFilters(val notWatched: Boolean = false, val genre: String? = null) {
    val any: Boolean get() = notWatched || genre != null
}

// Films or Shows: its titles under the filters in use, asked for again with each change, and the genres it can be
// narrowed to. The filters last as long as the profile's lists do: until Octave closes or the profile changes.
internal class TitleList(
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    private val atHand: Boolean,
    private val askTitles: (ListFilters) -> Loaded<List<SampleTitle>>,
    private val askGenres: () -> List<String>,
) {
    var filters by mutableStateOf(ListFilters())
        private set
    var titles by mutableStateOf<Loaded<List<SampleTitle>>>(Loaded.Loading)
        private set

    // The library's genres, in the server's order; none until they are known, and where they can't be loaded.
    var genres by mutableStateOf<List<String>>(emptyList())
        private set

    // Whether there are titles to narrow: filters that leave none don't make the library empty.
    var hasTitles by mutableStateOf(false)
        private set

    // How many titles the latest answer had, kept while the next one is awaited.
    var count by mutableIntStateOf(0)
        private set

    // Answers so far: tells an answer from an equal one before it.
    var answers by mutableIntStateOf(0)
        private set

    // Asks so far: only the newest one's answer is kept, whatever order the answers come in.
    private var asks = 0

    init {
        if (atHand) load()
    }

    // Asks for the titles unless they have been asked for already.
    fun ensure() {
        if (asks == 0) load()
    }

    fun filter(chosen: ListFilters) {
        filters = chosen
        load()
    }

    fun load() {
        val asked = ++asks
        val wanted = filters
        if (atHand) {
            genres = askGenres()
            answered(askTitles(wanted))
            return
        }
        titles = Loaded.Loading
        loadGenres()
        scope.launch {
            val answer = withContext(io) { askTitles(wanted) }
            if (asked == asks) answered(answer)
        }
    }

    // Apart from the titles, which never wait for them. A failure is asked again with the next load.
    private fun loadGenres() {
        if (genres.isNotEmpty()) return
        scope.launch {
            val found = withContext(io) { askGenres() }
            if (found.isNotEmpty()) genres = found
        }
    }

    private fun answered(answer: Loaded<List<SampleTitle>>) {
        answer.readyValue()?.let { found ->
            count = found.size
            if (found.isNotEmpty()) hasTitles = true
            if (found.isEmpty() && !filters.any) hasTitles = false
        }
        titles = answer
        answers++
    }
}
