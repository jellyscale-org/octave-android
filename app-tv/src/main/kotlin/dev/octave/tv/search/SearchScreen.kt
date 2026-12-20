package dev.octave.tv.search

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent.KEYCODE_DEL
import android.view.KeyEvent.KEYCODE_ENTER
import android.view.KeyEvent.KEYCODE_NUMPAD_ENTER
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import dev.octave.tv.CONTENT_START
import dev.octave.tv.sample.SampleTitle
import dev.octave.tv.sharedWords
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.R as SharedR

// Where the field and the keyboard stand on the 1080 canvas: the field's words over its line, which runs the
// keyboard's width, then the keys.
private const val FIELD_TOP = 72
private const val FIELD_LINE_Y = 176
private const val KEYS_TOP = 200
private const val KEYBOARD_WIDTH = 472
private const val LINE_WIDTH = 2
private const val CARET_WIDTH = 3

// Search: the field and Octave's keyboard at the left, what it found beside them. A connected keyboard types straight
// into the field. Left from the keyboard's first column goes to the rail (`onLeft`). Focus goes where it was last as the screen is drawn: the last key used, or the result a title's page
// was opened from.
@Composable
internal fun SearchScreen(
    search: SearchState,
    server: String?,
    onLeft: () -> Unit,
    onOpen: (SampleTitle) -> Unit,
    onFocused: () -> Unit,
) {
    val tryAgain = remember { FocusRequester() }
    val beside = remember { FocusRequester() }
    val voice = rememberVoice(search::replace)
    LaunchedEffect(Unit) {
        // Results are laid out a frame after they are composed.
        withFrameNanos {}
        search.focusLast()
        onFocused()
    }
    Box(
        Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { typed(it, search) },
    ) {
        Column(Modifier.padding(start = CONTENT_START.tvDp, top = FIELD_TOP.tvDp)) {
            Field(search.field)
            Box(Modifier.height((KEYS_TOP - FIELD_LINE_Y - LINE_WIDTH).tvDp))
            SearchKeyboard(search, onLeft, voice, beside)
        }
        Box(
            Modifier
                .focusRequester(beside)
                .onFocusChanged { if (it.hasFocus) search.enteredResults() },
        ) {
            SearchResults(search, server, tryAgain, onOpen)
        }
    }
}

// What has been typed, in the title's serif, its end always in view, with the caret after it and the line under it.
@Composable
private fun Field(text: String) {
    val label = sharedWords(SharedR.string.search_field_label)
    val spoken = text.ifEmpty { label }
    Column(Modifier.width(KEYBOARD_WIDTH.tvDp).semantics { contentDescription = spoken }) {
        EndInView(Modifier.fillMaxWidth().height((FIELD_LINE_Y - FIELD_TOP).tvDp)) {
            Row(Modifier.height(IntrinsicSize.Min)) {
                OctaveText(text, OctaveType.title, maxLines = 1)
                Box(Modifier.fillMaxHeight().width(CARET_WIDTH.tvDp).background(OctaveColors.textPrimary))
            }
        }
        Box(Modifier.fillMaxWidth().height(LINE_WIDTH.tvDp).background(OctaveColors.lineStrong))
    }
}

// Lays its content out at its own width, against the start while it fits and against the end once it doesn't, so the
// caret stays in view as the field fills.
@Composable
private fun EndInView(modifier: Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier.clipToBounds()) { measurables, constraints ->
        val placeable = measurables.first().measure(Constraints(maxHeight = constraints.maxHeight))
        layout(constraints.maxWidth, constraints.maxHeight) {
            val start = minOf(0, constraints.maxWidth - placeable.width)
            placeable.place(start, constraints.maxHeight - placeable.height)
        }
    }
}

// A character from a connected keyboard, a phone used as the remote, or a remote's number keys types into the field;
// Delete removes the last character, and Enter from a keyboard searches at once. A remote's Select, which can arrive
// as Enter, still presses the focused key.
private fun typed(event: KeyEvent, search: SearchState): Boolean {
    if (event.type != KeyEventType.KeyDown) return false
    val native = event.nativeKeyEvent
    if (native.keyCode == KEYCODE_DEL) {
        search.delete()
        return true
    }
    val enter = native.keyCode == KEYCODE_ENTER || native.keyCode == KEYCODE_NUMPAD_ENTER
    val keyboard = InputDevice.getDevice(native.deviceId)?.keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC
    // Enter on a result or Try again does what select does there, unless keys typed there still wait to be searched.
    if (enter && keyboard && (!search.inResults || search.unsearched())) {
        search.searchNow()
        return true
    }
    if (native.isCtrlPressed || native.isAltPressed || native.isMetaPressed) return false
    val character = native.unicodeChar
    // A dead key's accent alone is not a character. Accents are not combined with the next key: shortcut: a
    // connected keyboard's dead keys type nothing, until KeyCharacterMap.getDeadChar composes them.
    if (character == 0 || character and KeyCharacterMap.COMBINING_ACCENT != 0) return false
    if (Character.isISOControl(character)) return false
    search.type(String(Character.toChars(character)))
    return true
}

// Voice, where the TV recognizes speech: what was heard takes the field's place. None where it doesn't.
@Composable
private fun rememberVoice(onHeard: (String) -> Unit): (() -> Unit)? {
    val context = LocalContext.current
    val available = remember(context) { context.packageManager.queryIntentActivities(listening(), 0).isNotEmpty() }
    val launcher = rememberLauncherForActivityResult(StartActivityForResult()) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let(onHeard)
    }
    if (!available) return null
    return { listen(launcher) }
}

// A recognizer turned off or kept from Octave since the screen was drawn leaves the field as it was.
private fun listen(launcher: ActivityResultLauncher<Intent>) {
    try {
        launcher.launch(listening())
    } catch (_: ActivityNotFoundException) {
    } catch (_: SecurityException) {
    }
}

private fun listening() = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
