package dev.octave.tv.accounts

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.octave.tv.LocalKeyGate
import dev.octave.tv.R
import dev.octave.tv.rememberOpenGate
import dev.octave.tv.sharedWords
import dev.octave.tv.signin.BackBehindGate
import dev.octave.tv.signin.Body
import dev.octave.tv.signin.ButtonLook
import dev.octave.tv.signin.ButtonStack
import dev.octave.tv.signin.GroundWordmark
import dev.octave.tv.signin.Panes
import dev.octave.tv.signin.Question
import dev.octave.tv.signin.RETRY_SECONDS
import dev.octave.tv.signin.SignInButton
import dev.octave.tv.signin.Small
import dev.octave.tv.signin.Stacked
import dev.octave.tv.signin.announced
import dev.octave.tv.signin.retryWords
import dev.octave.tv.signin.shownAddress
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import kotlinx.coroutines.delay
import dev.octave.design.R as SharedR

// Opening a profile without asking: the ground until its server answers, then Home; where it doesn't, why, with Try
// again and Who's watching?. It asks again every 15 seconds, only while this shows.
@Composable
internal fun GoingStraight(profiles: TvProfiles, entering: Entering) {
    var tries by remember(entering) { mutableIntStateOf(0) }
    var secondsLeft by remember(entering) { mutableIntStateOf(0) }
    val lifecycle = LocalLifecycleOwner.current
    LaunchedEffect(entering, tries) {
        // Sign-in has asked once already.
        var wait = tries == 0 && profiles.enterFailed != null
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (profiles.entering === entering) {
                if (wait) {
                    // Coming back to the front, it asks at once.
                    wait = false
                    for (left in RETRY_SECONDS downTo 1) {
                        secondsLeft = left
                        delay(1_000)
                    }
                }
                secondsLeft = 0
                profiles.enter()
                wait = true
            }
        }
    }
    val gate = LocalKeyGate.current
    BackBehindGate(gate) { false }
    Box(Modifier.fillMaxSize().background(OctaveColors.ground)) {
        GroundWordmark()
        val failed = profiles.enterFailed
        if (failed == null) {
            Waiting()
            return@Box
        }
        NotReached(
            shownAddress(entering.account.server),
            failed,
            secondsLeft,
            onTryAgain = { if (secondsLeft > 0) tries++ },
            onAsk = profiles::ask,
        )
    }
}

// Nothing for a second, so a quick answer never flashes words; from then on Back works.
@Composable
private fun Waiting() {
    val openGate = rememberOpenGate()
    val lasting = rememberLasting(true)
    if (!lasting) return
    LaunchedEffect(Unit) { openGate() }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        OctaveText(
            stringResource(R.string.who_opening),
            OctaveType.body,
            Modifier.announced(),
            color = OctaveColors.textSecondary,
        )
    }
}

@Composable
private fun Why(failed: AccountProfiles.Failed, secondsLeft: Int, vararg named: Pair<String, Any>) {
    if (failed.noAnswer) {
        Body(mayBeOffWords(secondsLeft))
        return
    }
    Body(sharedWords(SharedR.string.reason_server_failed_body, *named))
    Small(retryWords(secondsLeft))
}

@Composable
private fun mayBeOffWords(secondsLeft: Int): String {
    if (secondsLeft <= 0) return stringResource(R.string.who_may_be_off_trying)
    return stringResource(R.string.who_may_be_off, sharedWords(SharedR.string.format_wait_seconds, "count" to secondsLeft))
}

@Composable
private fun NotReached(
    address: String,
    failed: AccountProfiles.Failed,
    secondsLeft: Int,
    onTryAgain: () -> Unit,
    onAsk: () -> Unit,
) {
    val tryAgain = remember { FocusRequester() }
    val ask = remember { FocusRequester() }
    val openGate = rememberOpenGate()
    LaunchedEffect(Unit) {
        tryAgain.requestFocus()
        withFrameNanos {}
        openGate()
    }
    val title = if (failed.noAnswer) SharedR.string.reason_octave_no_answer_title else SharedR.string.reason_server_failed_title
    val named = arrayOf<Pair<String, Any>>("serverNamed" to "address", "address" to address, "repeated" to "no")
    Panes(
        left = {
            Question(sharedWords(title, *named))
            Why(failed, secondsLeft, *named)
        },
        right = {
            ButtonStack {
                SignInButton(
                    sharedWords(SharedR.string.action_try_again),
                    tryAgain,
                    ButtonLook.Primary,
                    Stacked,
                    onClick = onTryAgain,
                )
                SignInButton(
                    sharedWords(SharedR.string.who_title),
                    ask,
                    ButtonLook.Secondary,
                    Stacked,
                    onClick = onAsk,
                )
            }
        },
    )
}
