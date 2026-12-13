package dev.octave.tv.signin

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import dev.octave.contract.Action
import dev.octave.tv.grid.Icon
import dev.octave.tv.library.Loaded
import dev.octave.tv.reasonBody
import dev.octave.tv.reasonHeading
import dev.octave.tv.sharedWords
import dev.octave.tv.ui.theme.OctaveColors
import kotlin.math.max
import kotlinx.coroutines.delay
import dev.octave.design.R as SharedR

private const val INVALID_REQUEST = "invalid-request"
private const val UPDATE_APP = "update-app"

// Too busy before a code: the server's wait, counted down; Octave asks again by itself, so the only button, and the
// primary, is Use another server. The count is read when the screen appears, never every second.
@Composable
internal fun BusyStep(model: SignInModel, step: Step.Busy, opening: FocusRequester) {
    var secondsLeft by remember(step) { mutableIntStateOf(secondsUntil(step.retryAtMillis)) }
    LaunchedEffect(step) {
        while (secondsLeft > 0) {
            delay(1_000)
            secondsLeft = secondsUntil(step.retryAtMillis)
        }
    }
    WholeScreenError(sharedWords(SharedR.string.sign_in_busy_title), busyWords(step.waitGiven, secondsLeft)) {
        OutcomeButton(SharedR.string.action_change_server, opening, ButtonLook.Primary, model::useAnotherServer)
    }
}

// The server's wait, counted down; with none named, or once it has run out, that Octave will try again shortly.
@Composable
private fun busyWords(waitGiven: Boolean, secondsLeft: Int): String {
    if (!waitGiven || secondsLeft <= 0) return sharedWords(SharedR.string.sign_in_busy_body_shortly)
    val wait = sharedWords(SharedR.string.format_wait_seconds, "count" to secondsLeft)
    return sharedWords(SharedR.string.sign_in_busy_body, "wait" to wait)
}

// A refusal as the reason words read it: an action Octave doesn't know is retry.
internal fun problemOf(reason: String, action: String) =
    Loaded.Problem(reason, Action.entries.firstOrNull { it.wire == action } ?: Action.RETRY)

private fun secondsUntil(atMillis: Long): Int {
    val millis = atMillis - System.currentTimeMillis()
    return max(0, ((millis + 999) / 1_000).toInt())
}

// A refusal before a code: Octave's own fault, or any refusal whose action is to update Octave, says that updating may
// fix it; anything else, known or not, has the reason's words, or the general ones. Try again has focus.
@Composable
internal fun RefusedStep(model: SignInModel, step: Step.Refused, opening: FocusRequester) {
    val problem = problemOf(step.reason, step.action)
    val updateApp = step.reason == INVALID_REQUEST || step.action == UPDATE_APP
    val heading = if (updateApp) sharedWords(SharedR.string.sign_in_update_title) else reasonHeading(problem)
    val body = if (updateApp) sharedWords(SharedR.string.reason_action_update_app_sentence) else reasonBody(problem)
    TryAgainStep(model, heading, body, opening)
}

// A server that can't sign in TVs: why, Try again focused, Use another server beside it.
@Composable
internal fun CantApproveStep(model: SignInModel, opening: FocusRequester) {
    TryAgainStep(
        model,
        sharedWords(SharedR.string.sign_in_cant_approve_title_unnamed),
        sharedWords(SharedR.string.sign_in_cant_approve_body),
        opening,
    )
}

@Composable
private fun TryAgainStep(model: SignInModel, heading: String, body: String?, opening: FocusRequester) {
    val other = remember { FocusRequester() }
    WholeScreenError(heading, body) {
        OutcomeButton(SharedR.string.action_try_again, opening, ButtonLook.Primary, model::tryAgain)
        OutcomeButton(SharedR.string.action_change_server, other, ButtonLook.Secondary, model::useAnotherServer)
    }
}

// The sign-in error's layout, as every whole-screen error takes it: the alert icon, what happened, what may be wrong
// and what Octave does next, then the buttons side by side.
@Composable
private fun WholeScreenError(heading: String, body: String?, buttons: @Composable RowScope.() -> Unit) {
    Ground {
        Icon(SharedR.drawable.ic_alert, ALERT_SIZE, OctaveColors.textPrimary)
        Warning(heading)
        body?.let { Line(it) }
        Row(
            Modifier.padding(top = BUTTON_GAP),
            horizontalArrangement = Arrangement.spacedBy(BUTTONS_APART),
            content = buttons,
        )
    }
}

@Composable
private fun OutcomeButton(@StringRes words: Int, requester: FocusRequester, look: ButtonLook, onClick: () -> Unit) {
    SignInButton(
        sharedWords(words),
        requester,
        look,
        Modifier.widthIn(min = BUTTON_MIN_WIDTH),
        roomForLift = false,
        onClick = onClick,
    )
}
