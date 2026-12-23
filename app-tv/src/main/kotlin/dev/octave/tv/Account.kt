package dev.octave.tv

import androidx.compose.runtime.Composable
import dev.octave.contract.decodeIdentity
import dev.octave.session.ServerReply
import dev.octave.session.SignIns
import dev.octave.session.SignedInServer
import dev.octave.tv.accounts.StillSignedIn
import dev.octave.tv.accounts.TvProfiles
import dev.octave.tv.signin.shownAddress
import kotlinx.coroutines.flow.StateFlow

private const val IDENTITY_PATH = "/api"

// The server's words without the invisible marks, such as bidi overrides, that could turn the text around them.
internal fun shownPlainly(words: String): String =
    words.filterNot { Character.getType(it) == Character.FORMAT.toInt() || Character.isISOControl(it) }.trim()

// The account this TV is signed in to, for Settings.
internal class Account(private val signIns: SignIns) {
    // The address of the server signed in to, as the sign-in screens show it; null while no account is in use.
    val address: String? get() = signIns.active.value?.let { shownAddress(it.server) }

    // The sign-in in use, which Settings' Shared screen can open straight to; null while none is.
    val inUse: SignedInServer? get() = signIns.active.value

    // Every change of the sign-in in use, so Settings' Signed-in devices drops a list fetched under another one.
    val active: StateFlow<SignedInServer?> get() = signIns.active

    // Every sign-in this TV holds, for the one Shared screen opens straight to.
    val held: List<SignedInServer> get() = signIns.signedIn.value

    // The jellyscale release the server in use says it runs, for Settings' About; null with no answer. Identity is an
    // open operation, asked through the one signed-in client all the same; cancelling the caller cancels it.
    suspend fun serverRelease(): String? {
        val reply = signIns.active.value?.ask(IDENTITY_PATH) as? ServerReply.Answer ?: return null
        if (reply.status != 200) return null
        val release = runCatching { decodeIdentity(reply.body).release }.getOrNull() ?: return null
        return shownPlainly(release).takeIf { it.isNotBlank() }
    }
}

// What the app does with the account and the profiles this TV holds: Settings signs out, or signs out of every account
// to use another address, each answering what is still signed in, or null once done; and `whosWatching` draws Who's
// watching? over the screen.
internal class AccountChoices(
    val account: Account,
    val profiles: TvProfiles,
    val signOut: suspend () -> StillSignedIn?,
    val useAnotherAddress: suspend () -> StillSignedIn?,
    val whosWatching: @Composable () -> Unit,
)
