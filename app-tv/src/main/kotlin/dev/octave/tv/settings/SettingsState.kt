package dev.octave.tv.settings

import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import dev.octave.tv.AccountChoices
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import dev.octave.design.R as SharedR

internal enum class Setting { Autoplay, SkipStep, MatchFrameRate, Server, SignOut, ChangeServer, Version, Licences }

// From Android 12 the system's own "match content frame rate" setting decides, so Octave offers its own only before.
private val MATCH_FRAME_RATE = Setting.MatchFrameRate.takeIf { Build.VERSION.SDK_INT < Build.VERSION_CODES.S }

// The groups, in the design's order, with only what the TV can offer today: Subtitles and audio waits for
// jellyscale's start languages, Home for its rows. Account shows only where the build signs in.
internal enum class Group(@StringRes val heading: Int, val settings: List<Setting>) {
    Playback(SharedR.string.heading_playback, listOfNotNull(Setting.Autoplay, Setting.SkipStep, MATCH_FRAME_RATE)),
    Account(SharedR.string.heading_account, listOf(Setting.Server, Setting.SignOut, Setting.ChangeServer)),
    About(SharedR.string.heading_about_octave, listOf(Setting.Version, Setting.Licences)),
}

// How deep the viewer is: the panel shows one level at a time.
internal enum class Level { Groups, Settings, Choices, Licences, Text }

private const val KEY_STEP = "step"
private const val KEY_TEXT = "text"
internal const val KEY_CANCEL = "cancel"

private val SELECT = setOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter)

// Where focus is in the Settings panel, and how the remote moves it.
// `holdPresses` makes presses wait for the next level's focus. `account` is null where the
// build doesn't sign in.
internal class SettingsState(
    private val store: PlaybackSettings,
    private val scope: CoroutineScope,
    private val choices: () -> PlaybackChoices,
    private val holdPresses: () -> Unit,
    val account: AccountChoices? = null,
) {
    val groups: List<Group> = Group.entries.filter { it != Group.Account || account != null }

    var level by mutableStateOf(Level.Groups)
        private set
    var group by mutableStateOf(Group.Playback)
        private set
    var setting by mutableIntStateOf(0)
        private set
    var choice by mutableIntStateOf(0)
        private set
    var licence by mutableIntStateOf(0)
        private set

    // Counts the levels opened, the first included: each one's row takes focus once drawn, and presses wait until
    // then.
    var levelsOpened by mutableIntStateOf(1)
        private set

    // Sign out's question shows over the panel.
    var confirmingSignOut by mutableStateOf(false)
        private set

    // A choice that couldn't be kept, until the next one is.
    var saveFailed by mutableStateOf(false)

    val text = ScrollState(0)

    // A whole number of lines, the text's height less one line, in pixels, set as the text is laid out.
    var textStep = 0f

    private val requesters = mutableMapOf<String, FocusRequester>()

    fun requester(key: String): FocusRequester = requesters.getOrPut(key) { FocusRequester() }

    val focusedSetting: Setting get() = group.settings[setting]

    // Back steps out a level, changing nothing: answers false from the groups, where the panel closes.
    fun back(): Boolean {
        if (confirmingSignOut) {
            cancelSignOut()
            return true
        }
        when (level) {
            Level.Groups -> return false
            Level.Settings -> moveTo(Level.Groups)
            Level.Choices -> moveTo(Level.Settings)
            Level.Licences -> moveTo(Level.Settings)
            Level.Text -> moveTo(Level.Licences)
        }
        return true
    }

    // A direction or Select in the panel. Left and Right do nothing; every key stays in the panel.
    fun press(key: Key): Boolean {
        val step = when (key) {
            Key.DirectionUp -> -1
            Key.DirectionDown -> 1
            else -> 0
        }
        if (step != 0) move(step)
        if (key in SELECT) select()
        return true
    }

    // Where focus goes once a level is drawn.
    fun focusHere() {
        requester(focusedKey()).requestFocus()
    }

    fun focusedKey(): String {
        if (confirmingSignOut) return KEY_CANCEL
        return levelKey()
    }

    // Cancel, or Back, on Sign out's question: focus returns to Sign out.
    fun cancelSignOut() {
        confirmingSignOut = false
        refocus()
    }

    fun confirmSignOut() {
        account?.signOut?.invoke()
    }

    private fun levelKey(): String = when (level) {
        Level.Groups -> group.name
        Level.Settings -> focusedSetting.name
        Level.Choices -> "$KEY_STEP-${SKIP_STEPS[choice]}"
        Level.Licences -> LICENCES[licence].name
        Level.Text -> KEY_TEXT
    }

    // Up and Down by whole rows, stopping at the ends; in a licence's text, by whole lines.
    private fun move(step: Int) {
        if (level == Level.Text) {
            text.dispatchRawDelta(step * textStep)
            return
        }
        when (level) {
            Level.Groups -> group = groups[(groups.indexOf(group) + step).coerceIn(0, groups.lastIndex)]
            Level.Settings -> setting = (setting + step).coerceIn(0, group.settings.lastIndex)
            Level.Choices -> choice = (choice + step).coerceIn(0, SKIP_STEPS.lastIndex)
            Level.Licences -> licence = (licence + step).coerceIn(0, LICENCES.lastIndex)
            Level.Text -> Unit
        }
        focusHere()
    }

    private fun select() {
        when (level) {
            Level.Groups -> openGroup()
            Level.Settings -> act(focusedSetting)
            Level.Choices -> chooseStep()
            Level.Licences -> openLicence()
            Level.Text -> Unit
        }
    }

    private fun openGroup() {
        setting = 0
        moveTo(Level.Settings)
    }

    private fun act(chosen: Setting) {
        when (chosen) {
            Setting.Autoplay -> save { toggleAutoplay() }
            Setting.MatchFrameRate -> save { toggleMatchFrameRate() }
            Setting.SkipStep -> {
                choice = SKIP_STEPS.indexOf(choices().skipStep).coerceAtLeast(0)
                moveTo(Level.Choices)
            }
            Setting.Server, Setting.Version -> Unit
            // Cancel comes first and takes focus, so one stray Select signs nobody out.
            Setting.SignOut -> {
                confirmingSignOut = true
                refocus()
            }
            Setting.ChangeServer -> account?.useAnotherServer?.invoke()
            Setting.Licences -> {
                licence = 0
                moveTo(Level.Licences)
            }
        }
    }

    // A licence's text starts at its top.
    private fun openLicence() {
        text.dispatchRawDelta(-text.value.toFloat())
        moveTo(Level.Text)
    }

    private fun chooseStep() {
        val seconds = SKIP_STEPS[choice]
        save { chooseSkipStep(seconds) }
        moveTo(Level.Settings)
    }

    // A choice shows once it is kept; one that isn't leaves the old value, with the reason under the list.
    private fun save(change: suspend PlaybackSettings.() -> Boolean) {
        scope.launch { saveFailed = !store.change() }
    }

    // Each level is drawn afresh: presses wait until its row has focus.
    private fun moveTo(next: Level) {
        level = next
        refocus()
    }

    // What is drawn next takes focus, and presses wait for it.
    private fun refocus() {
        levelsOpened++
        holdPresses()
    }
}
