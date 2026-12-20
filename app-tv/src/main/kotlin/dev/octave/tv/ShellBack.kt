package dev.octave.tv

import dev.octave.tv.accounts.AccountMenuState
import dev.octave.tv.player.PlayerControls
import dev.octave.tv.search.SearchState
import dev.octave.tv.settings.SettingsState

// What Back does, once the shell is drawn: which screen takes it first, and where it goes when none keeps it. Built
// afresh as the shell is drawn, from the screens as drawn then.
//
// Settings, then a page's sheets and parts, then a grid's sheet, controls and letters take Back first; then Back
// opens the menu on the current row, the page where it is. From the menu, Back closes a page, or beside Films,
// Shows, Settings or Search opens Home.
internal class ShellBack(
    private val menu: MenuScreens,
    private val layers: ShellLayers,
    private val focus: ShellFocus,
    private val navigation: ShellNavigation,
    private val rail: RailState,
    private val tabs: TabStates,
    private val search: SearchState,
    private val settings: SettingsState?,
    private val accountMenu: AccountMenuState?,
    private val player: PlayerControls?,
) {
    // Back from a screen, which keeps it for itself where it has parts to close.
    fun stays(): Boolean =
        focus.swallowReturnedBack() || playerBack() || accountMenuBack() || settingsBack() || layers.pageBack() ||
            screenBack()

    // Back from the menu.
    fun leavesRail(): Boolean =
        focus.swallowReturnedBack() || navigation.closeAccountMenu() || navigation.closeSettings() ||
            layers.closeShownPage() || navigation.closeSearch() || navigation.backToHome()

    // Back in the player closes a menu or hides the band first; with nothing on screen it leaves the film.
    private fun playerBack(): Boolean {
        val shown = player ?: return false
        if (!shown.back()) layers.stopPlaying()
        return true
    }

    private fun accountMenuBack(): Boolean = accountMenu?.back() == true

    // Back in Settings steps out a pane; from the sections it opens the menu, on Settings.
    private fun settingsBack(): Boolean {
        val shown = settings ?: return false
        if (!shown.back()) rail.focus(MenuRow.Settings)
        return true
    }

    // Search's, or a grid's, own steps back.
    private fun screenBack(): Boolean =
        if (menu.searchOpen) search.back() else tabs.gridOn(menu.tab)?.back() == true
}
