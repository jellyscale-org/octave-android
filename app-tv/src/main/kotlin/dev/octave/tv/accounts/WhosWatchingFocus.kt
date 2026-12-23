package dev.octave.tv.accounts

import androidx.compose.ui.focus.FocusRequester

// What can take focus in each account's row, by account, in the order drawn.
internal typealias FocusRows = Map<String, List<String>>

internal const val ADD_KEY = "add"

// Where focus goes on Who's watching? as its rows come, change and go. Each disc and button has a key of its own.
internal class WhosWatchingFocus {
    private val requesters = mutableMapOf<String, FocusRequester>()

    // The disc or button focused last, and the rows as they were drawn then.
    private var focused: String? = null
    private var drawn: FocusRows = emptyMap()

    val placed: Boolean get() = focused != null

    fun requester(key: String): FocusRequester = requesters.getOrPut(key) { FocusRequester() }

    fun focused(key: String) {
        focused = key
    }

    fun drawn(rows: FocusRows) {
        drawn = rows
    }

    // Where focus must be put once `rows` are drawn; null where it is well, or has nowhere to go yet. Asked before they
    // are drawn: a focused disc that goes lets focus fall on whatever is nearest. `waiting` while more rows may still
    // come that hold one of the `preferred`.
    fun aim(rows: FocusRows, preferred: List<String>, waiting: Boolean): String? {
        val here = focused ?: return first(rows, preferred, waiting)
        if (here == ADD_KEY || rows.values.any { here in it }) return null
        val account = drawn.entries.firstOrNull { here in it.value } ?: return anywhere(rows)
        val now = rows[account.key].orEmpty()
        // Try again, whose key is its account's, gives way to the profiles as a first focus does.
        if (here == account.key && now.isNotEmpty()) return first(mapOf(account.key to now), preferred, waiting = false)
        return now.getOrNull(account.value.indexOf(here)) ?: now.lastOrNull() ?: anywhere(rows)
    }

    private fun first(rows: FocusRows, preferred: List<String>, waiting: Boolean): String? {
        val keys = rows.values.flatten()
        val wanted = preferred.firstOrNull { it in keys }
        if (wanted != null) return wanted
        return if (waiting) null else anywhere(rows)
    }

    private fun anywhere(rows: FocusRows): String = rows.values.flatten().firstOrNull() ?: ADD_KEY
}
