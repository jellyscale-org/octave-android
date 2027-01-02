package dev.octave.tv.settings

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import dev.octave.tv.R
import dev.octave.tv.accounts.Named
import dev.octave.tv.accounts.RefusedName
import dev.octave.tv.accounts.TvProfiles
import dev.octave.tv.accounts.refusalWords
import dev.octave.tv.accounts.rename
import dev.octave.tv.shownPlainly
import dev.octave.tv.signin.KeyboardField
import dev.octave.tv.signin.LINE_GAP
import dev.octave.tv.signin.Refusal
import dev.octave.tv.signin.keyboardHeight
import dev.octave.tv.signin.nameKeyboard
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// The name of the profile in use, in a field. The keyboard's Done saves it; a name that isn't kept stays in the field
// with the reason, until the next Done. Closing the keyboard any other way, or leaving the field, puts the saved name
// back.
internal class ProfileName(private val scope: CoroutineScope, private val profiles: TvProfiles) {
    val saved: String get() = shownPlainly(profiles.inUse?.profile?.name.orEmpty())

    val typed = TextFieldState(saved)

    var refused by mutableStateOf<RefusedName?>(null)
        private set

    var keyboardOpen = false
        private set

    private var hasFocus = false

    // Whether it was Done that closed the keyboard.
    private var given = false

    // One Done at a time, in the order given.
    private val saving = Mutex()

    fun done() {
        val name = typed.text.toString()
        given = true
        refused = null
        scope.launch { saving.withLock { save(name) } }
    }

    private suspend fun save(name: String) {
        val shown = profiles.inUse ?: return
        val named = if (shownPlainly(name) == saved) Named.As(shown) else profiles.rename(shown, name)
        // The viewer may have left the field, or typed on.
        if (!hasFocus || typed.text.toString() != name) return
        when (named) {
            is Named.As -> putSavedBack()
            is Named.Refused -> refused = RefusedName(name, named.why)
        }
    }

    fun keyboardIs(open: Boolean) {
        keyboardOpen = open
        if (open) given = false
        else if (!given) putSavedBack()
    }

    fun focusIs(here: Boolean) {
        if (hasFocus && !here) putSavedBack()
        hasFocus = here
    }

    fun savedChanged() {
        if (!hasFocus) putSavedBack()
    }

    private fun putSavedBack() {
        refused = null
        typed.setTextAndPlaceCursorAtEnd(saved)
    }
}

@Composable
internal fun NameChoices(state: SettingsState) {
    val name = state.name ?: return
    val keyboardOpen = keyboardHeight() > 0
    LaunchedEffect(name, keyboardOpen) { name.keyboardIs(keyboardOpen) }
    LaunchedEffect(name, name.saved) { name.savedChanged() }
    val refusal = name.refused?.let { refusalWords(it, R.string.settings_languages_save_failed) }
    KeyboardField(
        name.typed,
        stringResource(R.string.profile_name),
        refusal,
        state.requester(Choice.Name.key),
        nameKeyboard(ImeAction.Done),
        onAction = name::done,
        modifier = Modifier.onFocusChanged { name.focusIs(it.isFocused) },
    )
    if (refusal != null) Refusal(refusal, Modifier.padding(top = LINE_GAP))
}
