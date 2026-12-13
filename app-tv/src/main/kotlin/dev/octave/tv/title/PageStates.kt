package dev.octave.tv.title

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.octave.tv.Message
import dev.octave.tv.MessageButton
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

// Loading: the title from the card at once, then the picture's place in the placeholder tone.
@Composable
internal fun LoadingTitle(state: LoadingPage) {
    Column(pageInsets, verticalArrangement = Arrangement.spacedBy(Tokens.sysSpaceL.tvDp)) {
        PageTitle(state.name, width = null)
        Placeholders(rows = 1, width = PICTURE_WIDTH.tvDp, height = (PICTURE_WIDTH * 9 / 16).tvDp)
    }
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
