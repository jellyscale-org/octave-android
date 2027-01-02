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
import dev.octave.tv.AccountChoices
import dev.octave.tv.accounts.AccountProfile
import dev.octave.tv.accounts.AccountProfiles
import dev.octave.tv.signin.CURSOR_KEYS
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Locale

private const val KEY_TEXT = "text"

// The sections there are only with an account.
private val ACCOUNT_SECTIONS =
    setOf(Section.Languages, Section.Name, Section.SharedScreen, Section.SignedInDevices, Section.Account)

// The sections whose rows can come and go while focus is on them.
private val CHANGING_SECTIONS = setOf(Section.Sound, Section.SharedScreen)

// Where focus is on the Settings page, and how the remote moves it. `account` holds the account and the profile in
// use, where the build signs in; without one only This TV's own sections and About show. `holdPresses`
// makes presses wait for a new pane's focus; `onLeft` takes focus to the rail. `readReported` answers which sound formats
// this TV's sound output takes as they are, off the main thread, and `soundOutputChanges` says when that may have changed;
// `openTvSoundSettings` opens the TV's settings, to find its sound settings in. Languages are named in the `viewer`'s.
internal class SettingsState(
    private val store: KeptSettings,
    internal val scope: CoroutineScope,
    private val choices: () -> KeptChoices,
    internal val account: AccountChoices?,
    internal val reads: SettingsReads,
    internal val viewer: Locale,
    private val readReported: () -> Set<SoundFormat>,
    private val soundOutputChanges: Flow<Unit>,
    private val openTvSoundSettings: () -> Unit,
    private val holdPresses: () -> Unit,
    private val onLeft: () -> Unit,
) {
    val sections: List<Section>
        get() = Section.entries.filter {
            if (it == Section.SharedScreen) choosesBetween else it !in ACCOUNT_SECTIONS || account != null
        }

    // Whether this TV holds two or more accounts or profiles, so that there is something for Shared screen to choose.
    private val choosesBetween: Boolean
        get() {
            val held = account?.account?.held ?: return false
            if (held.size > 1) return true
            val signIn = activeAccount ?: return false
            val known = account.profiles.profilesOf(signIn) as? AccountProfiles.Ready ?: return false
            return known.profiles.size > 1
        }

    // Shared screen can go while it is open, as the other profile is removed elsewhere: Sound, above it, takes over.
    internal fun keepSectionShown() {
        if (section in sections) return
        section = Section.Sound
        inChoices = false
        focusHere()
    }

    val devices = reads.devices
    val accountQuestions = account?.let { AccountQuestions(scope, it, ::focusHere, ::refocus) }

    // The languages of the sign-in in use, and the menu open at one of their rows.
    internal val languages: ProfileLanguages? get() = reads.languages
    internal val name = account?.let { ProfileName(scope, it.profiles) }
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

    internal val profileInUse: AccountProfile? get() = account?.profiles?.inUse

    val profileName: String? get() = profileInUse?.let { account?.profiles?.nameOf(it) }

    val accountName: String? get() = activeAccount?.let { account?.profiles?.accountName(it) }

    val accountAddress: String? get() = account?.account?.address

    internal val activeAccount: SignedInServer? get() = account?.account?.inUse

    // The account the page last showed, to know when another takes its place.
    internal var seen = activeAccount

    // The one sign-in this whole TV opens straight to, while it still holds it; none asks who's watching, as does a
    // sign-in since signed out or removed.
    private val straightTo: SignedInServer?
        get() {
            val kept = choices().straightTo ?: return null
            return account?.account?.held?.firstOrNull { fingerprintOf(it) == kept }
        }

    // The profile it opens there, once its account's profiles have been read.
    val straightProfile: AccountProfile?
        get() = choices().straightToProfile?.let { account?.profiles?.withFingerprint(it) }

    val straightName: String? get() = straightProfile?.let { account?.profiles?.nameOf(it) }

    // Whether Octave opens straight to the profile in use. A choice kept before accounts had profiles names the sign-in
    // only, and opens the profile it is on.
    val goesStraight: Boolean
        get() {
            val shown = profileInUse ?: return false
            if (straightTo != shown.account) return false
            return choices().straightToProfile.let { it == null || it == shown.fingerprint }
        }

    // Whether Octave opens straight to another profile, which its server hasn't said is removed.
    val goesStraightToAnother: Boolean
        get() {
            val signIn = straightTo ?: return false
            if (goesStraight) return false
            val known = account?.profiles?.profilesOf(signIn) is AccountProfiles.Ready
            return !known || straightProfile != null || choices().straightToProfile == null
        }

    // Reads the name of the profile Octave opens straight to, where it isn't known yet.
    suspend fun readStraightProfile() {
        if (!goesStraightToAnother || straightProfile != null) return
        straightTo?.let { account?.profiles?.refresh(it) }
    }

    // Reads what the sound output takes, as a format may be turned on in the TV's own settings. Same place as the kept
    // settings: off the main thread. One read at a time, in the order asked, so the last one asked is the last kept.
    private val reading = Mutex()

    suspend fun readReport() = reading.withLock {
        reported = withContext(KeptSettings.storeContext) { readReported() }
    }

    // Reads again each time the sound output changes, for as long as this runs.
    suspend fun readReportAsOutputChanges() = soundOutputChanges.collect { readReport() }

    // The rows under the focus changed, as a format took or lost its switch, Automatic took the formats away, or the
    // profile the TV goes straight to was removed: the row stays within the list, and focus is given to it again, as the
    // one it was on may be gone.
    internal fun keepFocusOnRow() {
        if (section !in CHANGING_SECTIONS || !inChoices || pane != Pane.Choices) return
        row = row.coerceIn(0, (choicesOf(section).size - 1).coerceAtLeast(0))
        refocus()
    }

    fun choicesOf(section: Section): List<Choice> = when (section) {
        Section.Languages -> languageChoices()
        Section.Name -> listOf(Choice.Name)
        Section.Playback -> playbackChoices
        Section.Sound -> soundChoices()
        Section.SharedScreen -> listOfNotNull(
            Choice.AskWhosWatching,
            Choice.GoStraight,
            Choice.StraightToAnother.takeIf { goesStraightToAnother },
        )
        Section.SignedInDevices -> deviceChoices()
        Section.Account -> listOf(Choice.UseAnotherAddress, Choice.SignOut)
        Section.About -> listOf(Choice.Licences, Choice.Credits)
    }

    // Hears what arrives while the page is open. A sign-out or choice that failed before this opening is old news.
    fun attach() {
        devices.forgetFailures()
        languages?.forgetUnsaved()
        devices.onLoaded = ::devicesArrived
        devices.onSignedOut = ::deviceSignedOut
        reads.onLanguagesAnswer = ::languagesAnswered
    }

    fun dispose() {
        devices.onLoaded = null
        devices.onSignedOut = null
        reads.onLanguagesAnswer = null
        accountQuestions?.stopWaiting()
    }

    // Back steps out a pane, a menu or a question, changing nothing, then out of the choices: answers false from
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
        askingAccount?.let {
            it.close()
            return true
        }
        if (!inChoices) return false
        when (pane) {
            Pane.Choices -> toSections()
            Pane.SkipStep -> backTo(Choice.SkipStep)
            Pane.PictureLimit -> backTo(Choice.PictureLimit)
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
        askingAccount?.let {
            it.press(key)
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

    // Whether `key` is for the field that has focus: Select, and while the keyboard is open its own two cursor keys,
    // which arrive as Left and Right.
    fun typesName(key: Key): Boolean {
        if (!inChoices || section != Section.Name) return false
        return key in SELECT || key in CURSOR_KEYS && name?.keyboardOpen == true
    }

    // Where focus goes once a pane is drawn. A menu's row takes it itself, once the list has scrolled to it.
    fun focusHere() {
        if (languageMenu != null) return
        requester(focusedKey()).requestFocus()
    }

    fun focusedKey(): String {
        languageMenu?.let { return languageOptionKey(it.index) }
        if (confirmingDevice != null) return confirmKey(confirmFocus)
        askingAccount?.let { return it.focusedKey }
        if (!inChoices) return sectionKey(section)
        return when (pane) {
            Pane.Choices -> focusedChoiceKey(choicesOf(section))
            Pane.SkipStep -> focusedChoiceKey(skipStepChoices)
            Pane.PictureLimit -> focusedChoiceKey(limitChoices)
            Pane.Licences -> LICENCES[licence].name
            Pane.Text, Pane.Credits -> KEY_TEXT
        }
    }

    private fun focusedChoiceKey(shown: List<Choice>): String =
        shown.getOrNull(row.coerceIn(0, (shown.size - 1).coerceAtLeast(0)))?.key ?: sectionKey(section)

    private val askingAccount: AccountQuestions? get() = accountQuestions?.takeIf { it.asking != null }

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
            pane == Pane.Choices || pane == Pane.SkipStep || pane == Pane.PictureLimit -> {
                val shown = paneChoices()
                if (shown.isEmpty()) return
                row = (row + step).coerceIn(0, shown.lastIndex)
            }
            else -> licence = (licence + step).coerceIn(0, LICENCES.lastIndex)
        }
        focusHere()
    }

    private fun paneChoices(): List<Choice> = when (pane) {
        Pane.SkipStep -> skipStepChoices
        Pane.PictureLimit -> limitChoices
        else -> choicesOf(section)
    }

    private fun left() {
        if (!inChoices) return onLeft()
        toSections()
    }

    private fun select() {
        if (!inChoices) return enterChoices()
        when (pane) {
            Pane.Choices, Pane.SkipStep, Pane.PictureLimit -> paneChoices().getOrNull(row)?.let(::choose)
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
        Section.Languages, Section.Name -> null
        Section.Playback -> Choice.SkipStep
        Section.Sound -> if (choices().soundChosen) Choice.SoundChosen else Choice.SoundAutomatic
        Section.SharedScreen -> sharedScreenInUse()
        Section.SignedInDevices, Section.Account, Section.About -> null
    }

    private fun sharedScreenInUse(): Choice = when {
        goesStraight -> Choice.GoStraight
        goesStraightToAnother -> Choice.StraightToAnother
        else -> Choice.AskWhosWatching
    }

    // A choice applies at once; a Playback setting's own choice returns to the setting's row.
    private fun choose(choice: Choice) {
        when (choice) {
            is Choice.Language -> openLanguageMenu(choice.row)
            Choice.LanguagesRetry -> shownLanguages?.load() ?: Unit
            // Its field has Select itself.
            Choice.Name -> Unit
            Choice.SkipStep -> {
                row = skipStepChoices.indexOf(Choice.Step(choices().skipStep)).coerceAtLeast(0)
                openPane(Pane.SkipStep)
            }
            Choice.PictureLimit -> {
                row = limitChoices.indexOf(Choice.Limit(choices().pictureLimit)).coerceAtLeast(0)
                openPane(Pane.PictureLimit)
            }
            is Choice.Step -> {
                save { chooseSkipStep(choice.seconds) }
                backTo(Choice.SkipStep)
            }
            Choice.MatchFrameRate -> save { toggleMatchFrameRate() }
            is Choice.Limit -> {
                save { choosePictureLimit(choice.limit) }
                backTo(Choice.PictureLimit)
            }
            Choice.SoundAutomatic -> save { chooseSound(false) }
            Choice.SoundChosen -> save { chooseSound(true) }
            is Choice.Sound -> chooseFormat(choice.format)
            Choice.AskWhosWatching -> save { askWhosWatching() }
            Choice.GoStraight -> {
                val shown = profileInUse ?: return
                save { openStraightTo(fingerprintOf(shown.account), shown.fingerprint) }
            }
            Choice.StraightToAnother -> Unit
            Choice.Licences -> {
                licence = 0
                openPane(Pane.Licences)
            }
            Choice.Credits -> openPane(Pane.Credits)
            is Choice.Device -> openConfirm(choice.id)
            Choice.DevicesRetry -> retryDevices()
            Choice.UseAnotherAddress -> accountQuestions?.ask(AccountQuestion.UseAnotherAddress)
            Choice.SignOut -> accountQuestions?.ask(AccountQuestion.SignOut)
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
