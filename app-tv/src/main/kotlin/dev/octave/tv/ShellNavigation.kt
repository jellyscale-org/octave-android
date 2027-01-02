package dev.octave.tv

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import dev.octave.tv.grid.GridState
import dev.octave.tv.home.HomeState
import dev.octave.tv.library.LibraryLists
import dev.octave.tv.library.Loaded
import dev.octave.tv.library.readyValue
import dev.octave.tv.search.SearchState
import dev.octave.tv.settings.SettingsState
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineScope

// Which screen the side menu has open: a tab's, Search or Settings, and whether Who's watching? lies over it. Kept while
// Android rebuilds Octave.
internal class MenuScreens {
    var tab by mutableStateOf(Tab.Home)
    var searchOpen by mutableStateOf(false)
    var settingsOpen by mutableStateOf(false)
    var whosWatchingOpen by mutableStateOf(false)

    companion object {
        val saver = listSaver<MenuScreens, Any>(
            save = { listOf(it.tab.name, it.searchOpen, it.settingsOpen, it.whosWatchingOpen) },
            restore = { saved ->
                MenuScreens().apply {
                    tab = Tab.valueOf(saved[0] as String)
                    searchOpen = saved[1] as Boolean
                    settingsOpen = saved[2] as Boolean
                    whosWatchingOpen = saved[3] as Boolean
                }
            },
        )
    }
}

// What each tab's screen is: Home and each grid exist once their titles have come, and there are some; until then, the
// tab's titles loading, a problem, or none.
internal class TabStates(
    private val lists: LibraryLists,
    val home: HomeState?,
    private val films: GridState?,
    private val shows: GridState?,
) {
    fun gridOn(shown: Tab): GridState? = when (shown) {
        Tab.Films -> films
        Tab.Shows -> shows
        Tab.Home -> null
    }

    // What a tab's titles are while it has no screen of them: loading, a problem, or none.
    fun listOn(shown: Tab): Loaded<*> = when (shown) {
        Tab.Home -> lists.home
        Tab.Films -> lists.films.titles
        Tab.Shows -> lists.shows.titles
    }

    fun ensure(shown: Tab) = when (shown) {
        Tab.Home -> Unit
        Tab.Films -> lists.films.ensure()
        Tab.Shows -> lists.shows.ensure()
    }

    fun retry(shown: Tab) = when (shown) {
        Tab.Home -> lists.loadHome()
        Tab.Films -> lists.films.load()
        Tab.Shows -> lists.shows.load()
    }

    // Whether the viewer can narrow a tab's titles by genre.
    fun hasGenres(shown: Tab): Boolean = when (shown) {
        Tab.Home -> false
        Tab.Films -> lists.films.genres.isNotEmpty()
        Tab.Shows -> lists.shows.genres.isNotEmpty()
    }

    // Whether a tab's first titles, or the lead Home chooses from them, are still to come. A grid whose filters have
    // changed waits for its titles itself.
    fun isLoading(shown: Tab): Boolean {
        if (shown != Tab.Home) return gridOn(shown) == null && listOn(shown) == Loaded.Loading
        if (home != null) return false
        // Where Home's own list failed or is empty, it says so without waiting for Continue watching.
        return lists.home == Loaded.Loading || !lists.home.readyValue().isNullOrEmpty()
    }

    // What tells one tab's screen from another's, and a Home opened afresh from the one before.
    fun screenOn(shown: Tab): Any {
        if (isLoading(shown)) return shown
        if (shown == Tab.Home) return home ?: lists.home
        return gridOn(shown) ?: listOn(shown)
    }
}

