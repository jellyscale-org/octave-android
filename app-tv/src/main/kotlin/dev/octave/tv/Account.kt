package dev.octave.tv

import dev.octave.session.SignIns
import dev.octave.tv.signin.shownAddress
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

// Lives as long as the app, not a screen: a sign-out the server is slow to hear still finishes after its screen goes.
private val accountWork = CoroutineScope(SupervisorJob() + Dispatchers.IO)

// The account this TV is signed in with, for Settings' Account group: the server's address, signing out, and ending
// the sign-in a new server's sign-in replaces. A TV holds one person; the latest sign-in is theirs. `forgetChoices`
// forgets what is that person's own on this TV (screen 09, B12).
internal class Account(private val signIns: SignIns, private val forgetChoices: suspend () -> Unit) {
    // The address of the server signed in to, as the sign-in screens show it; null while none is held.
    val address: String? get() = signIns.signedIn.value.lastOrNull()?.let { shownAddress(it.server) }

    // Ends every sign-in this TV holds. Each is forgotten here, in memory and in the protected store, before the
    // server is asked, so a sign-out the server didn't hear still signs this TV out. The person's choices go first,
    // as asking the server can take a minute.
    fun signOut(): Job = accountWork.launch {
        forgetChoices()
        signIns.signedIn.value.forEach { it.signOut() }
    }

    // Once a sign-in to another server succeeds, the one before it ends (screen 01, B20).
    fun endAllButLatest(): Job = signIns.endAllButLatest()
}

// The new sign-in is saved before those it replaces end, so Octave stopping in between leaves both held; opening
// again calls this too.
internal fun SignIns.endAllButLatest(): Job = accountWork.launch {
    signedIn.value.dropLast(1).forEach { it.signOut() }
}

// What Settings' Account group can do: show the account, sign out, and open the address step for another server.
internal class AccountChoices(val account: Account, val signOut: () -> Unit, val useAnotherServer: () -> Unit)
