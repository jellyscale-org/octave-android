package dev.octave.tv.settings

import androidx.compose.ui.input.key.Key

// The languages of the sign-in in use; none in the moment between another taking its place and its own being asked for.
internal val SettingsState.shownLanguages: ProfileLanguages?
    get() = languages?.takeIf { it.signedIn === activeAccount }

internal fun SettingsState.languageChoices(): List<Choice> {
    val profile = shownLanguages ?: return emptyList()
    if (profile.failed) return listOf(Choice.LanguagesRetry)
    return profile.shown?.rows.orEmpty().map(Choice::Language)
}

// The profile may have been removed elsewhere while another section was open. Reaching this one after a failure, Try
// again has focus.
internal fun SettingsState.openLanguagesSection() {
    shownLanguages?.askWhoseAgain()
    if (shownLanguages?.failed != true) return
    inChoices = true
    row = 0
    refocus()
}

// Arriving, they move no focus from the sections; Try again gives way to the first row.
internal fun SettingsState.languagesAnswered(from: ProfileLanguages, answer: LanguagesAnswer) {
    when (answer) {
        LanguagesAnswer.LoadedAgain -> if (inChoices) focusLanguageRow(0)
        LanguagesAnswer.NotSaved -> rowsWentBack(from.unsaved)
        LanguagesAnswer.Loaded, LanguagesAnswer.NotLoaded, LanguagesAnswer.SignInEnded -> Unit
    }
}

private fun SettingsState.focusLanguageRow(index: Int) {
    if (section != Section.Languages) return
    inChoices = true
    row = index
    refocusOnPage()
}

// A choice that wasn't saved can take the subtitles' language with it, and with it the row or menu that had focus. A
// menu open on one of the `unsaved` rows still marks that choice, so it closes on its row, which says so.
private fun SettingsState.rowsWentBack(unsaved: Set<LanguageRow>) {
    if (section != Section.Languages || !inChoices) return
    val last = languageChoices().lastIndex
    if (row <= last && languageMenu?.row !in unsaved) return
    languageMenu = null
    focusLanguageRow(row.coerceAtMost(last))
}

internal fun SettingsState.openLanguageMenu(row: LanguageRow) {
    val shown = shownLanguages?.shown ?: return
    val options = shown.optionsOf(row, viewer)
    val inUse = options.indexOf(shown.valueOf(row, interfaceLanguage(viewer))).coerceAtLeast(0)
    languageMenu = LanguageMenu(row, options, inUse)
    refocus()
}

internal fun SettingsState.closeLanguageMenu() {
    languageMenu = null
    refocus()
}

// Up and Down along the menu, stopping at its ends; Left and Right do nothing.
internal fun SettingsState.pressLanguageMenu(menu: LanguageMenu, key: Key) {
    when (key) {
        Key.DirectionUp -> menu.index = (menu.index - 1).coerceAtLeast(0)
        Key.DirectionDown -> menu.index = (menu.index + 1).coerceAtMost(menu.options.lastIndex)
        Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> chooseLanguage(menu, menu.index)
    }
}

internal fun SettingsState.chooseLanguage(menu: LanguageMenu, index: Int) {
    shownLanguages?.choose(menu.row, menu.options[index], interfaceLanguage(viewer))
    closeLanguageMenu()
}

internal fun languageOptionKey(index: Int): String = "language-option-$index"
