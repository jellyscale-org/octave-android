package dev.octave.tv

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.octave.contract.decodeIdentity
import dev.octave.session.Answered
import dev.octave.session.ServerReply
import dev.octave.session.SignIns
import dev.octave.session.SignedInServer
import dev.octave.tv.signin.shownAddress
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val IDENTITY_PATH = "/api"

// The server's words without the invisible marks, such as bidi overrides, that could turn the text around them.
internal fun shownPlainly(words: String): String =
    words.filterNot { Character.getType(it) == Character.FORMAT.toInt() || Character.isISOControl(it) }.trim()

// Lives as long as the app, not a screen: a sign-out the server is slow to hear still finishes after its screen goes.
private val accountWork = CoroutineScope(SupervisorJob() + Dispatchers.IO)

// The account this TV is signed in to, for the account menu: the address, signing out, and the sign-out's progress.
internal class Account(private val signIns: SignIns) {
    // The address of the server signed in to, as the sign-in screens show it; null while no account is in use.
    val address: String? get() = signIns.active.value?.let { shownAddress(it.server) }

    // The day this sign-in was approved, which its disc takes a hue from; null while no account is in use.
    val signedInOnMillis: Long? get() = signIns.active.value?.signedInOnMillis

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

    // A sign-out the server is answering; the account menu keeps the viewer on its question meanwhile.
    var ending by mutableStateOf(false)
        private set

    // The server didn't end the account, which stays signed in here.
    var endFailed by mutableStateOf(false)
        private set

    // Ends the account in use, and only it, once the server says so: a TV that can't reach the server keeps the
    // account. `onEnded` runs when the server has ended it. The account is read here, before the work starts, so an
    // account chosen meanwhile cannot redirect this sign-out.
    fun end(onEnded: () -> Unit) {
        if (ending) return
        val inUse = signIns.active.value ?: return
        ending = true
        endFailed = false
        accountWork.launch {
            val ended = inUse.signOutOnceTheServerSaysSo() == Answered.Ok(Unit)
            withContext(Dispatchers.Main) {
                ending = false
                endFailed = !ended
                if (ended) onEnded()
            }
        }
    }

    // A refusal the viewer has seen.
    fun clearEndFailure() {
        endFailed = false
    }
}

// What the account menu can do: show the account, sign out, and open the address step for another server.
internal class AccountChoices(val account: Account, val signOut: () -> Unit, val useAnotherServer: () -> Unit)
