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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import dev.octave.contract.Action
import dev.octave.player.LoadTrouble
import dev.octave.tv.grid.Icon
import dev.octave.tv.library.Loaded
import dev.octave.tv.library.TITLE_NOT_FOUND
import dev.octave.tv.reasonBody
import dev.octave.tv.reasonHeading
import dev.octave.tv.sharedWords
import dev.octave.tv.signin.ALERT_SIZE
import dev.octave.tv.title.PageButton
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

// The words take no more than the note's measure.
private val MEASURE = Tokens.sysSizeNoteMeasure.tvDp

// Why a film can't play.
internal sealed interface Unplayable {
    // This device couldn't play it, or the server answered as something else, or not at all.
    data object OnThisDevice : Unplayable

    // The server refused, with its reason and what the viewer may do.
    data class Refused(val problem: Loaded.Problem) : Unplayable

    // A wait passed its bound and the film stopped where it was: it never `started`, or it kept stopping, for what
    // Octave saw, and no more. `address` is the server's, for a lost connection.
    data class Stopped(val started: Boolean, val cause: StopCause, val address: String? = null) : Unplayable
}

// What Octave saw stop the film. Only what an answer, or its absence, says outright: a cause it can't see is Unknown.
internal enum class StopCause { NotReady, LostConnection, Unknown }

// A wait that gave up, as the message says it. A lost connection is named only where the server's address is known.
internal fun stoppedBy(gaveUp: GaveUp, address: String?): Unplayable.Stopped {
    val cause = when (gaveUp.trouble) {
        LoadTrouble.NOT_READY -> StopCause.NotReady
        LoadTrouble.NO_ANSWER -> if (address == null) StopCause.Unknown else StopCause.LostConnection
        null -> StopCause.Unknown
    }
    return Unplayable.Stopped(gaveUp.started, cause, address)
}

// When the film can't play: the alert icon and the reason's words in place of the picture, on the dark ground, read
// out as an alert, with the action focused. The player's own failure, and a server answering as something else or not
// at all, get the player's words with Try again, and Back to details beside it. A refusal gets the server's words and
// the button its action names: Try again for retry, play-again and any action Octave doesn't know, again with Back to
// details; Back for choose-another and a title gone; OK for the rest, which return to the page. A film that stopped
// waiting says why as far as Octave knows, with Try again, which carries on from the same place, and Back to the title
// beside it. `kind` is film or episode; `title` is what plays, and `backTo` the title its page is for, the show's for
// an episode.
@Composable
internal fun CantPlay(
    why: Unplayable,
    kind: String,
    title: String,
    backTo: String,
    onTryAgain: () -> Unit,
    onBack: () -> Unit,
) {
    val first = remember { FocusRequester() }
    val back = remember { FocusRequester() }
    LaunchedEffect(Unit) { first.requestFocus() }
    val words = wordsFor(why, kind, title)
    Column(
        Modifier
            .fillMaxSize()
            .background(OctaveColors.ground)
            .padding(horizontal = Tokens.sysSpaceInsetX.tvDp, vertical = Tokens.sysSpace2xl.tvDp),
        verticalArrangement = Arrangement.spacedBy(Tokens.sysSpaceM.tvDp, Alignment.CenterVertically),
    ) {
        Icon(SharedR.drawable.ic_alert, ALERT_SIZE, OctaveColors.textPrimary)
        Column(
            Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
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
            PageButton(backWords(why, backTo), back, onFocused = {}, onClick = onBack)
        }
    }
}

private class Words(val heading: String, val body: String?)

@Composable
private fun wordsFor(why: Unplayable, kind: String, title: String): Words = when (why) {
    Unplayable.OnThisDevice -> Words(
        sharedWords(SharedR.string.reason_octave_player_failed_title, "kind" to kind),
        sharedWords(SharedR.string.reason_octave_player_failed_body),
    )
    is Unplayable.Refused -> Words(reasonHeading(why.problem, kind), reasonBody(why.problem, kind))
    is Unplayable.Stopped -> stoppedWords(why, title)
}

// A lost connection names the server and never the device; otherwise the heading says whether the film started, and
// the line what Octave saw.
@Composable
private fun stoppedWords(why: Unplayable.Stopped, title: String): Words {
    if (why.cause == StopCause.LostConnection) {
        return Words(
            sharedWords(SharedR.string.player_lost_connection_title, "address" to why.address.orEmpty()),
            sharedWords(SharedR.string.player_lost_connection_body),
        )
    }
    val heading = if (why.started) SharedR.string.player_keeps_stopping_title else SharedR.string.player_not_starting_title
    val body = when (why.cause) {
        StopCause.NotReady -> SharedR.string.player_stopped_not_ready_body
        else -> SharedR.string.player_stopped_unknown_body
    }
    return Words(sharedWords(heading, "title" to title), sharedWords(body))
}

@Composable
private fun backWords(why: Unplayable, backTo: String): String {
    if (why is Unplayable.Stopped) return sharedWords(SharedR.string.action_back_to_title, "title" to backTo)
    return sharedWords(SharedR.string.action_back_to_details)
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
