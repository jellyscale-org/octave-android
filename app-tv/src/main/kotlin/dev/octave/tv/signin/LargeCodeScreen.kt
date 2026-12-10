package dev.octave.tv.signin

import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import dev.octave.tv.grid.Icon
import dev.octave.tv.sharedWords
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.tvDp
import kotlinx.coroutines.launch
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

// The sizes the approved 200% frame draws, in canvas pixels, where no token holds them.
private val QR_SIZE_LARGE = 280.tvDp
private val LARGE_LEFT_WIDTH = 800.tvDp
private val LARGE_LEFT_TOP = 150.tvDp
private val LARGE_RIGHT_START = 960.tvDp
private val LARGE_RIGHT_TOP = 72.tvDp
private val MORE_BELOW = 56.tvDp

// Where the code screen's focus is: on its buttons, or, from 130%, reading the steps.
internal class CodeFocus {
    val newCode = FocusRequester()
    val steps = FocusRequester()
    var readingSteps by mutableStateOf(false)

    // Back while reading the steps returns to New code.
    fun back(): Boolean {
        if (!readingSteps) return false
        newCode.requestFocus()
        return true
    }
}

// From 130% the code, its QR code and the buttons, one above the other, stay on the right; the steps are a block on
// the left that Left from the buttons reaches and Up and Down scroll by whole lines.
@Composable
internal fun LargeCodeStep(model: SignInModel, step: Step.Code, words: CodeWords, focus: CodeFocus) {
    Box(Modifier.fillMaxSize()) {
        StepsBlock(step, words, focus)
        Column(
            Modifier
                .fillMaxSize()
                .padding(start = LARGE_RIGHT_START, end = Tokens.sysSpaceInsetX.tvDp, top = LARGE_RIGHT_TOP),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Code(words)
            words.modules?.let { QrCode(it, qrSpoken(words), QR_SIZE_LARGE, Modifier.padding(top = 28.tvDp)) }
            Column(
                Modifier
                    .padding(top = 32.tvDp)
                    .width(PANEL_WIDTH),
                verticalArrangement = Arrangement.spacedBy(STACK_GAP),
            ) {
                val toSteps = Modifier
                    .fillMaxWidth()
                    .focusProperties { left = focus.steps }
                CodeButtons(model, focus, toSteps)
            }
            OctaveText(
                sharedWords(SharedR.string.sign_in_read_steps_hint_tv),
                OctaveType.meta.copy(textAlign = TextAlign.Center),
                Modifier.padding(top = Tokens.sysSpaceS.tvDp),
                color = OctaveColors.textSecondary,
            )
        }
    }
}

// The steps as one block: focused, it scrolls by whole lines; Right or Back returns to New code.
// shortcut: the block scrolls by a body line's height but its foot is not snapped to a line, so a line can show cut
// there; snap the block's height to whole lines if viewers find it hard to read.
@Composable
private fun StepsBlock(step: Step.Code, words: CodeWords, focus: CodeFocus) {
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val line = with(LocalDensity.current) { (OctaveType.body.fontSize * OctaveType.body.lineHeight.value).toPx() }
    val spoken = instructionsSpoken(step, words)

    fun scrollBy(pixels: Float): Boolean {
        scope.launch { scroll.scrollBy(pixels) }
        return true
    }

    fun onKey(event: KeyEvent): Boolean {
        if (event.type != KeyEventType.KeyDown) return false
        return when (event.key) {
            Key.DirectionUp -> scrollBy(-line)
            Key.DirectionDown -> scrollBy(line)
            Key.DirectionRight -> focus.newCode.requestFocus()
            Key.DirectionLeft -> true
            else -> false
        }
    }

    Column(
        Modifier
            .padding(start = Tokens.sysSpaceInsetX.tvDp, top = LARGE_LEFT_TOP, bottom = Tokens.sysSpaceInsetY.tvDp)
            .width(LARGE_LEFT_WIDTH)
            .fillMaxHeight(),
    ) {
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .focusRequester(focus.steps)
                .onFocusChanged { focus.readingSteps = it.isFocused }
                .onPreviewKeyEvent(::onKey)
                .focusRing(focus.readingSteps, OctaveColors.focusRing)
                .focusable()
                .verticalScroll(scroll)
                // Innermost, so the block keeps its focus and scroll, and is read once, as a whole.
                .clearAndSetSemantics { contentDescription = spoken },
        ) {
            Instructions(step, words, noteFirst = true)
            OctaveText(
                sharedWords(SharedR.string.sign_in_code_lifetime),
                OctaveType.meta,
                Modifier.padding(top = 20.tvDp),
                color = OctaveColors.textSecondary,
            )
        }
        // Below the block, where more of it follows.
        Box(Modifier.padding(top = Tokens.sysSpaceXs.tvDp).size(MORE_BELOW)) {
            if (scroll.canScrollForward) Icon(SharedR.drawable.ic_down, MORE_BELOW, OctaveColors.textSecondary)
        }
    }
}

