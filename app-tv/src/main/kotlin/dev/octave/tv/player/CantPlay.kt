package dev.octave.tv.player

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import dev.octave.contract.Action
import dev.octave.tv.library.TITLE_NOT_FOUND
import dev.octave.tv.reasonBody
import dev.octave.tv.reasonHeading
import dev.octave.tv.sharedWords
import dev.octave.tv.title.PageButton
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

// The words take no more than the note's measure.
private val MEASURE = Tokens.sysSizeNoteMeasure.tvDp

// When the film can't play: the reason's words in place of the picture, on the dark ground, with its action focused
// (screen 07, B18; reasons.en.json). The player's own failure, and a server answering as something else or not at
// all, get the player's words with Try again, and Back to details beside it. A refusal gets the server's words and the
// button its action names: Try again for retry, play-again and any action Octave doesn't know, again with Back to
// details; Back for choose-another and a title gone; OK for the rest, which return to the page. `kind` is film or
// episode.
@Composable
internal fun CantPlay(why: Unplayable, kind: String, onTryAgain: () -> Unit, onBack: () -> Unit) {
    val first = remember { FocusRequester() }
    val back = remember { FocusRequester() }
    LaunchedEffect(Unit) { first.requestFocus() }
    val words = wordsFor(why, kind)
    Column(
        Modifier
            .fillMaxSize()
            .background(OctaveColors.ground)
            .padding(horizontal = Tokens.sysSpaceInsetX.tvDp, vertical = Tokens.sysSpace2xl.tvDp),
        verticalArrangement = Arrangement.spacedBy(Tokens.sysSpaceM.tvDp),
    ) {
        OctaveText(
            words.heading,
            OctaveType.heading,
            Modifier.widthIn(max = MEASURE).semantics { heading() },
            color = OctaveColors.textDisplay,
        )
        words.body?.let {
            OctaveText(it, OctaveType.lead, Modifier.widthIn(max = MEASURE), color = OctaveColors.textSecondary)
        }
        Row(
            Modifier.padding(top = Tokens.sysSpaceL.tvDp),
            horizontalArrangement = Arrangement.spacedBy(Tokens.sysSpaceM.tvDp),
        ) {
            val button = buttonFor(why)
            if (button != SharedR.string.action_try_again) {
                PageButton(sharedWords(button), first, primary = true, onFocused = {}, onClick = onBack)
                return@Row
            }
            PageButton(sharedWords(button), first, primary = true, onFocused = {}, onClick = onTryAgain)
            PageButton(sharedWords(SharedR.string.action_back_to_details), back, onFocused = {}, onClick = onBack)
        }
    }
}

private class Words(val heading: String, val body: String?)

@Composable
private fun wordsFor(why: Unplayable, kind: String): Words = when (why) {
    Unplayable.OnThisDevice -> Words(
        sharedWords(SharedR.string.reason_octave_player_failed_title, "kind" to kind),
        sharedWords(SharedR.string.reason_octave_player_failed_body),
    )
    is Unplayable.Refused -> Words(reasonHeading(why.problem, kind), reasonBody(why.problem, kind))
}

@StringRes
private fun buttonFor(why: Unplayable): Int {
    val problem = (why as? Unplayable.Refused)?.problem ?: return SharedR.string.action_try_again
    if (problem.reason == TITLE_NOT_FOUND) return SharedR.string.action_back
    return when (problem.action) {
        Action.RETRY, Action.PLAY_AGAIN -> SharedR.string.action_try_again
        Action.CHOOSE_ANOTHER -> SharedR.string.action_back
        else -> SharedR.string.action_ok
    }
}
