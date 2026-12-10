package dev.octave.tv.signin

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Size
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.getTextLayoutResult
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.BasicText
import com.google.zxing.common.BitMatrix
import dev.octave.tv.R
import dev.octave.tv.grid.Icon
import dev.octave.tv.sharedWords
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveCorners
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.cornerShape
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.isLargeText
import dev.octave.tv.ui.theme.tvDp
import kotlinx.coroutines.launch
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

// The sizes the approved frames draw, in canvas pixels, where no token holds them.
internal val PANEL_WIDTH = 760.tvDp
private val PANEL_CORNER = 16.tvDp
private val QR_SIZE = 304.tvDp

private const val STEP_MARK_SP = 22

// The code's size, 104 canvas pixels, which larger text does not change: it must still fit on one line.
private const val CODE_DP = 52

// A code set smaller to fit keeps a little room, as text measured at one size and drawn at another may round wider;
// it is never set below half size.
private const val FIT_MARGIN = 0.97f
private const val SMALLEST_CODE = 0.5f

// What the code screen says, worked out once for both layouts.
internal class CodeWords(
    val code: String,
    val letters: String,
    val page: String?,
    val modules: BitMatrix?,
    // Why there is no page to open, where there is none.
    @StringRes val noPage: Int,
)

private fun codeWords(step: Step.Code): CodeWords {
    val code = step.waiting.code
    val linked = step.approval as? Approval.Linked
    val noPage = when (step.approval) {
        Approval.Unusable -> R.string.sign_in_approval_page_unusable
        else -> SharedR.string.sign_in_approve_at_refused
    }
    return CodeWords(
        code = code,
        letters = code.filter { it.isLetterOrDigit() }.toList().joinToString(" "),
        page = linked?.page,
        modules = linked?.modules,
        noPage = noPage,
    )
}

// The TV's code (screen 01, B7 and B8): the steps on the left, the code and its QR code on the right, New code focused.
// A new code replaces the old in place, read once, and focus stays.
@Composable
internal fun CodeStep(model: SignInModel, step: Step.Code, focus: CodeFocus) {
    val words = remember(step) { codeWords(step) }
    if (isLargeText()) {
        LargeCodeStep(model, step, words, focus)
        return
    }
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .offset(x = Tokens.sysSpaceInsetX.tvDp)
                .width(780.tvDp)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.Center,
        ) {
            Instructions(step, words)
            Row(Modifier.padding(top = Tokens.sysSpaceL.tvDp), horizontalArrangement = Arrangement.spacedBy(STACK_GAP)) {
                CodeButtons(model, focus)
            }
        }
        Box(
            Modifier
                .fillMaxSize()
                .padding(end = Tokens.sysSpaceInsetX.tvDp),
            contentAlignment = Alignment.CenterEnd,
        ) {
            Panel(words)
        }
    }
}

@Composable
internal fun CodeButtons(model: SignInModel, focus: CodeFocus, modifier: Modifier = Modifier) {
    val other = remember { FocusRequester() }
    SignInButton(
        sharedWords(SharedR.string.action_new_code),
        focus.newCode,
        ButtonLook.Primary,
        modifier,
        onClick = model::newCode,
    )
    SignInButton(
        sharedWords(SharedR.string.action_change_server),
        other,
        ButtonLook.Quiet,
        modifier,
        onClick = model::useAnotherServer,
    )
}

// The heading, the address, a note when there is one, then the steps, or why there are none. From 130% the note comes
// first, where the block starts, so nothing hides it below the fold.
@Composable
internal fun Instructions(step: Step.Code, words: CodeWords, noteFirst: Boolean = false) {
    if (noteFirst) step.note?.let { CodeNoteBox(it, Modifier.padding(bottom = 32.tvDp)) }
    Question(sharedWords(SharedR.string.sign_in_heading_unnamed))
    AddressLine(step.server.shown)
    if (!noteFirst) step.note?.let { CodeNoteBox(it, Modifier.padding(top = 32.tvDp)) }
    val page = words.page
    if (page == null) {
        Refusal(sharedWords(words.noPage), Modifier.padding(top = Tokens.sysSpaceL.tvDp))
        return
    }
    Steps(
        listOf(
            sharedWords(SharedR.string.sign_in_step_scan),
            sharedWords(SharedR.string.sign_in_step_check),
            sharedWords(SharedR.string.sign_in_step_approve),
        ),
    )
    Small(sharedWords(SharedR.string.sign_in_no_camera, "approveAt" to page))
}

@Composable
internal fun instructionsSpoken(step: Step.Code, words: CodeWords): String {
    val parts = mutableListOf<String>()
    step.note?.let { note -> parts += noteWords(note).toList() }
    parts += sharedWords(SharedR.string.sign_in_heading_unnamed)
    parts += step.server.shown
    val page = words.page
    if (page == null) {
        parts += sharedWords(words.noPage)
        return parts.joinToString(". ")
    }
    parts += sharedWords(SharedR.string.sign_in_step_scan)
    parts += sharedWords(SharedR.string.sign_in_step_check)
    parts += sharedWords(SharedR.string.sign_in_step_approve)
    parts += sharedWords(SharedR.string.sign_in_no_camera, "approveAt" to page)
    parts += sharedWords(SharedR.string.sign_in_code_lifetime)
    return parts.joinToString(" ")
}

