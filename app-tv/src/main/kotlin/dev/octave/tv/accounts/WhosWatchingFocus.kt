package dev.octave.tv.accounts

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Rect
import kotlinx.coroutines.delay
import dev.octave.design.OctaveTokensTvDark as Tokens

// What can take focus in each account's row, by account, in the order drawn.
internal typealias FocusRows = Map<String, List<String>>

internal const val ADD_KEY = "add"
internal const val ADD_PROFILE_KEY = "add-profile"

// The disc or button focus is on its way to. It draws the ring and the lift as if focus had got there, so that the
// screen's first frame has them.
internal val LocalAwaited = compositionLocalOf<String?> { null }

// Whether there was still nothing to choose once the time a quick answer has was up: the screen then shows that it is
// loading.
@Composable
internal fun rememberSlow(settled: Boolean): Boolean {
    val settledNow by rememberUpdatedState(settled)
    var slow by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(Tokens.sysMotionDurationPatience.toLong())
        slow = !settledNow
    }
    return slow
}

// Where focus goes on Who's watching? as its rows come, change and go. Each disc and button has a key of its own.
internal class WhosWatchingFocus {
    private val requesters = mutableMapOf<String, FocusRequester>()

    // The disc or button focused last, and the rows as they were drawn then.
    var focused by mutableStateOf<String?>(null)
        private set
    private var drawn: FocusRows = emptyMap()

    var placed by mutableStateOf(false)
        private set

    // Where Add a profile is drawn, for the menu it opens.
    var addProfileBounds = Rect.Zero

    fun requester(key: String): FocusRequester = requesters.getOrPut(key) { FocusRequester() }

    fun focused(key: String) {
        focused = key
        placed = true
    }

    // Once the rows are drawn again, after another screen has taken their place, focus goes to `key`.
    fun returnTo(key: String) {
        focused = key
        placed = false
    }

    fun drawn(rows: FocusRows) {
        drawn = rows
    }

    // Where focus must be put once `rows` are drawn; null where it is well, or has nowhere to go yet. Asked before they
    // are drawn: a focused disc that goes lets focus fall on whatever is nearest. `waiting` while more rows may still
    // come that hold one of the `preferred`.
    fun aim(rows: FocusRows, preferred: List<String>, waiting: Boolean): String? {
        val here = focused ?: return first(rows, preferred, waiting)
        if (here == ADD_KEY) return null
        val before = drawn.entries.firstOrNull { here in it.value }
        val rowNow = rows.entries.firstOrNull { here in it.value }
        // Add a profile goes on to another account's row as its own goes: it is drawn afresh there, without focus.
        if (rowNow != null) return here.takeUnless { placed && before?.key == rowNow.key }
        val account = before ?: return anywhere(rows)
        val now = rows[account.key].orEmpty()
        // Try again, whose key is its account's, gives way to the profiles as a first focus does.
        if (here == account.key && now.isNotEmpty()) return first(mapOf(account.key to now), preferred, waiting = false)
        val discs = now - ADD_PROFILE_KEY
        return discs.getOrNull(account.value.indexOf(here)) ?: discs.lastOrNull() ?: anywhere(rows)
    }

    private fun first(rows: FocusRows, preferred: List<String>, waiting: Boolean): String? {
        val keys = rows.values.flatten()
        val wanted = preferred.firstOrNull { it in keys }
        if (wanted != null) return wanted
        return if (waiting) null else anywhere(rows)
    }

    private fun anywhere(rows: FocusRows): String = rows.values.flatten().firstOrNull() ?: ADD_KEY
}
