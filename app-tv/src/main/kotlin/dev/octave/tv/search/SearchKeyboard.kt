package dev.octave.tv.search

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key as RemoteKey
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import dev.octave.tv.grid.Icon
import dev.octave.tv.sharedWords
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

internal const val SPACE_KEY = "space"
internal const val DELETE_KEY = "delete"
internal const val VOICE_KEY = "voice"

// a to z, then 0 to 9, six across.
private val CHARACTER_KEYS = ('a'..'z').map(Char::toString) + ('0'..'9').map(Char::toString)

internal val KEYS = CHARACTER_KEYS + listOf(SPACE_KEY, DELETE_KEY, VOICE_KEY)

private const val ACROSS = 6

// The key at the end of `key`'s row: the one Left from the results returns to.
internal fun rowEnd(key: String, voiceShown: Boolean): String {
    val index = CHARACTER_KEYS.indexOf(key)
    if (index < 0) return if (voiceShown) VOICE_KEY else DELETE_KEY
    return CHARACTER_KEYS[index / ACROSS * ACROSS + ACROSS - 1]
}
private const val KEY_CORNER = 12

// A wide key's icon, as tall as its words.
private const val KEY_ICON = 24

private val keySize = Tokens.sysSizeControl.tvDp
private val keyGap = Tokens.sysSpaceXs.tvDp

// Octave's own keyboard, so the system's never covers the results: the characters, then Space, Delete and, where the
// TV recognizes speech, Voice. Left from its first column goes to the rail (`onLeft`); Right from Delete, when it ends
// the last row, goes to what stands beside the keyboard (`beside`), not up to the row above.
@Composable
internal fun SearchKeyboard(search: SearchState, onLeft: () -> Unit, onVoice: (() -> Unit)?, beside: FocusRequester) {
    search.voiceShown = onVoice != null
    Column(verticalArrangement = Arrangement.spacedBy(keyGap)) {
        CHARACTER_KEYS.chunked(ACROSS).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(keyGap)) {
                row.forEachIndexed { column, character ->
                    val left = onLeft.takeIf { column == 0 }
                    Key(search, character, character, OctaveType.key, keySize, left) { search.type(character) }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(keyGap)) {
            val wide = keySize * 2 + keyGap
            val space = sharedWords(SharedR.string.action_space)
            Key(search, SPACE_KEY, space, OctaveType.label, wide, onLeft) { search.type(" ") }
            val delete = sharedWords(SharedR.string.action_delete)
            val right = beside.takeIf { onVoice == null }
            Key(search, DELETE_KEY, delete, OctaveType.label, wide, left = null, right = right, onPress = search::delete)
            onVoice?.let {
                val voice = sharedWords(SharedR.string.action_voice)
                Key(search, VOICE_KEY, voice, OctaveType.label, wide, null, icon = SharedR.drawable.ic_microphone, onPress = it)
            }
        }
    }
}

// A filled key, ringed while it has focus, with no lift. Left from a key with `left` does that instead of moving.
@Composable
private fun Key(
    search: SearchState,
    key: String,
    words: String,
    style: TextStyle,
    width: Dp,
    left: (() -> Unit)?,
    icon: Int? = null,
    right: FocusRequester? = null,
    onPress: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val corner = KEY_CORNER.tvDp
    Box(
        Modifier
            .focusProperties { right?.let { this.right = it } }
            .focusRequester(search.keys.getValue(key))
            .onPreviewKeyEvent { event ->
                if (left == null || !leftPressed(event)) return@onPreviewKeyEvent false
                left()
                true
            }
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) search.focusedKey(key)
            }
            .semantics { contentDescription = words }
            .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onPress)
            .focusRing(focused, OctaveColors.focusRing, corner)
            .background(OctaveColors.surfaceControl, RoundedCornerShape(corner))
            .size(width, keySize),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(keyGap)) {
            icon?.let { Icon(it, KEY_ICON.tvDp, OctaveColors.textPrimary) }
            OctaveText(words, style)
        }
    }
}

private fun leftPressed(event: KeyEvent) = event.type == KeyEventType.KeyDown && event.key == RemoteKey.DirectionLeft
