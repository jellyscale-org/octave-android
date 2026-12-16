package dev.octave.tv.settings

import android.os.Build
import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import dev.octave.session.SignedInServer
import dev.octave.tv.Account
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

// The sections down the left of the page, in the design's order.
internal enum class Section { Playback, SharedScreen, About }

// What the right of the page shows for the open section: its choices, or About's licences, a licence's text, or the
// credits.
internal enum class Pane { Choices, Licences, Text, Credits }

// One of a section's choices, at the right.
internal sealed interface Choice {
    val key: String

    data class Step(val seconds: Int) : Choice {
        override val key: String get() = "step-$seconds"
    }

    data object MatchFrameRate : Choice {
        override val key = "match-frame-rate"
    }

    data object AskEachTime : Choice {
        override val key = "ask-each-time"
    }

    data object GoStraight : Choice {
        override val key = "go-straight"
    }

    // The account another sign-in goes straight to, shown checked: choosing it changes nothing.
    data object StraightToAnother : Choice {
        override val key = "straight-to-another"
    }

    data object Licences : Choice {
        override val key = "licences"
    }

    data object Credits : Choice {
        override val key = "credits"
    }
}

// From Android 12 the system's own "match content frame rate" setting decides, so Octave offers its own only before.
private val matchesFrameRate = Build.VERSION.SDK_INT < Build.VERSION_CODES.S

internal val playbackChoices: List<Choice> =
    SKIP_STEPS.map(Choice::Step) + listOfNotNull(Choice.MatchFrameRate.takeIf { matchesFrameRate })

private const val KEY_TEXT = "text"

private val SELECT = setOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter)

// Where focus is on the Settings page, and how the remote moves it. `account` holds the sign-ins Shared screen can open
// straight to, where the build signs in; without one there is no Shared screen. `holdPresses` makes presses wait for a
// new pane's focus; `onLeft` takes focus to the rail.
internal class SettingsState(
    private val store: KeptSettings,
    private val scope: CoroutineScope,
    private val choices: () -> KeptChoices,
    private val account: Account?,
    private val holdPresses: () -> Unit,
    private val onLeft: () -> Unit,
) {
    val sections: List<Section> = Section.entries.filter { it != Section.SharedScreen || account != null }

    // The open section, and whether focus is in its choices rather than on it.
    var section by mutableStateOf(Section.Playback)
        private set
    var inChoices by mutableStateOf(false)
        private set
    var pane by mutableStateOf(Pane.Choices)
        private set
    var row by mutableIntStateOf(0)
        private set
    var licence by mutableIntStateOf(0)
        private set

    // Counts the panes opened, the first included: each one's row takes focus once drawn, and presses wait until then.
    var panesOpened by mutableIntStateOf(1)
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

    fun choicesOf(section: Section): List<Choice> = when (section) {
        Section.Playback -> playbackChoices
        Section.SharedScreen -> listOfNotNull(
            Choice.AskEachTime,
            Choice.GoStraight,
            Choice.StraightToAnother.takeIf { straightToAnother != null },
        )
        Section.About -> listOf(Choice.Licences, Choice.Credits)
    }

    // Back steps out a pane, changing nothing, then out of the choices: answers false from the sections, where
    // Settings closes.
    fun back(): Boolean {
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
        when (key) {
            Key.DirectionUp -> move(-1)
            Key.DirectionDown -> move(1)
            Key.DirectionLeft -> left()
            Key.DirectionRight -> if (!inChoices) enterChoices()
            in SELECT -> select()
        }
        return true
    }

    // Where focus goes once a pane is drawn.
    fun focusHere() {
        requester(focusedKey()).requestFocus()
    }

    fun focusedKey(): String {
        if (!inChoices) return sectionKey(section)
        return when (pane) {
            Pane.Choices -> choicesOf(section).let { it[row.coerceAtMost(it.lastIndex)] }.key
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
            !inChoices -> section = sections[(sections.indexOf(section) + step).coerceIn(0, sections.lastIndex)]
            pane == Pane.Choices -> row = (row + step).coerceIn(0, choicesOf(section).lastIndex)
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
        row = shown.indexOf(choiceInUse()).coerceAtLeast(0)
        inChoices = true
        focusHere()
    }

    private fun choiceInUse(): Choice? = when (section) {
        Section.Playback -> Choice.Step(choices().skipStep)
        Section.SharedScreen -> sharedScreenInUse()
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
            is Choice.Step -> save { chooseSkipStep(choice.seconds) }
            Choice.MatchFrameRate -> save { toggleMatchFrameRate() }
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
        }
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
        panesOpened++
        holdPresses()
    }
}

internal fun sectionKey(section: Section): String = "section-${section.name}"
