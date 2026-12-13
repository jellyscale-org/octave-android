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

// The account this TV is signed in to, for Settings' Account group: the server's address and signing out. `forgetChoices`
// forgets what is that account's own on this TV.
internal class Account(private val signIns: SignIns, private val forgetChoices: suspend () -> Unit) {
    // The address of the server signed in to, as the sign-in screens show it; null while no account is in use.
    val address: String? get() = signIns.active.value?.let { shownAddress(it.server) }

    // Ends the account in use, and only it: the others stay signed in and ready to choose. It is forgotten here, in
    // memory and in the protected store, before the server is asked, so a sign-out the server didn't hear still signs
    // this account out. Its choices go first, as asking the server can take a minute.
    fun signOut(): Job = accountWork.launch {
        forgetChoices()
        val inUse = signIns.active.value ?: return@launch
        inUse.signOut()
    }
}

// What Settings' Account group can do: show the account, sign out, and open the address step for another server.
internal class AccountChoices(val account: Account, val signOut: () -> Unit, val useAnotherServer: () -> Unit)