// Choosing a row of the side menu, and Right from it: which screen opens, and where focus goes as it does. Built
// afresh as the shell is drawn, from the screens as drawn then. `composed` holds the screen last composed.
internal class ShellNavigation(
    private val menu: MenuScreens,
    private val layers: ShellLayers,
    private val focus: ShellFocus,
    private val rail: RailState,
    private val tabs: TabStates,
    private val search: SearchState,
    private val settings: SettingsState?,
    private val account: AccountChoices?,
    private val composed: AtomicReference<Any>,
    private val standIn: FocusRequester,
    private val gate: KeyGate,
    private val scope: CoroutineScope,
    private val openGate: () -> Unit,
) {
    // Select on a row of the side menu.
    fun select(row: MenuRow) = when (row) {
        MenuRow.Account -> openWhosWatching()
        MenuRow.Search -> openSearch()
        MenuRow.Home -> choose(Tab.Home)
        MenuRow.Films -> choose(Tab.Films)
        MenuRow.Shows -> choose(Tab.Shows)
        MenuRow.Settings -> openSettings()
    }

    private fun isComposed(shown: Tab) = composed.get() === tabs.screenOn(shown)

    // Settings', the screen's or the page's last focus, or what stands in for titles: a placeholder while they load, or a
    // failed list's Try again. Where there are none, focus stays on the rail.
    fun focusScreen() {
        settings?.let { shown ->
            shown.focusHere()
            return
        }
        val shownPage = layers.page
        if (shownPage != null) {
            if (composed.get() === shownPage) shownPage.focusLast()
            return
        }
        if (menu.searchOpen) {
            search.focusLast()
            return
        }
        val home = tabs.home
        if (menu.tab == Tab.Home && home != null) {
            home.focusTopRow()
            return
        }
        if (tabs.isLoading(menu.tab) || tabs.screenOn(menu.tab) is Loaded.Problem) {
            standIn.requestFocus()
            return
        }
        tabs.gridOn(menu.tab)?.focusLast()
    }

    // Right from the rail, to what the screen or the page had focused last. It waits for the chosen screen: moving
    // before then would enter the one before, and change its place.
    fun goRight() {
        if (settings == null && layers.page == null && !menu.searchOpen && !isComposed(menu.tab)) {
            focus.rightPressedEarly()
            return
        }
        focusScreen()
        // The next presses wait a frame, so a Back right after Right is judged where focus landed.
        holdGateForFrame(gate, scope, openGate)
    }

    // Choosing a screen closes a page, Settings or Search over it and opens the screen; focus moves into it once it is
    // ready, if the viewer is still on its row then. A screen drawn afresh takes focus as it is drawn (`takesFocus`);
    // one already drawn under Settings, once Settings has gone, or still drawn because the screen chosen meanwhile
    // never was (`enterWhenUncovered`). The screen already showing is entered at once, with no reload.
    private fun choose(selected: Tab) {
        val drawnAlready = selected == menu.tab && layers.page == null && !menu.searchOpen
        if (drawnAlready && !menu.settingsOpen) return goRight()
        val stillDrawn = layers.page == null && !menu.searchOpen && isComposed(selected)
        menu.settingsOpen = false
        menu.searchOpen = false
        focus.rowChosen()
        if (layers.page != null) layers.closePage()
        menu.tab = selected
        tabs.ensure(selected)
        focus.enterWhenUncovered = drawnAlready || stillDrawn
    }

    fun backToHome(): Boolean {
        if (menu.tab == Tab.Home) return false
        focus.homeOpened(holdsMenu = true)
        menu.tab = Tab.Home
        // From a screen that hides the menu, Home's row takes focus once the menu is drawn again.
        if (rail.hasFocus) rail.focus(Tab.Home)
        return true
    }

    // Settings in place of the screen, closing a title's page over it. From the menu beside Settings already open,
    // focus goes back to where it was on the page.
    private fun openSettings() {
        settings?.let { shown ->
            shown.focusHere()
            return
        }
        menu.searchOpen = false
        focus.rowChosen()
        if (layers.page != null) layers.closePage()
        menu.settingsOpen = true
        gate.close()
    }

    // Back on the menu beside Settings opens Home, with focus kept on Home's row.
    fun closeSettings(): Boolean {
        if (!menu.settingsOpen) return false
        menu.settingsOpen = false
        // Home drawn under Settings already stays as it is; drawn afresh, it leaves focus on the menu.
        focus.homeOpened(holdsMenu = menu.tab != Tab.Home)
        menu.tab = Tab.Home
        rail.focus(Tab.Home)
        return true
    }

    // Search in place of the screen or page, with focus on the key last used, else the first. The side menu's Search
    // row opens it.
    private fun openSearch() {
        menu.settingsOpen = false
        focus.rowChosen()
        search.leaveResults()
        // Search already drawn, under Settings or the menu at most, takes focus at once: it is not drawn again.
        if (menu.searchOpen && layers.page == null) {
            search.focusLast()
            return
        }
        if (layers.page != null) layers.closePage()
        menu.searchOpen = true
        gate.close()
    }

    // Back on the menu beside Search opens Home, with focus kept on Home's row.
    fun closeSearch(): Boolean {
        if (!menu.searchOpen) return false
        menu.searchOpen = false
        focus.homeOpened(holdsMenu = true)
        menu.tab = Tab.Home
        rail.focus(Tab.Home)
        return true
    }

    // Who's watching? over the whole screen, which stays as it is underneath for Back.
    private fun openWhosWatching() {
        account?.profiles?.clearNotices()
        menu.whosWatchingOpen = true
        gate.close()
    }

    // Back from Who's watching? shows the screen again, with focus on the profile's row.
    fun closeWhosWatching(): Boolean {
        if (!menu.whosWatchingOpen) return false
        menu.whosWatchingOpen = false
        focus.whosWatchingClosed()
        gate.close()
        return true
    }
}
