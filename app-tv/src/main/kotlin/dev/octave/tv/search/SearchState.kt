package dev.octave.tv.search

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import dev.octave.contract.Action
import dev.octave.tv.library.Library
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// The search starts this long after the last key.
internal const val SETTLE_MS = 300L

// What Search shows.
internal sealed interface SearchShown {
    // Nothing typed yet.
    data object Hint : SearchShown

    // A query with no letter or digit, which finds nothing and is never sent.
    data class NoMatch(val query: String) : SearchShown

    data class Searched(val loader: SearchLoader) : SearchShown
}

// Search while Octave runs: what the field holds, what it found, and where focus was, so the screen comes back as the
// viewer left it. It goes with the app shell, so a sign-out or a change of account clears it. Every call is on the
// main thread; only the library's answers are waited for off it.
internal class SearchState(private val library: Library, private val scope: CoroutineScope) {
    var field by mutableStateOf("")
        private set

    var shown: SearchShown by mutableStateOf(SearchShown.Hint)
        private set

    // One for each key, so the one last used takes focus as the viewer returns.
    val keys = KEYS.associateWith { FocusRequester() }
    private val results = mutableMapOf<Int, FocusRequester>()

    // Where the results are scrolled to, kept while a title's page covers them.
    val list = LazyListState()

    // The key focus was last on, and the result.
    private var lastKey = KEYS.first()
    var lastResult: Int? by mutableStateOf(null)
        private set
    var inResults = false
        private set

    // Try again was pressed: the results it brings take focus at the first.
    private var firstResultFocus = false

    // Whether the keyboard holds Voice, which ends its last row.
    var voiceShown = false

    private var settling: Job? = null
    private var searched = ""

    fun type(text: String) {
        field = (field + text).takeCharacters(QUERY_LIMIT)
        settle()
    }

    fun delete() {
        if (field.isEmpty()) return
        field = field.substring(0, field.offsetByCodePoints(field.length, -1))
        settle()
    }

    // What was heard takes the field's place and is searched for at once.
    fun replace(text: String) {
        field = text.takeCharacters(QUERY_LIMIT)
        searchNow()
    }

    // Enter: no wait.
    fun searchNow() {
        settling?.cancel()
        search(cleanQuery(field))
    }

    fun result(index: Int): FocusRequester = results.getOrPut(index) { FocusRequester() }

    fun focusedKey(key: String) {
        lastKey = key
        inResults = false
    }

    fun focusedResult(index: Int) {
        lastResult = index
        inResults = true
    }

    // Opening Search, Right from the rail, or Back from a title's page: where focus was last, else the first key.
    fun focusLast() {
        val index = lastResult
        // The result may have gone while a title's page covered Search, with a shorter list or none.
        val count = (shown as? SearchShown.Searched)?.loader?.shown?.count() ?: 0
        if (inResults && index != null && index < count) {
            result(index).requestFocus()
            return
        }
        inResults = false
        keys.getValue(lastKey).requestFocus()
    }

    // A result about to go, with a shorter list or none, gives focus to the keys while it is still there to leave.
    private fun leaving(list: SearchList) {
        // Results after Try again take focus only if the viewer is still beside the keys, read while focus is still
        // where they left it.
        if (!inResults) firstResultFocus = false
        val index = lastResult ?: return
        if (inResults && index >= list.count()) back()
    }

    // Keys typed since the last search, still settling: Enter searches for them.
    fun unsearched(): Boolean = cleanQuery(field) != searched

    // Focus is somewhere beside the keyboard: on a result, or on Try again.
    fun enteredResults() {
        inResults = true
    }

    // Opening Search afresh: focus goes to the key last used, not to a result.
    fun leaveResults() {
        inResults = false
    }

    // The server said, answering the search, that the TV must sign in again.
    fun endedSignIn(): Boolean {
        val list = (shown as? SearchShown.Searched)?.loader?.shown
        return (list as? SearchList.Problem)?.problem?.action == Action.SIGN_IN
    }

    // Left from the results' first column: the keyboard, at the end of the row focus left it from.
    fun keyBesideResults(): FocusRequester = keys.getValue(rowEnd(lastKey, voiceShown))

    // Answers whether Back stays on Search: from the results it goes to the keyboard.
    fun back(): Boolean {
        if (!inResults) return false
        inResults = false
        keys.getValue(lastKey).requestFocus()
        return true
    }

    // Try again keeps focus while Octave asks again; the results it brings take focus at the first.
    fun retry() {
        val loader = (shown as? SearchShown.Searched)?.loader ?: return
        firstResultFocus = true
        loader.retry()
    }

    // Once, as results arrive after Try again, unless the viewer had left it for the keys meanwhile.
    fun takeFirstResultFocus(): Boolean {
        if (!firstResultFocus) return false
        firstResultFocus = false
        return true
    }

    // An emptied field is empty at once; anything else waits for the keys to settle.
    private fun settle() {
        settling?.cancel()
        val query = cleanQuery(field)
        if (query.isEmpty()) {
            search(query)
            return
        }
        settling = scope.launch {
            delay(SETTLE_MS)
            search(query)
        }
    }

    // The latest query wins: the loader it replaces is stopped, and its answers are no longer drawn.
    private fun search(query: String) {
        if (query == searched) return
        searched = query
        // The result focus was on goes with the results it was among.
        back()
        firstResultFocus = false
        val earlier = (shown as? SearchShown.Searched)?.loader
        earlier?.stop()
        lastResult = null
        results.clear()
        scope.launch { list.scrollToItem(0) }
        shown = when {
            query.isEmpty() -> SearchShown.Hint
            findsNothing(query) -> SearchShown.NoMatch(query)
            else -> SearchShown.Searched(
                SearchLoader(query, earlier?.earlierTitles().orEmpty(), library, scope, ::leaving).also { it.start() },
            )
        }
    }
}
