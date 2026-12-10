package dev.octave.tv.title

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.focusRing

// A show's whole note, opened from its More. Words with nothing to press after them take focus as a block, with the
// ring; Up and Down scroll it a line at a time. Back closes it, on More.
@Composable
internal fun NoteSheet(state: ShowPageState) {
    val note = state.page.note ?: return
    var focused by remember { mutableStateOf(false) }
    val lineHeight = with(LocalDensity.current) { OctaveType.body.fontSize.toPx() * OctaveType.body.lineHeight.value }
    SideEffect { state.lineHeight = lineHeight }
    PageSheet(open = state.noteOpen, heading = state.page.show.title, isOpen = { state.noteOpen }) {
        OctaveText(
            note,
            OctaveType.body,
            Modifier
                .weight(1f, fill = false)
                .fillMaxWidth()
                .focusRequester(state.noteWords)
                .focusProperties { canFocus = state.noteOpen }
                .onFocusChanged {
                    focused = it.isFocused
                    if (it.isFocused) state.focused(ShowSpot.Note)
                }
                .focusable()
                .focusRing(focused, OctaveColors.focusRing)
                .verticalScroll(state.noteScroll, enabled = false),
            OctaveColors.textPrimary,
        )
    }
}
