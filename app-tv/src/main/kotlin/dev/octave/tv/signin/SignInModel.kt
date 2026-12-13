package dev.octave.tv.signin

import dev.octave.session.TvSignIn
import dev.octave.session.ServerCheck
import dev.octave.session.SignInState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.placeCursorAtEnd
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.octave.session.ParsedAddress
import dev.octave.session.ServerAddress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch

// A busy server's wait shorter than this shows no screen, until it happens this many times in a row.
private const val SHORT_BUSY_MILLIS = 5_000L
private const val SHORT_BUSIES_SHOWN = 3

// How long the move to Home may take before the code screen says the TV is signed in.
private const val SAY_SIGNED_IN_MILLIS = 1_000L

private const val ACCOUNT_OFF = "account-off"
private const val INVALID_REQUEST = "invalid-request"
private const val VERSION_NOT_SERVED = "version-not-served"
private const val UPDATE_APP = "update-app"

// Not a server reason: what the screen says when the sign-in itself failed, with the general words.
private const val OCTAVE_FAILED = "octave.unknown-reason"

// The TV's sign-in, one step at a time. `holdPresses` is called as one screen
// replaces another, so presses wait for its focus; `signedIn` once Home may open. `again` after the server ended the
// TV's sign-in: Octave didn't restart, so the code screen doesn't say it did.
internal class SignInModel(
    private val signIn: TvSignIn,
    private val remembered: RememberedServer,
    private val scope: CoroutineScope,
    private val holdPresses: () -> Unit,
    private val signedIn: () -> Unit,
    private val again: Boolean = false,
    private val now: () -> Long = System::currentTimeMillis,
) {
    val typed = TextFieldState()

    var step: Step by mutableStateOf(Step.Opening)
        private set

    // Counts the screens shown, so each takes its opening focus once.
    var screen by mutableIntStateOf(0)
        private set

    // The code screen opened straight after a restart is the first screen: Back there leaves Octave.
    var isFirstScreen = false
        private set

    // Set once the server has approved the code: nothing the viewer presses may then cancel or restart the sign-in.
    var approved = false
        private set

    // The note every code screen carries, after a restart in a build that can't keep a sign-in.
    private var lastingNote: CodeNote? = null
    private var work: Job? = null

    fun open() {
        work = scope.launch {
            val server = remembered.read()?.let(::usableServer)
            if (server == null) {
                show(Step.Address())
                return@launch
            }
            typed.setTextAndPlaceCursorAtEnd(server.shown)
            show(Step.Connecting(server))
            // The viewer accepted plain http before; where the name leads now is judged again.
            if (server.isPlain && !isStillAtHome(server, warned = true)) return@launch
            isFirstScreen = true
            lastingNote = CodeNote.Restarted.takeUnless { signIn.keepsSignIn || again }
            guarded(server) { follow(server) }
        }
    }

    // The address step, the kept address in the field to change: nothing is forgotten until a sign-in succeeds.
    fun openAtAddress() {
        work = scope.launch {
            remembered.read()?.let(::usableServer)?.let { typed.setTextAndPlaceCursorAtEnd(it.shown) }
            show(Step.Address())
        }
    }

    // Continue, or the keyboard's own key, on the address step.
    fun submit() {
        if (step !is Step.Address) return
        when (val parsed = ServerAddress.parse(withScheme(typed.text.toString()))) {
            ParsedAddress.Invalid -> show(Step.Address(AddressProblem.Invalid))
            ParsedAddress.PublicPlainHttp -> show(Step.Address(AddressProblem.PlainHttpRefused))
            is ParsedAddress.NeedsWarning -> judgePlain(Server(parsed.address))
            is ParsedAddress.Ready -> connect(Server(parsed.address))
        }
    }

    fun continuePlain() {
        val shown = step as? Step.PlainWarning ?: return
        connect(shown.server)
    }

    fun tryAgain() {
        when (val shown = step) {
            is Step.CantReach -> restart(shown.server) { askQuietly(shown) }
            is Step.CantApprove -> connect(shown.server)
            is Step.Refused -> connect(shown.server)
            else -> Unit
        }
    }

    // A new code at once, in place: the old one shows, without a refusal's note, until it comes.
    fun newCode() {
        if (approved) return
        val shown = step as? Step.Code ?: return
        show(Step.Code(shown.server, shown.waiting, shown.approval, lastingNote))
        restart(shown.server) { follow(shown.server) }
    }

    // The address step, the address kept.
    fun useAnotherServer() {
        if (approved) return
        work?.cancel()
        isFirstScreen = false
        lastingNote = null
        show(Step.Address())
    }

    // Answers whether Back stayed in sign-in; otherwise it leaves Octave.
    fun back(): Boolean {
        val shown = step
        if (approved) return true
        if (shown == Step.Opening || shown is Step.Address) return false
        if (shown is Step.Code && isFirstScreen) return false
        useAnotherServer()
        return true
    }

    private fun usableServer(kept: String): Server? = when (val parsed = ServerAddress.parse(kept)) {
        is ParsedAddress.Ready -> Server(parsed.address)
        is ParsedAddress.NeedsWarning -> Server(parsed.address)
        ParsedAddress.PublicPlainHttp, ParsedAddress.Invalid -> null
    }

    // Plain http is judged by where the name leads before anything is sent: the warning only when
    // every address is at home.
    private fun judgePlain(server: Server) {
        show(Step.Connecting(server))
        restart(server) {
            if (isStillAtHome(server, warned = false)) show(Step.PlainWarning(server))
        }
    }

    // Answers whether every address the name resolves to is at home; otherwise says why and answers false.
    private suspend fun isStillAtHome(server: Server, warned: Boolean): Boolean {
        when (reachOf(server.address)) {
            Reach.Home -> return true
            Reach.NotHome -> show(Step.Address(AddressProblem.PlainHttpRefused))
            Reach.Unresolved -> cantReach(server, warned)
        }
        return false
    }

    private fun connect(server: Server) {
        show(Step.Connecting(server))
        restart(server) { answer(server, signIn.check(server.address), warned = true) }
    }

    private suspend fun answer(server: Server, check: ServerCheck, warned: Boolean) {
        when (check) {
            ServerCheck.Ready -> follow(server)
            ServerCheck.NoAnswer -> cantReach(server, warned)
            ServerCheck.NotJellyscale -> show(Step.Address(AddressProblem.NotOctave(server.shown)))
            ServerCheck.VersionNotServed, ServerCheck.CantApproveTvs -> show(Step.CantApprove(server))
        }
    }

    private suspend fun cantReach(server: Server, warned: Boolean) {
        val shown = Step.CantReach(server, warned)
        show(shown)
        waitToAskAgain(shown)
    }

    private suspend fun waitToAskAgain(shown: Step.CantReach) {
        for (left in RETRY_SECONDS downTo 1) {
            shown.secondsLeft = left
            delay(1_000)
        }
        askQuietly(shown)
    }

    // Can't reach stays on screen while Octave asks again, so focus stays where the viewer left it. A plain address
    // not yet warned of is judged first, and then warned of.
    private suspend fun askQuietly(shown: Step.CantReach) {
        shown.secondsLeft = 0
        val server = shown.server
        if (server.isPlain && !shown.warned) {
            when (reachOf(server.address)) {
                Reach.Home -> show(Step.PlainWarning(server))
                Reach.NotHome -> show(Step.Address(AddressProblem.PlainHttpRefused))
                Reach.Unresolved -> waitToAskAgain(shown)
            }
            return
        }
        when (val check = signIn.check(server.address)) {
            ServerCheck.NoAnswer -> waitToAskAgain(shown)
            else -> answer(server, check, warned = true)
        }
    }

    // Follows one sign-in until it signs in or a refusal ends it.
    private suspend fun follow(server: Server) {
        var shortBusies = 0
        var lastRefusal: SignInState.Refused? = null
        signIn.signIn(server.address).takeWhile { state ->
            when (state) {
                is SignInState.Waiting -> {
                    shortBusies = 0
                    showCode(server, state)
                    true
                }
                is SignInState.Busy -> {
                    if (isShort(state)) shortBusies++
                    busy(server, state, shortBusies)
                    true
                }
                is SignInState.Refused -> {
                    lastRefusal = state
                    refused(server, state)
                }
                SignInState.SignedIn -> {
                    finish(server)
                    false
                }
            }
        }.collect()
        // A sign-in that ended without approval while a code shows was refused a new code: nothing asks about the
        // code on screen any more.
        val ended = lastRefusal ?: return
        if (!approved && step is Step.Code) showRefusal(server, ended)
    }

    // A new code replaces the old in place, its note kept until the viewer asks for another.
    private suspend fun showCode(server: Server, waiting: SignInState.Waiting) {
        val approval = approvalFor(waiting)
        val note = (step as? Step.Code)?.note ?: lastingNote
        show(Step.Code(server, waiting, approval, note))
    }

    private fun isShort(busy: SignInState.Busy) = busy.retryAtMillis - now() < SHORT_BUSY_MILLIS

    // The server is busy only while it is asked for a code, so a code on screen has run out or been given up: the
    // busy screen replaces it. Before a code, a short wait the server named shows nothing, until it happens again.
    private fun busy(server: Server, busy: SignInState.Busy, shortBusies: Int) {
        val quiet = step !is Step.Code && busy.waitGiven && isShort(busy) && shortBusies < SHORT_BUSIES_SHOWN
        if (quiet) return
        show(Step.Busy(server, busy.retryAtMillis, busy.waitGiven))
    }

    // Answers whether the sign-in goes on. While a code shows, every refusal keeps it with a note and the library
    // keeps asking about it, as the contract says: only sign-in-ended ends a code, and the library starts another.
    // Before a code, a refusal ends the sign-in.
    private fun refused(server: Server, refusal: SignInState.Refused): Boolean {
        val shown = step
        if (shown is Step.Code) {
            show(Step.Code(server, shown.waiting, shown.approval, noteFor(refusal)))
            return true
        }
        showRefusal(server, refusal)
        return false
    }

    // A version the server doesn't serve is the server's to fix, unless its action says updating Octave will.
    private fun showRefusal(server: Server, refusal: SignInState.Refused) {
        if (refusal.reason == VERSION_NOT_SERVED && refusal.action != UPDATE_APP) {
            show(Step.CantApprove(server))
            return
        }
        show(Step.Refused(server, refusal.reason, refusal.action))
    }

    // The note a refusal puts above a code: its own words where Octave has them, guided by its action, and otherwise
    // the general words for its action.
    private fun noteFor(refusal: SignInState.Refused): CodeNote = when {
        refusal.reason == ACCOUNT_OFF -> CodeNote.AccountOff
        refusal.reason == INVALID_REQUEST || refusal.action == UPDATE_APP -> CodeNote.UpdateApp
        refusal.reason == VERSION_NOT_SERVED -> CodeNote.CantApprove
        else -> CodeNote.Other(refusal.reason, refusal.action)
    }

    // Home, or the screen it opens on, is the confirmation. Only a move that takes a while says the TV is signed in,
    // on the code screen, whose buttons go: there is nothing left to press, and Back stays.
    private suspend fun finish(server: Server) {
        approved = true
        val code = step as? Step.Code
        val saying = scope.launch {
            delay(SAY_SIGNED_IN_MILLIS)
            code ?: return@launch
            show(Step.Code(server, code.waiting, code.approval, note = null, signedIn = true))
        }
        try {
            remembered.keep(server.address)
        } finally {
            saying.cancel()
        }
        signedIn()
    }

    private fun restart(server: Server, next: suspend () -> Unit) {
        work?.cancel()
        work = scope.launch { guarded(server, next) }
    }

    // Whatever the sign-in throws becomes the general words, never a crash.
    private suspend fun guarded(server: Server, next: suspend () -> Unit) {
        try {
            next()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            show(Step.Refused(server, OCTAVE_FAILED, "retry"))
        }
    }

    // A new screen takes its opening focus, and presses wait for it. A new code or note, or a busy server's new wait,
    // keeps the screen and the viewer's focus.
    private fun show(next: Step) {
        val sameScreen = (step is Step.Code && next is Step.Code) || (step is Step.Busy && next is Step.Busy)
        step = next
        // Back at the address, typing goes on from the end of the address kept.
        if (next is Step.Address) typed.edit { placeCursorAtEnd() }
        if (sameScreen) return
        screen++
        holdPresses()
    }
}