@Composable
private fun Steps(steps: List<String>) {
    // 44 canvas pixels, growing with the text so the number stays inside.
    val stepMark = with(LocalDensity.current) { STEP_MARK_SP.sp.toDp() }
    Column(Modifier.padding(top = Tokens.sysSpaceL.tvDp), verticalArrangement = Arrangement.spacedBy(18.tvDp)) {
        steps.forEachIndexed { index, words ->
            Row(horizontalArrangement = Arrangement.spacedBy(20.tvDp)) {
                Box(
                    Modifier
                        .size(stepMark)
                        .border(2.tvDp, OctaveColors.lineStrong, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    OctaveText(
                        "${index + 1}",
                        OctaveType.meta.copy(fontWeight = FontWeight.Bold),
                        color = OctaveColors.textSecondary,
                    )
                }
                OctaveText(words, OctaveType.body.copy(lineHeight = 1.4.em))
            }
        }
    }
}

// A note above the steps, read as it appears.
@Composable
private fun CodeNoteBox(note: CodeNote, modifier: Modifier) {
    val (title, body) = noteWords(note)
    val mode = if (note == CodeNote.Restarted) LiveRegionMode.Polite else LiveRegionMode.Assertive
    NoteInPlace(title, body, mode, modifier)
}

// A note in place, in the accent's tint with its mark at the start: a semibold first line, then a sentence if any.
@Composable
internal fun NoteInPlace(title: String, body: String?, mode: LiveRegionMode, modifier: Modifier = Modifier) {
    val colors = OctaveColors
    Column(
        modifier
            .background(colors.accentFill.copy(alpha = 0.1f), cornerShape(OctaveCorners.small))
            .drawBehind { drawRect(colors.accentMark, size = Size(NOTE_MARK.toPx(), size.height)) }
            .padding(start = NOTE_MARK + 22.tvDp, end = 22.tvDp, top = 18.tvDp, bottom = 18.tvDp)
            .semantics(mergeDescendants = true) { liveRegion = mode },
    ) {
        OctaveText(title, NOTE_TEXT.copy(fontWeight = FontWeight.SemiBold))
        body?.let { OctaveText(it, NOTE_TEXT) }
    }
}

private val NOTE_MARK = 4.tvDp
private val NOTE_TEXT = OctaveType.body.copy(fontSize = OctaveType.body.fontSize * (26f / 28f), lineHeight = 1.45.em)

@Composable
private fun noteWords(note: CodeNote): Pair<String, String> = when (note) {
    CodeNote.Restarted -> sharedWords(SharedR.string.sign_in_restart_title) to sharedWords(SharedR.string.sign_in_restart_body)
    CodeNote.AccountOff -> sharedWords(SharedR.string.sign_in_account_off_title_tv) to
        sharedWords(SharedR.string.sign_in_account_off_body_tv)
    CodeNote.UpdateApp -> sharedWords(SharedR.string.sign_in_update_title) to
        sharedWords(SharedR.string.sign_in_update_body)
    CodeNote.CantApprove -> sharedWords(SharedR.string.sign_in_cant_approve_title_unnamed) to
        sharedWords(SharedR.string.sign_in_cant_approve_body)
}

// The raised panel on the right: the code, its QR code when the page may be linked, and how long a code lasts.
@Composable
private fun Panel(words: CodeWords) {
    Column(
        Modifier
            .width(PANEL_WIDTH)
            .background(OctaveColors.surfaceRaised, cornerShape(PANEL_CORNER))
            .padding(start = 48.tvDp, end = 48.tvDp, top = 56.tvDp, bottom = 48.tvDp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Code(words)
        words.modules?.let { QrCode(it, qrSpoken(words), QR_SIZE, Modifier.padding(top = 44.tvDp)) }
        OctaveText(
            sharedWords(SharedR.string.sign_in_code_lifetime),
            OctaveType.meta.copy(textAlign = TextAlign.Center, lineHeight = 1.45.em),
            Modifier
                .padding(top = 32.tvDp)
                .widthIn(max = 720.tvDp),
            color = OctaveColors.textSecondary,
        )
    }
}

// The code in the display weight, its dash quieter, read letter by letter and once more when a new one replaces it.
@Composable
internal fun Code(words: CodeWords) {
    val colors = OctaveColors
    val size = with(LocalDensity.current) { CODE_DP.dp.toSp() }
    val spoken = sharedWords(R.string.sign_in_code_spoken, "letters" to words.letters)
    val shown = buildAnnotatedString {
        words.code.forEach { character ->
            if (character.isLetterOrDigit()) {
                append(character)
                return@forEach
            }
            withStyle(SpanStyle(color = colors.textSecondary)) { append(character) }
        }
    }
    val laidOut = remember { arrayOfNulls<TextLayoutResult>(1) }
    val style = OctaveType.label.copy(
        color = colors.textPrimary,
        fontSize = size,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.04.em,
        lineHeight = 1.em,
        fontFeatureSettings = "ss09, tnum",
    )
    val measurer = rememberTextMeasurer()
    BoxWithConstraints {
        // The whole code always shows: one too wide for its room is set smaller, down to half size. Only a code
        // longer than any the server makes is cut, with an ellipsis, never wrapped or laid out past its room.
        val fitted = remember(shown, style, constraints.maxWidth) {
            val natural = measurer.measure(shown, style, maxLines = 1, softWrap = false).size.width
            val room = constraints.maxWidth.toFloat()
            if (natural <= room) return@remember style
            style.copy(fontSize = style.fontSize * (room / natural * FIT_MARGIN).coerceAtLeast(SMALLEST_CODE))
        }
        BasicText(
            shown,
            Modifier.clearAndSetSemantics {
                contentDescription = spoken
                liveRegion = LiveRegionMode.Polite
                // How the code was laid out, so whether it was cut can be read.
                getTextLayoutResult { results -> laidOut[0]?.let(results::add) != null }
            },
            onTextLayout = { laidOut[0] = it },
            style = fitted,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun qrSpoken(words: CodeWords): String =
    sharedWords(SharedR.string.a11y_sign_in_qr, "approveAt" to words.page.orEmpty(), "code" to words.letters)
