package dev.octave.tv.title

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import dev.octave.tv.sharedWords
import dev.octave.tv.ui.theme.BUTTON_LIFT
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.focusLift
import dev.octave.tv.ui.theme.focusRing
import dev.octave.design.R as SharedR
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import dev.octave.tv.Message
import dev.octave.tv.MessageButton
import dev.octave.tv.ProblemButton
import dev.octave.tv.buttonFor
import dev.octave.tv.reasonBody
import dev.octave.tv.reasonHeading
import dev.octave.tv.ui.theme.tvDp
import androidx.compose.ui.unit.Dp
import dev.octave.tv.CONTENT_START
import dev.octave.design.OctaveTokensTvDark as Tokens

private val pageInsets = Modifier
    .fillMaxSize()
    .padding(
        start = CONTENT_START.tvDp,
        end = Tokens.sysSpaceInsetX.tvDp,
        top = Tokens.sysSpaceInsetY.tvDp,
        bottom = Tokens.sysSpaceInsetY.tvDp,
    )

// Play's place while a page loads, in canvas pixels, as wide as the loading board draws it.
private const val PLAY_PLACE_WIDTH = 430

// Loading: the title from the card and Play's place where a film's or a show's page puts them, so neither moves as it
// fills in. The meta line's room is kept empty, as nearly every page has one, and a film's keeps its description's
// room too; a show's page has no description from the server. Where nothing said which the title is,
// nothing shows until the page answers, so the words appear in place rather than slide there: Play's place keeps
// focus unseen.
@Composable
internal fun LoadingTitle(state: LoadingPage) {
    val kind = state.kind
    if (kind == null) {
        Box(pageInsets) { PlayPlace(state.play, modifier = Modifier.alpha(0f)) }
        return
    }
    val scroll = remember { ScrollState(0) }
    val foot = if (kind == TitleKind.Show) SHOW_FOOT else REST_FOOT
    TitleBackdrop(state.name, art = null, scroll, about = false, footAt = foot) {
        PageHeading(state.name, meta = "", about = false)
        if (kind == TitleKind.Film) DescriptionRoom()
        PageButtons(about = false) { PlayPlace(state.play) }
    }
}

// Focused with the ring and the lift, as Play will be, and doing nothing until the page is ready. `width` is in
// canvas pixels; `height` is Play's with one block of words unless it will have more.
@Composable
internal fun PlayPlace(
    requester: FocusRequester,
    width: Int = PLAY_PLACE_WIDTH,
    height: Dp = playButtonHeight(LocalDensity.current.fontScale).tvDp,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val name = "${stringResource(SharedR.string.action_play)}, ${sharedWords(SharedR.string.state_loading)}"
    val corner = height / 2
    Box(
        modifier
            // Play's own room for its lifted ring, so it stands where Play will.
            .liftRoom()
            .size(width.tvDp, height)
            .focusRequester(requester)
            .onFocusChanged { focused = it.isFocused }
            .semantics {
                contentDescription = name
                disabled()
            }
            .focusable()
            .focusLift(focused, BUTTON_LIFT)
            .focusRing(focused, OctaveColors.focusRing, corner = corner)
            .background(OctaveColors.placeholder, CircleShape),
    )
}

// A refusal as a screen, its button following the refusal's action: Try again asks again; OK and
// Back close the page.
@Composable
internal fun MessageTitle(state: MessagePage, onRetry: () -> Unit, onBack: () -> Unit) {
    val problem = state.problem
    val choice = buttonFor(problem)
    val onClick = if (choice == ProblemButton.TryAgain) onRetry else onBack
    Message(reasonHeading(problem), reasonBody(problem), MessageButton(choice.words, state.button, onClick), pageInsets)
}
