package dev.octave.tv.grid

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import dev.octave.tv.R
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.isLargeText
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens

// A letter's slot: as wide as the widest letter needs, at the design's size.
private val LETTER_WIDTH = 40.tvDp
private const val COLUMNS_AT_LARGE_TEXT = 3

// The design's 24 px SemiBold letters, centred in their slots; the current one is rose and carries no bar.
private val letterStyle = OctaveType.meta.copy(fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)

private val FOLDED = LETTERS.chunked((LETTERS.size + COLUMNS_AT_LARGE_TEXT - 1) / COLUMNS_AT_LARGE_TEXT)

// Read after the controls above the grid and before the grid itself.
private const val READ_BEFORE_GRID = 1f

// `#` and A to Z down the trailing edge, spread over its whole height; at large text in three columns, read down each
// in turn. Up and Down move between the letters with titles, in reading order, and stop at the ends. Left leaves; at
// large text Left and Right move between the columns, and Left leaves from the first.
@Composable
internal fun LetterIndex(grid: GridState, modifier: Modifier = Modifier, overPicture: Boolean = false) {
    val large = isLargeText()
    val name = stringResource(R.string.a11y_letters)
    val group = modifier
        .semantics {
            contentDescription = name
            isTraversalGroup = true
            traversalIndex = READ_BEFORE_GRID
        }
        .onPreviewKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when (event.key) {
                Key.DirectionUp -> grid.moveInIndex(-1)
                Key.DirectionDown -> grid.moveInIndex(1)
                Key.DirectionLeft -> if (large) grid.moveAcrossIndex(FOLDED, -1) else grid.leaveIndex()
                Key.DirectionRight -> if (large) grid.moveAcrossIndex(FOLDED, 1) else return@onPreviewKeyEvent false
                else -> return@onPreviewKeyEvent false
            }
            true
        }
        .focusGroup()
    if (!large) {
        Column(group.fillMaxHeight().width(LETTER_WIDTH)) {
            LETTERS.forEach { Letter(grid, it, Modifier.weight(1f).fillMaxWidth(), overPicture = overPicture) }
        }
        return
    }
    Row(group, horizontalArrangement = Arrangement.spacedBy(Tokens.sysSpaceS.tvDp)) {
        FOLDED.forEach { letters ->
            // A screen reader reads the whole column before the next, as Up and Down move.
            Column(Modifier.semantics { isTraversalGroup = true }) {
                letters.forEach { Letter(grid, it, Modifier.widthIn(min = LETTER_WIDTH * 2), overPicture = overPicture) }
            }
        }
    }
}

// A letter with titles, the current one rose (on a ground disc over a picture), or a dimmed one that focus skips.
@Composable
private fun Letter(grid: GridState, letter: Char, modifier: Modifier, overPicture: Boolean = false) {
    var focused by remember { mutableStateOf(false) }
    val hasTitles = letter in grid.letterStarts
    val current = letter == grid.currentLetter
    val colors = OctaveColors
    val color = when {
        current -> colors.textAccent
        hasTitles && overPicture -> colors.textPrimary
        hasTitles -> colors.textSecondary
        else -> colors.textDisabled
    }
    val name = stringResource(R.string.a11y_jump_to_letter, letter.toString())
    Box(
        modifier
            // Draw the ring and its dark outer edge behind neighboring letters so it never paints over their glyphs.
            .zIndex(if (focused) -1f else 0f)
            .focusRequester(grid.letters.getValue(letter))
            .focusProperties { canFocus = letter in grid.letterStarts }
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) grid.focusedLetter(letter)
            }
            .semantics {
                contentDescription = name
                if (!hasTitles) disabled()
            }
            .clickable(interactionSource = null, indication = null, role = Role.Button) { grid.chooseLetter(letter) }
            .focusRing(focused, colors.focusRing),
        contentAlignment = Alignment.Center,
    ) {
        if (current && overPicture) {
            Box(
                Modifier.size(34.tvDp).background(colors.ground, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                OctaveText(letter.toString(), letterStyle, Modifier.clearAndSetSemantics {}, color)
            }
        } else {
            OctaveText(letter.toString(), letterStyle, Modifier.clearAndSetSemantics {}, color)
        }
    }
}
