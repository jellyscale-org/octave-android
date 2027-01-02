package dev.octave.tv

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import dev.octave.contract.Action
import dev.octave.tv.library.GENERAL_REASON
import dev.octave.tv.library.Loaded
import dev.octave.tv.library.TITLE_NOT_FOUND
import dev.octave.tv.grid.Icon
import dev.octave.tv.signin.ALERT_SIZE
import dev.octave.tv.signin.ButtonLook
import dev.octave.tv.signin.SignInButton
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

// The words take no more than the note's measure.
private val MEASURE = Tokens.sysSizeNoteMeasure.tvDp

// A message's one button: its words, and what Select does.
internal class MessageButton(@StringRes val words: Int, val requester: FocusRequester, val onClick: () -> Unit)

// Words in place of a screen or a list: the alert icon when something failed, a heading, what happens next, and at
// most one button, the primary the whole-screen errors draw.
@Composable
internal fun Message(heading: String, body: String?, button: MessageButton?, modifier: Modifier = Modifier, alert: Boolean = true) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Tokens.sysSpaceM.tvDp)) {
        if (alert) Icon(SharedR.drawable.ic_alert, ALERT_SIZE, OctaveColors.textPrimary)
        OctaveText(
            heading,
            OctaveType.heading,
            Modifier.widthIn(max = MEASURE).semantics { heading() },
            color = OctaveColors.textDisplay,
        )
        body?.let {
            OctaveText(it, OctaveType.lead, Modifier.widthIn(max = MEASURE), color = OctaveColors.textSecondary)
        }
        button?.let {
            Row(Modifier.padding(top = Tokens.sysSpaceL.tvDp)) {
                SignInButton(
                    sharedWords(it.words),
                    it.requester,
                    ButtonLook.Primary,
                    takesOver = LocalTakesOver.current,
                    onClick = it.onClick,
                )
            }
        }
    }
}

// Why titles couldn't be loaded, in the refusal's words, with its one button.
@Composable
internal fun ProblemMessage(problem: Loaded.Problem, server: String?, requester: FocusRequester, onRetry: () -> Unit) {
    val button = buttonFor(problem)
    Message(
        reasonHeading(problem, address = server),
        reasonBody(problem, address = server),
        MessageButton(button.words, requester) { if (button == ProblemButton.TryAgain) onRetry() },
    )
}

// A refusal's one button. It follows the refusal's action (reasons.en.json, octave.unknown-reason): retry, and any
// action Octave doesn't know, ask again; the others can only be read, so OK. A title gone has Back, as its own words
// say. Where the build can sign in, sign-in gives way to the signed-out screen (SignedOut.kt); elsewhere it gets OK.
internal enum class ProblemButton(@StringRes val words: Int) {
    TryAgain(SharedR.string.action_try_again),
    Ok(SharedR.string.action_ok),
    Back(SharedR.string.action_back),
}

internal fun buttonFor(problem: Loaded.Problem): ProblemButton {
    if (problem.reason == TITLE_NOT_FOUND) return ProblemButton.Back
    if (problem.action == Action.RETRY) return ProblemButton.TryAgain
    return ProblemButton.Ok
}

private class ReasonWords(@StringRes val title: Int, @StringRes val body: Int?)

// The server's reasons whose words Octave knows (the :design library's strings.xml). Any other gets the general words.
private val serverWords = mapOf(
    "not-signed-in" to ReasonWords(
        SharedR.string.reason_server_not_signed_in_title,
        SharedR.string.reason_server_not_signed_in_body,
    ),
    "forbidden" to ReasonWords(SharedR.string.reason_server_forbidden_title, SharedR.string.reason_server_forbidden_body),
    "title-not-found" to ReasonWords(
        SharedR.string.reason_server_title_not_found_title,
        SharedR.string.reason_server_title_not_found_body,
    ),
    "invalid-request" to ReasonWords(
        SharedR.string.reason_server_invalid_request_title,
        SharedR.string.reason_server_invalid_request_body,
    ),
    "failed" to ReasonWords(SharedR.string.reason_server_failed_title, SharedR.string.reason_server_failed_body),
)

private val generalWords = ReasonWords(SharedR.string.reason_octave_unknown_reason_title, null)

// The sentence an action adds to the general words.
private val actionSentences = mapOf(
    Action.ASK_OPERATOR to SharedR.string.reason_action_ask_operator_sentence,
    Action.CHECK_ADDRESS to SharedR.string.reason_action_check_address_sentence,
    Action.UPDATE_APP to SharedR.string.reason_action_update_app_sentence,
)

// The sentence an action adds after a screen's own words for what failed; none where the action asks again.
@Composable
internal fun actionSentence(problem: Loaded.Problem, address: String? = null): String? {
    val sentence = actionSentences[problem.action] ?: return null
    // These sentences name the server as `serverName`, where the TV knows its address.
    val named = if (address == null) "other" else "yes"
    return sharedWords(sentence, "serverNamed" to named, "serverName" to address.orEmpty())
}

// The server is named by its address where the TV knows it, and as "the server" otherwise. `kind` is film, show or
// other.
private fun wordArguments(address: String?, kind: String): Array<Pair<String, Any>> = arrayOf(
    "serverNamed" to if (address == null) "other" else "address",
    "address" to address.orEmpty(),
    "kind" to kind,
    "repeated" to "no",
)

@Composable
internal fun reasonHeading(problem: Loaded.Problem, kind: String = "other", address: String? = null): String =
    sharedWords(wordsFor(problem).title, *wordArguments(address, kind))

@Composable
internal fun reasonBody(problem: Loaded.Problem, kind: String = "other", address: String? = null): String? {
    val words = wordsFor(problem)
    val body = words.body ?: actionSentences[problem.action].takeIf { words === generalWords } ?: return null
    return sharedWords(body, *wordArguments(address, kind))
}

private fun wordsFor(problem: Loaded.Problem): ReasonWords {
    if (problem.reason == GENERAL_REASON) return generalWords
    return serverWords[problem.reason] ?: generalWords
}
