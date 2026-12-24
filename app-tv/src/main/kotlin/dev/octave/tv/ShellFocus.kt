package dev.octave.tv

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos

// Where focus waits between the side menu and the screen beside it, kept while the shell is drawn: the flags that say
// what the next screen drawn does with focus, and the rules that read them.
internal class ShellFocus(private val rail: RailState, private val menu: MenuScreens) {
    // Back to Home keeps focus on the menu: the screen drawn next leaves it there (`railHolds`), unless Right was
    // pressed before it was drawn (`rightWaiting`).
    private var railHolds by mutableStateOf(false)
    private var rightWaiting by mutableStateOf(false)
    var enterWhenUncovered by mutableStateOf(false)

    // Who's watching?, closing, returns focus to the profile's row; `swallowBackOnReturn` keeps the Back that arrived
    // meanwhile from leaving the screen a second time.
    var returnedToAccount by mutableStateOf(false)
        private set
    private var swallowBackOnReturn by mutableStateOf(false)

    // A row of the menu was chosen: the screen opened takes no hold from before.
    fun rowChosen() {
        rightWaiting = false
        railHolds = false
    }

    // The menu opens Home, which keeps focus on the menu where it is drawn afresh (`holdsMenu`).
    fun homeOpened(holdsMenu: Boolean) {
        rightWaiting = false
        railHolds = holdsMenu
    }

    // Right was pressed before the chosen screen was drawn.
    fun rightPressedEarly() {
        rightWaiting = true
    }

    fun whosWatchingClosed() {
        returnedToAccount = true
        swallowBackOnReturn = true
    }

    fun accountRowFocused() {
        returnedToAccount = false
        swallowBackOnReturn = false
    }

    // A Back that arrived while Who's watching? was closing, held until focus reached the Account row, stops there.
    fun swallowReturnedBack(): Boolean {
        if (!swallowBackOnReturn) return false
        swallowBackOnReturn = false
        return true
    }

    // Whether what is drawn of a screen takes focus as it comes: its placeholders, its titles, or a failed list's Try
    // again. The first of them settles it: focus goes to it from a page or the player, where Right was pressed before
    // it was drawn, or where the viewer is still on the row that chose it; a hold leaves focus on the menu, taken back
    // there if a page closing took it away. What replaces it, and a Home built anew, only takes focus over from it: a
    // viewer who has gone into the menu stays there.
    fun takesFocus(tab: Tab, shown: ShownScreen): Boolean {
        // Another tab was chosen as the answer landed.
        if (menu.tab != tab) return false
        val first = !shown.drawn
        val enters = rightWaiting
        val holds = railHolds
        shown.drawn = true
        rightWaiting = false
        railHolds = false
        if (away()) return false
        if (enters) return true
        if (holds) {
            if (!rail.hasFocus) rail.focus(tab)
            return false
        }
        return !rail.hasFocus || first && rail.isOn(tab)
    }

    // Settings or Who's watching?, open or closing, keeps focus from everything drawn under it.
    fun away() = menu.whosWatchingOpen || menu.settingsOpen || returnedToAccount

    // A list with nothing in it has nothing to take focus, so it goes to the menu: to the current row, unless the viewer
    // is on another, and never from Settings or Who's watching?. Back to Home has left it there already.
    fun restOnRail() {
        rightWaiting = false
        railHolds = false
        if (away() || rail.hasFocus) return
        rail.focus(menu.tab)
    }
}

// One of the menu's screens, from when it is shown until another takes its place: whether anything of it has been drawn,
// its placeholders included, and whether its placeholders stand, or stood until what is replacing them now. While that
// differs from whether the screen is loading, focus is on its way to what has just been drawn.
internal class ShownScreen {
    var drawn = false
    var hadPlaceholders by mutableStateOf(false)
        private set

    // Told each time the screen starts or stops loading.
    suspend fun loadingChanged(loading: Boolean) {
        // Focus reaches what replaces the placeholders in the frame that draws it, and shows there in the next.
        if (!loading) repeat(2) { withFrameNanos {} }
        hadPlaceholders = loading
    }
}
