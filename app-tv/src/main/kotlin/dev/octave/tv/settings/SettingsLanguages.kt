package dev.octave.tv.settings

import androidx.compose.ui.input.key.Key
import dev.octave.session.SignedInServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// The languages of the sign-in in use; none in the moment between another taking its place and its own being asked for.
internal val SettingsState.shownLanguages: ProfileLanguages?
    get() = languages?.takeIf { it.signedIn === activeAccount }

internal fun SettingsState.languageChoices(): List<Choice> {
    val profile = shownLanguages ?: return emptyList()
    if (profile.failed) return listOf(Choice.LanguagesRetry)
    return profile.shown?.rows.orEmpty().map(Choice::Language)
}

// Asks for the languages of the sign-in now in use. What another one had on the page goes at once.
internal fun SettingsState.bindLanguages(active: SignedInServer?) {
    val before = languages
    if (before?.signedIn === active) return
    before?.stopLoading()
    languageMenu = null
    languages = active?.let { ProfileLanguages(it, scope, ::recheckProfile, ::languagesAnswered) }
    languages?.load()
    if (before == null || section != Section.Languages) return
    inChoices = false
    row = 0
    refocusOnPage()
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

private fun SettingsState.languagesAnswered(from: ProfileLanguages, answer: LanguagesAnswer) {
    if (from !== languages) return
    when (answer) {
        LanguagesAnswer.Loaded -> Unit
        LanguagesAnswer.LoadedAgain -> if (inChoices) focusLanguageRow(0)
        LanguagesAnswer.NotLoaded -> focusLanguageRow(0)
        LanguagesAnswer.NotSaved -> rowsWentBack(from.unsaved)
        LanguagesAnswer.SignInEnded -> scope.launch {
            withContext(Dispatchers.IO) { from.signedIn.signOut() }
            onSignInEnded()
        }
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
