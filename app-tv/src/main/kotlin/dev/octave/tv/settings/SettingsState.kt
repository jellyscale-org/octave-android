package dev.octave.tv.settings

import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import dev.octave.player.SoundFormat
import dev.octave.session.SignedInServer
import dev.octave.tv.Account
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Locale

private const val KEY_TEXT = "text"

private val SELECT = setOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter)

private val NEED_AN_ACCOUNT = setOf(Section.Languages, Section.SharedScreen, Section.SignedInDevices)

// Where focus is on the Settings page, and how the remote moves it. `account` holds the sign-ins Shared screen can open
// straight to, where the build signs in; without one there is no Shared screen or Signed-in devices. `holdPresses`
// makes presses wait for a new pane's focus; `onLeft` takes focus to the rail. `readReported` answers which sound formats
// this TV's sound output takes as they are, off the main thread, and `soundOutputChanges` says when that may have changed;
// `openTvSoundSettings` opens the TV's settings, to find its sound settings in. Languages are named in the `viewer`'s.
internal class SettingsState(
    private val store: KeptSettings,
    internal val scope: CoroutineScope,
    private val choices: () -> KeptChoices,
    private val account: Account?,
    internal val viewer: Locale,
    private val readReported: () -> Set<SoundFormat>,
    private val soundOutputChanges: Flow<Unit>,
    private val openTvSoundSettings: () -> Unit,
    private val holdPresses: () -> Unit,
    private val onLeft: () -> Unit,
    internal val onSignInEnded: () -> Unit = {},
) {
    val sections: List<Section> = Section.entries.filter { it !in NEED_AN_ACCOUNT || account != null }

    val devices = DevicesState(scope, onSignInEnded)

    // The languages of the sign-in in use, and the menu open at one of their rows.
    internal var languages by mutableStateOf<ProfileLanguages?>(null)
    internal var languageMenu by mutableStateOf<LanguageMenu?>(null)

    // Where each row a menu opens beside is drawn, by its key.
    internal val rowBounds = mutableMapOf<String, Rect>()

    // Whether focus is anywhere on the page, rather than in the side menu beside it.
    internal var hasFocus = false

    // The open section, and whether focus is in its choices rather than on it.
    internal var section by mutableStateOf(sections.first())
    internal var inChoices by mutableStateOf(false)
    var pane by mutableStateOf(Pane.Choices)
        private set
    internal var row by mutableIntStateOf(0)
    var licence by mutableIntStateOf(0)
        private set

    // The device whose sign-out question is open, and which of its two buttons has focus.
    internal var confirmingId by mutableStateOf<String?>(null)
    internal var confirmFocus by mutableStateOf(ConfirmFocus.Cancel)

    // Counts the panes opened, the first included: each one's row takes focus once drawn, and presses wait until then.
    var panesOpened by mutableIntStateOf(1)
        private set

    // The sound formats this TV's sound output takes as they are, as last read; none until the first read.
    var reported by mutableStateOf<Set<SoundFormat>?>(null)
        private set

    // A choice that couldn't be kept, until the next one is.
    var saveFailed by mutableStateOf(false)

    val text = ScrollState(0)

    // A whole number of lines, the text's height less one line, in pixels, set as the text is laid out.
    var textStep = 0f

    private val requesters = mutableMapOf<String, FocusRequester>()

    fun requester(key: String): FocusRequester = requesters.getOrPut(key) { FocusRequester() }

    // The one sign-in this whole TV opens straight to, while it still holds it; none asks each time, as does a sign-in
    // since signed out or removed.
    val straightTo: SignedInServer?
        get() {
            val kept = choices().straightTo ?: return null
            return account?.held?.firstOrNull { fingerprintOf(it) == kept }
        }

    // Whether Octave opens straight to the account in use.
    val goesStraight: Boolean get() = straightTo.let { it != null && it == account?.inUse }

    // The sign-in Octave opens straight to when it is another account than the one in use.
    val straightToAnother: SignedInServer? get() = straightTo?.takeIf { it != account?.inUse }

    internal val activeAccount: SignedInServer? get() = account?.inUse

    // Reads what the sound output takes, as a format may be turned on in the TV's own settings. Same place as the kept
    // settings: off the main thread. One read at a time, in the order asked, so the last one asked is the last kept.
    private val reading = Mutex()

    suspend fun readReport() = reading.withLock {
        reported = withContext(KeptSettings.storeContext) { readReported() }
    }

    // Reads again each time the sound output changes, for as long as this runs.
    suspend fun readReportAsOutputChanges() = soundOutputChanges.collect { readReport() }

    // The rows under the focus changed, as a format took or lost its switch or Automatic took the formats away: the row
    // stays within the list, and focus is given to it again, as the one it was on may be gone.
    internal fun keepFocusOnRow() {
        if (section != Section.Sound || !inChoices || pane != Pane.Choices) return
        row = row.coerceIn(0, (choicesOf(section).size - 1).coerceAtLeast(0))
        refocus()
    }

    fun choicesOf(section: Section): List<Choice> = when (section) {
        Section.Languages -> languageChoices()
        Section.Playback -> playbackChoices
        Section.Sound -> soundChoices()
        Section.SharedScreen -> listOfNotNull(
            Choice.AskEachTime,
            Choice.GoStraight,
            Choice.StraightToAnother.takeIf { straightToAnother != null },
        )
        Section.SignedInDevices -> deviceChoices()
        Section.About -> listOf(Choice.Licences, Choice.Credits)
    }

    fun dispose() {
        devices.dispose()
        languages?.stopLoading()
        languages = null
    }

    // Back steps out a pane, a menu or a sign-out question, changing nothing, then out of the choices: answers false from
    // the sections, where Settings closes.
    fun back(): Boolean {
        if (languageMenu != null) {
            closeLanguageMenu()
            return true
        }
        if (confirmingDevice != null) {
            if (!devicesBusy) closeConfirm()
            return true
        }
        if (!inChoices) return false
        when (pane) {
            Pane.Choices -> toSections()
            Pane.Licences -> backTo(Choice.Licences)
            Pane.Credits -> backTo(Choice.Credits)
            Pane.Text -> openPane(Pane.Licences)
        }
        return true
    }

    // A direction or Select on the page. Every key stays on the page, but Left from the sections, which goes to the
    // rail.
    fun press(key: Key): Boolean {
        languageMenu?.let { menu ->
            pressLanguageMenu(menu, key)
            return true
        }
        if (confirmingDevice != null) {
            pressConfirm(key)
            return true
        }
        when (key) {
            Key.DirectionUp -> move(-1)
            Key.DirectionDown -> move(1)
            Key.DirectionLeft -> left()
            Key.DirectionRight -> if (!inChoices) enterChoices()
            in SELECT -> select()
        }
        return true
    }

    // Where focus goes once a pane is drawn. A menu's row takes it itself, once the list has scrolled to it.
    fun focusHere() {
        if (languageMenu != null) return
        requester(focusedKey()).requestFocus()
    }

    fun focusedKey(): String {
        languageMenu?.let { return languageOptionKey(it.index) }
        if (confirmingDevice != null) return confirmKey(confirmFocus)
        if (!inChoices) return sectionKey(section)
        return when (pane) {
            Pane.Choices -> {
                val shown = choicesOf(section)
                shown.getOrNull(row.coerceIn(0, (shown.size - 1).coerceAtLeast(0)))?.key ?: sectionKey(section)
            }
            Pane.Licences -> LICENCES[licence].name
            Pane.Text, Pane.Credits -> KEY_TEXT
        }
    }

    // Up and Down by whole rows, stopping at the ends; in a text, by whole lines. On the sections, each opens as focus
    // reaches it.
    private fun move(step: Int) {
        if (inChoices && (pane == Pane.Text || pane == Pane.Credits)) {
            text.dispatchRawDelta(step * textStep)
            return
        }
        when {
            !inChoices -> {
                val reached = sections[(sections.indexOf(section) + step).coerceIn(0, sections.lastIndex)]
                if (reached == section) return
                section = reached
                if (section == Section.Languages) openLanguagesSection()
                if (section == Section.SignedInDevices) openDevicesSection()
            }
            pane == Pane.Choices -> {
                val shown = choicesOf(section)
                if (shown.isEmpty()) return
                row = (row + step).coerceIn(0, shown.lastIndex)
            }
            else -> licence = (licence + step).coerceIn(0, LICENCES.lastIndex)
        }
        focusHere()
    }

    private fun left() {
        if (!inChoices) return onLeft()
        toSections()
    }

    private fun select() {
        if (!inChoices) return enterChoices()
        when (pane) {
            Pane.Choices -> choicesOf(section).getOrNull(row)?.let(::choose)
            Pane.Licences -> openPane(Pane.Text)
            Pane.Text, Pane.Credits -> Unit
        }
    }

    // Into the choices, on the one in use, or the first.
    private fun enterChoices() {
        val shown = choicesOf(section)
        if (shown.isEmpty()) return
        row = shown.indexOf(choiceInUse()).coerceAtLeast(0)
        inChoices = true
        focusHere()
    }

    // Under Choose them myself, the formats, once this TV's report is read; under Automatic, nothing below the two.
    private fun soundChoices(): List<Choice> {
        val modes = listOf(Choice.SoundAutomatic, Choice.SoundChosen)
        if (!choices().soundChosen || reported == null) return modes
        return modes + SoundFormat.entries.map(Choice::Sound)
    }

    private fun choiceInUse(): Choice? = when (section) {
        Section.Languages -> null
        Section.Playback -> Choice.Step(choices().skipStep)
        Section.Sound -> if (choices().soundChosen) Choice.SoundChosen else Choice.SoundAutomatic
        Section.SharedScreen -> sharedScreenInUse()
        Section.SignedInDevices -> null
        Section.About -> null
    }

    private fun sharedScreenInUse(): Choice = when {
        goesStraight -> Choice.GoStraight
        straightToAnother != null -> Choice.StraightToAnother
        else -> Choice.AskEachTime
    }

    // A choice applies at once, and focus stays on it.
    private fun choose(choice: Choice) {
        when (choice) {
            is Choice.Language -> openLanguageMenu(choice.row)
            Choice.LanguagesRetry -> shownLanguages?.load() ?: Unit
            is Choice.Step -> save { chooseSkipStep(choice.seconds) }
            Choice.MatchFrameRate -> save { toggleMatchFrameRate() }
            Choice.SoundAutomatic -> save { chooseSound(false) }
            Choice.SoundChosen -> save { chooseSound(true) }
            is Choice.Sound -> chooseFormat(choice.format)
            Choice.AskEachTime -> save { openStraightTo(null) }
            Choice.GoStraight -> {
                val signedIn = account?.inUse ?: return
                save { openStraightTo(fingerprintOf(signedIn)) }
            }
            Choice.StraightToAnother -> Unit
            Choice.Licences -> {
                licence = 0
                openPane(Pane.Licences)
            }
            Choice.Credits -> openPane(Pane.Credits)
            is Choice.Device -> openConfirm(choice.id)
            Choice.DevicesRetry -> retryDevices()
        }
    }

    // A format this TV reports is switched on or off; one it doesn't opens the TV's settings.
    private fun chooseFormat(format: SoundFormat) {
        if (format !in reported.orEmpty()) return openTvSoundSettings()
        save { toggleSoundFormat(format) }
    }

    // Back to the section's choices, on the row that opened the pane.
    private fun backTo(choice: Choice) {
        row = choicesOf(section).indexOf(choice)
        openPane(Pane.Choices)
    }

    // The sections, with the open one's own choices beside them.
    private fun toSections() {
        inChoices = false
        if (pane == Pane.Choices) return focusHere()
        openPane(Pane.Choices)
    }

    // A choice shows once it is kept; one that isn't leaves the old value, with the reason under the choices.
    private fun save(change: suspend KeptSettings.() -> Boolean) {
        scope.launch { saveFailed = !store.change() }
    }

    // A text starts at its top. The pane is drawn afresh: presses wait until its row has focus.
    private fun openPane(next: Pane) {
        if (next == Pane.Text || next == Pane.Credits) text.dispatchRawDelta(-text.value.toFloat())
        pane = next
        refocus()
    }

    internal fun refocus() {
        panesOpened++
        holdPresses()
    }

    // As an answer arrives, which the viewer may have left for the side menu meanwhile: focus is not taken from it.
    internal fun refocusOnPage() {
        if (hasFocus) refocus()
    }
}
