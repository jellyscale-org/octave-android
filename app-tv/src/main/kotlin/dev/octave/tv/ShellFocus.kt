package dev.octave.tv

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

// Where focus waits between the side menu and the screen beside it, kept while the shell is drawn: the flags that say
// what the next screen drawn does with focus, and the rules that read them.
internal class ShellFocus(private val rail: RailState, private val menu: MenuScreens) {
    // Back to Home keeps focus on the menu: the screen drawn next leaves it there (`railHolds`), unless Right was
    // pressed before it was drawn (`rightWaiting`).
    private var railHolds by mutableStateOf(false)
    private var rightWaiting by mutableStateOf(false)
    var enterWhenUncovered by mutableStateOf(false)

    // The account menu, closing, returns focus to the account's row; `swallowBackOnReturn` keeps the Back that arrived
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

    fun accountMenuClosed() {
        returnedToAccount = true
        swallowBackOnReturn = true
    }

    fun accountRowFocused() {
        returnedToAccount = false
        swallowBackOnReturn = false
    }

    // A Back that arrived while the account menu was closing, held until focus reached the Account row, stops there.
    fun swallowReturnedBack(): Boolean {
        if (!swallowBackOnReturn) return false
        swallowBackOnReturn = false
        return true
    }

    // Whether a screen takes focus as it is drawn: from a page or the player, where Right was pressed before it was
    // drawn, or where its titles arrive while the viewer waits on its button; never otherwise after it was chosen,
    // when focus stays on the rail, taken back there if a page closing took it away.
    fun takesFocus(shown: Tab): Boolean {
        if (rightWaiting) {
            rightWaiting = false
            railHolds = false
            return true
        }
        if (railHolds) {
            railHolds = false
            if (!rail.hasFocus) rail.focus(shown)
            return false
        }
        return !rail.hasFocus || rail.isOn(shown)
    }

    // While nothing on the screen can take focus, it rests on the rail's current button.
    fun restOnRail() {
        rail.focus(menu.tab)
    }

    // Settings or the account menu, open or closing, keeps focus from everything drawn under it.
    fun away() = menu.accountMenuOpen || menu.settingsOpen || returnedToAccount

    // A list loading, or with nothing in it, leaves focus on the menu: on the row the viewer is on, else on the current
    // one, never taken from Settings or the account menu. Back to Home has left it there already.
    fun restListOnRail() {
        railHolds = false
        if (away() || rail.hasFocus) return
        restOnRail()
    }
}
