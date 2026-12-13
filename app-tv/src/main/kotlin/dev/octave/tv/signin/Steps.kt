package dev.octave.tv.signin

import dev.octave.session.SignInState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.google.zxing.common.BitMatrix
import dev.octave.session.ParsedAddress
import dev.octave.session.ServerAddress

// Octave tries a server that doesn't answer again this often.
internal const val RETRY_SECONDS = 15

internal class Server(val address: ServerAddress) {
    val shown = shownAddress(address)
    val isPlain = !address.url.isHttps
}

internal sealed interface AddressProblem {
    data object Invalid : AddressProblem

    data object PlainHttpRefused : AddressProblem

    class NotOctave(val shown: String) : AddressProblem
}

// A line above the sentence that keeps the code in place.
internal sealed interface CodeNote {
    data object Restarted : CodeNote

    data object AccountOff : CodeNote

    data object UpdateApp : CodeNote

    data object CantApprove : CodeNote

    // A refusal Octave has no words of its own for, said by its reason and action.
    data class Other(val reason: String, val action: String) : CodeNote
}

// What the code screen may say of the server's approval page.
internal sealed interface Approval {
    // Shown, and opened by the QR code.
    class Linked(val page: String, val modules: BitMatrix) : Approval

    // Neither https nor on the home network: never shown or linked.
    data object NotAtHome : Approval

    // A link too long to read as a QR code, or none that can be made.
    data object Unusable : Approval
}

internal sealed interface Step {
    data object Opening : Step

    class Address(val problem: AddressProblem? = null) : Step

    class Connecting(val server: Server) : Step

    class PlainWarning(val server: Server) : Step

    // `warned`: the viewer has accepted the plain http warning, so asking again goes straight to the server.
    class CantReach(val server: Server, val warned: Boolean) : Step {
        // Zero while Octave is asking.
        var secondsLeft by mutableIntStateOf(RETRY_SECONDS)
    }

    class CantApprove(val server: Server) : Step

    // `waitGiven` is false when the server named no wait.
    class Busy(val server: Server, val retryAtMillis: Long, val waitGiven: Boolean) : Step

    class Refused(val server: Server, val reason: String, val action: String) : Step

    // Never saved: the code and its link live only here, while the screen shows. `signedIn` once the server has
    // approved it, while Home takes a while to open.
    class Code(
        val server: Server,
        val waiting: SignInState.Waiting,
        val approval: Approval,
        val note: CodeNote?,
        val signedIn: Boolean = false,
    ) : Step
}

// The approval page is linked only where the server's own address could be: https, or plain http
// whose every resolved address is at home. The link must also make a QR code a camera can read.
internal suspend fun approvalFor(waiting: SignInState.Waiting): Approval {
    val page = when (val parsed = ServerAddress.parse(waiting.approveAt)) {
        is ParsedAddress.Ready -> parsed.address
        is ParsedAddress.NeedsWarning -> parsed.address.takeIf { reachOf(it) == Reach.Home }
        ParsedAddress.PublicPlainHttp, ParsedAddress.Invalid -> null
    } ?: return Approval.NotAtHome
    // Bounded to a short link, so it is quick on any thread.
    val modules = qrModules(approvalLink(page, waiting.code)) ?: return Approval.Unusable
    return Approval.Linked(shownAddress(page), modules)
}
