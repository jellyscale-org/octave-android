package dev.octave.tv.signin

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import dev.octave.contract.Action
import dev.octave.tv.grid.Icon
import dev.octave.tv.library.Loaded
import dev.octave.tv.reasonBody
import dev.octave.tv.reasonHeading
import dev.octave.tv.sharedWords
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.tvDp
import kotlin.math.max
import kotlinx.coroutines.delay
import dev.octave.design.R as SharedR

private const val INVALID_REQUEST = "invalid-request"
private val CHECK_SIZE = 112.tvDp
private val CHECK_ICON = 64.tvDp

// Too busy before a code: the server's wait, counted down; Octave asks again by itself, so the only button is Use
// another server. The count is read when the screen appears, never every second.
@Composable
internal fun BusyStep(model: SignInModel, step: Step.Busy, opening: FocusRequester) {
    var secondsLeft by remember(step) { mutableIntStateOf(secondsUntil(step.retryAtMillis)) }
    LaunchedEffect(step) {
        while (secondsLeft > 0) {
            delay(1_000)
            secondsLeft = secondsUntil(step.retryAtMillis)
        }
    }
    val wait = sharedWords(SharedR.string.format_wait_seconds, "count" to secondsLeft)
    Panes(
        left = {
            Question(sharedWords(SharedR.string.sign_in_busy_title))
            Body(sharedWords(SharedR.string.sign_in_busy_body, "wait" to wait))
        },
        right = {
            ButtonStack {
                SignInButton(
                    sharedWords(SharedR.string.action_change_server),
                    opening,
                    ButtonLook.Secondary,
                    Stacked,
                    onClick = model::useAnotherServer,
                )
            }
        },
    )
}

private fun secondsUntil(atMillis: Long): Int {
    val millis = atMillis - System.currentTimeMillis()
    return max(0, ((millis + 999) / 1_000).toInt())
}

// A refusal before a code: Octave's own fault says that updating may fix it; anything else, known or not, has the
// reason's words, or the general ones. Try again has focus.
@Composable
internal fun RefusedStep(model: SignInModel, step: Step.Refused, opening: FocusRequester) {
    val problem = Loaded.Problem(step.reason, Action.entries.firstOrNull { it.wire == step.action } ?: Action.RETRY)
    val updateApp = step.reason == INVALID_REQUEST
    val heading = if (updateApp) sharedWords(SharedR.string.sign_in_update_title) else reasonHeading(problem)
    val body = if (updateApp) sharedWords(SharedR.string.reason_action_update_app_sentence) else reasonBody(problem)
    TryAgainStep(model, heading, body, opening)
}

// A server that can't sign in TVs (screen 01, B12): why, Try again focused, Use another server beside it.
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
    Panes(
        left = {
            Question(heading)
            body?.let { Body(it) }
        },
        right = {
            ButtonStack {
                SignInButton(
                    sharedWords(SharedR.string.action_try_again),
                    opening,
                    ButtonLook.Primary,
                    Stacked,
                    onClick = model::tryAgain,
                )
                SignInButton(
                    sharedWords(SharedR.string.action_change_server),
                    other,
                    ButtonLook.Secondary,
                    Stacked,
                    onClick = model::useAnotherServer,
                )
            }
        },
    )
}

// Approved (screen 01, B11): read as it appears; nothing to press, and Home opens by itself.
@Composable
internal fun SignedInStep() {
    Panes(
        left = {
            Box(
                Modifier
                    .size(CHECK_SIZE)
                    .background(OctaveColors.accentFill, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(SharedR.drawable.ic_check, CHECK_ICON, OctaveColors.textOnAccent)
            }
            Question(sharedWords(SharedR.string.sign_in_approved_title), Modifier.padding(top = 40.tvDp), live = true)
            Body(sharedWords(SharedR.string.sign_in_approved_body_unnamed))
        },
        right = {},
    )
}
