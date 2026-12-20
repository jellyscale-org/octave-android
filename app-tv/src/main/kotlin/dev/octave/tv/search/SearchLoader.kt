package dev.octave.tv.search

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.octave.contract.Action
import dev.octave.tv.library.GENERAL_REASON
import dev.octave.tv.library.Library
import dev.octave.tv.library.Loaded
import dev.octave.tv.library.SearchPage
import dev.octave.tv.sample.SampleTitle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// A list that keeps changing under the viewer is searched again from the start this many times, then the screen says
// it couldn't search, so a server that always answers list-changed never keeps the screen asking.
private const val RESTARTS_AT_MOST = 3

private const val LIST_CHANGED = "list-changed"

// What one query shows.
internal sealed interface SearchList {
    // The first page is coming. What the last search found stays in place meanwhile, so nothing flickers.
    data class Loading(val earlier: List<SampleTitle>) : SearchList

    // The titles found so far, in the server's order. `complete` once there are no more pages. `pageFailed` when a
    // later page failed: what is shown stays, and the page is asked for again as the viewer nears the end.
    data class Ready(val titles: List<SampleTitle>, val complete: Boolean, val pageFailed: Boolean) : SearchList

    // The first page failed.
    data class Problem(val problem: Loaded.Problem) : SearchList
}

// What one query finds, page by page as the viewer nears the end. A newer query takes a new loader, and this one's
// answers are dropped: they change only what this loader shows, which is no longer drawn.
internal class SearchLoader(
    val query: String,
    earlier: List<SampleTitle>,
    private val library: Library,
    private val scope: CoroutineScope,
    // Told what is about to be shown, before it is, so focus can leave a result about to go.
    private val beforeShown: (SearchList) -> Unit = {},
) {
    var shown: SearchList by mutableStateOf(SearchList.Loading(earlier))
        private set

    private var titles = emptyList<SampleTitle>()
    private var next: String? = null
    private var asked = mutableSetOf<String>()
    private var loading = false
    private var problem: Loaded.Problem? = null

    // The cursor of the page last asked for, to ask again after it failed.
    private var resume: String? = null
    private var last = 0

    // After a restart, pages load on until the list holds as many titles as it showed before.
    private var through = -1
    private var restarts = 0

    // Each restart; a page asked for under an earlier one is dropped.
    private var generation = 0
    private var asking: Job? = null

    fun start() = load(null)

    // No more pages are asked for, and a page still coming is dropped.
    fun stop() {
        generation += 1
        asking?.cancel()
    }

    // What this search shows now, for the next one to keep in place while it loads.
    fun earlierTitles(): List<SampleTitle> = when (val list = shown) {
        is SearchList.Ready -> list.titles
        is SearchList.Loading -> list.earlier
        is SearchList.Problem -> emptyList()
    }

    // The viewer can see titles up to `index`.
    fun reach(index: Int) {
        last = index
        check()
    }

    // Focus moved along the last row after a later page failed: that page is asked for again. Only a move asks, so a
    // page that keeps failing is never asked for in a loop.
    fun retryPage() {
        if (titles.isNotEmpty()) retry()
    }

    // A later page's placeholders come back while it is asked for again. A failed first page stays in view, its Try
    // again focused, until the answer comes; pressing it again meanwhile does nothing.
    fun retry() {
        if (problem == null || loading) return
        if (titles.isNotEmpty()) {
            problem = null
            publish()
        }
        load(resume)
    }

    private fun check() {
        val cursor = next ?: return
        if (loading || problem != null) return
        val nearEnd = titles.size - 1 <= last
        val short = titles.size <= through
        if (nearEnd || short) load(cursor)
    }

    // The list changed under a cursor: search again from the start, keeping what is shown until the first page comes.
    private fun restart() {
        restarts += 1
        generation += 1
        through = titles.size - 1
        asked = mutableSetOf()
        load(null)
    }

    private fun load(from: String?) {
        val asOf = generation
        from?.let(asked::add)
        resume = from
        loading = true
        asking = scope.launch {
            val answer = withContext(Dispatchers.IO) { library.search(query, from) }
            if (asOf == generation) answered(from, answer)
        }
    }

    private fun answered(from: String?, answer: Loaded<SearchPage>) {
        loading = false
        if (answer is Loaded.Problem && answer.reason == LIST_CHANGED && from != null && restarts < RESTARTS_AT_MOST) {
            restart()
            return
        }
        if (answer !is Loaded.Ready) {
            // A library never answers Loading; were it to, it is a failure like any other.
            problem = answer as? Loaded.Problem ?: Loaded.Problem(GENERAL_REASON, Action.RETRY)
            publish()
            return
        }
        problem = null
        // The first page of a start takes the place of anything shown before it.
        val before = if (from == null) emptyList() else titles
        titles = before + answer.value.titles
        // A cursor already asked for would go round the same pages for ever.
        next = answer.value.next?.takeUnless(asked::contains)
        publish()
        check()
    }

    private fun publish() {
        val failed = problem
        // A server that has signed the TV out shows nothing more, so sign-in ends whichever page it answered.
        val ends = failed != null && (titles.isEmpty() || failed.action == Action.SIGN_IN)
        val list = if (ends) {
            SearchList.Problem(failed)
        } else {
            SearchList.Ready(titles, complete = next == null && failed == null, pageFailed = failed != null)
        }
        beforeShown(list)
        shown = list
    }
}

// How many results a list shows.
internal fun SearchList.count(): Int = when (this) {
    is SearchList.Ready -> titles.size
    is SearchList.Loading -> earlier.size
    is SearchList.Problem -> 0
}
