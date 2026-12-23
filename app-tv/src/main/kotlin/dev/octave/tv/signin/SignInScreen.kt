package dev.octave.tv.signin

import dev.octave.session.TvSignIn
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import dev.octave.tv.KeyGate
import dev.octave.tv.LocalKeyGate
import dev.octave.tv.rememberOpenGate
import dev.octave.tv.ui.theme.OctaveColors

// The TV's sign-in, over the whole screen, until the server approves it; then `signedIn`. `again` once the TV has
// been signed in before while Octave was open. `atAddress` opens on the address step, the kept address in the field
// (Use another server). Where sign-in has no step left to go back to, Back is `onBack`'s, or else leaves Octave.
@Composable
internal fun SignInScreen(
    signIn: TvSignIn,
    signedIn: suspend () -> Unit,
    again: Boolean = false,
    atAddress: Boolean = false,
    onBack: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val gate = LocalKeyGate.current
    val scope = rememberCoroutineScope()
    val model = remember(signIn) {
        val remembered = RememberedServer.of(context)
        SignInModel(signIn, remembered, scope, holdPresses = gate::close, signedIn = signedIn, again = again)
    }
    LaunchedEffect(model) {
        if (atAddress) model.openAtAddress() else model.open()
    }
    SignInScreen(model, gate, onBack)
}

@Composable
private fun SignInScreen(model: SignInModel, gate: KeyGate, onBack: (() -> Unit)?) {
    val screen = model.screen
    val opening = remember(screen) { FocusRequester() }
    val codeFocus = remember(screen) { CodeFocus() }
    val openGate = rememberOpenGate()
    BackBehindGate(gate) { model.approved || codeFocus.back() || model.back() || backOutOfSignIn(onBack) }
    // Each new screen takes its opening focus before the presses that waited for it.
    LaunchedEffect(screen) {
        when (model.step) {
            Step.Opening -> Unit
            is Step.Code -> codeFocus.newCode.requestFocus()
            else -> opening.requestFocus()
        }
        withFrameNanos {}
        openGate()
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(OctaveColors.ground)
            // Once the server has approved the code, the remote's keys go nowhere until Home opens.
            .onPreviewKeyEvent { model.approved },
    ) {
        GroundWordmark()
        when (val step = model.step) {
            Step.Opening -> Unit
            is Step.Address -> AddressStep(model, step, opening)
            is Step.Connecting -> ConnectingStep(step, opening)
            is Step.PlainWarning -> PlainWarningStep(model, step, opening)
            is Step.CantReach -> CantReachStep(model, step, opening)
            is Step.CantApprove -> CantApproveStep(model, opening)
            is Step.Busy -> BusyStep(model, step, opening)
            is Step.Refused -> RefusedStep(model, step, opening)
            is Step.Code -> CodeStep(model, step, codeFocus)
        }
    }
}

// Answers whether Back went to the screen sign-in was opened from; with none, it leaves Octave.
private fun backOutOfSignIn(onBack: (() -> Unit)?): Boolean {
    val back = onBack ?: return false
    back()
    return true
}

// Back on a screen without the side menu: `stays` answers whether the screen kept it; otherwise it is the system's, and
// leaves Octave. It waits behind presses the gate holds.
@Composable
internal fun BackBehindGate(gate: KeyGate, stays: () -> Boolean) {
    val dispatcher = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
    val latestStays by rememberUpdatedState(stays)
    DisposableEffect(dispatcher) {
        val callback = object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (gate.holdsBack(::handleOnBackPressed)) return
                if (latestStays()) return
                isEnabled = false
                dispatcher.onBackPressed()
                isEnabled = true
            }
        }
        dispatcher.addCallback(callback)
        onDispose { callback.remove() }
    }
}
