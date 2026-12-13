package dev.octave.tv.title

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.octave.tv.Message
import dev.octave.tv.MessageButton
import dev.octave.tv.PictureBlock
import dev.octave.tv.Placeholders
import dev.octave.tv.ProblemButton
import dev.octave.tv.buttonFor
import dev.octave.tv.reasonBody
import dev.octave.tv.reasonHeading
import dev.octave.tv.ui.theme.tvDp
import dev.octave.tv.CONTENT_START
import dev.octave.design.OctaveTokensTvDark as Tokens

// The picture's place while a page loads, as wide as a film page's picture.
private const val PICTURE_WIDTH = 1024

private val pageInsets = Modifier
    .fillMaxSize()
    .padding(
        start = CONTENT_START.tvDp,
        end = Tokens.sysSpaceInsetX.tvDp,
        top = Tokens.sysSpaceInsetY.tvDp,
        bottom = Tokens.sysSpaceInsetY.tvDp,
    )

// Play's place while a page loads, in canvas pixels, as the loading board draws it.
private const val PLAY_PLACE_WIDTH = 430
private const val PLAY_PLACE_HEIGHT = 88

// Loading: the title from the card and Play's place at once, then the picture's place in the placeholder tone.
@Composable
internal fun LoadingTitle(state: LoadingPage) {
    Column(pageInsets, verticalArrangement = Arrangement.spacedBy(Tokens.sysSpaceL.tvDp)) {
        PageTitle(state.name, width = null)
        PlayPlace(state.play)
        Placeholders(loading = true) { PictureBlock(PICTURE_WIDTH.tvDp, (PICTURE_WIDTH * 9 / 16).tvDp) }
    }
}

// Focused with the ring and the lift, as Play will be, and doing nothing until the page is ready.
@Composable
private fun PlayPlace(requester: FocusRequester) {
    var focused by remember { mutableStateOf(false) }
    val name = "${stringResource(SharedR.string.action_play)}, ${sharedWords(SharedR.string.state_loading)}"
    val corner = (PLAY_PLACE_HEIGHT / 2).tvDp
    Box(
        Modifier
            // Play's own room for its lifted ring, so it stands where Play will.
            .liftRoom()
            .size(PLAY_PLACE_WIDTH.tvDp, PLAY_PLACE_HEIGHT.tvDp)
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
