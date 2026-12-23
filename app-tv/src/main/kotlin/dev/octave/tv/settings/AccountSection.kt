package dev.octave.tv.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import dev.octave.tv.AccountChoices
import dev.octave.tv.accounts.StillSignedIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

// What the Account section asks before it signs anything out.
internal enum class AccountQuestion { UseAnotherAddress, SignOut }

internal enum class AccountButton(val key: String) { Cancel("account-cancel"), Go("account-go") }

// The question open in the Account section's pane, from its row's Select until Cancel, Back or the sign-out. While one
// is open every press is its own. `moveFocus` puts focus on `focusedKey`; `drawnAfresh` does so once the pane is drawn.
internal class AccountQuestions(
    private val scope: CoroutineScope,
    private val choices: AccountChoices,
    private val moveFocus: () -> Unit,
    private val drawnAfresh: () -> Unit,
) {
    var asking by mutableStateOf<AccountQuestion?>(null)
        private set

    // Waiting for a server to end the sign-in.
    var waiting by mutableStateOf(false)
        private set

    // The sign-in that wasn't ended, and why.
    var stillSignedIn by mutableStateOf<StillSignedIn?>(null)
        private set

    private var focused by mutableStateOf(AccountButton.Cancel)
    private var signingOut: Job? = null

    // Cancel comes first and takes focus, but after a sign-out that failed, where trying again does.
    val buttons: List<AccountButton>
        get() = if (stillSignedIn == null) listOf(AccountButton.Cancel, AccountButton.Go) else listOf(AccountButton.Go, AccountButton.Cancel)

    val focusedKey: String get() = focused.key

    fun ask(question: AccountQuestion) {
        asking = question
        focused = AccountButton.Cancel
        drawnAfresh()
    }

    // Stops waiting too, which leaves this TV signed in.
    fun close() {
        stopWaiting()
        asking = null
        stillSignedIn = null
        drawnAfresh()
    }

    fun press(key: Key) {
        when (key) {
            Key.DirectionUp -> moveTo(buttons.first())
            Key.DirectionDown -> moveTo(buttons.last())
            in SELECT -> choose(focused)
        }
    }

    fun choose(button: AccountButton) {
        if (button == AccountButton.Cancel) return close()
        val question = asking ?: return
        if (waiting) return
        waiting = true
        stillSignedIn = null
        focused = AccountButton.Go
        drawnAfresh()
        signingOut = scope.launch {
            stillSignedIn = signOutFor(question)
            waiting = false
            drawnAfresh()
        }
    }

    fun stopWaiting() {
        signingOut?.cancel()
        signingOut = null
        waiting = false
    }

    private suspend fun signOutFor(question: AccountQuestion): StillSignedIn? = when (question) {
        AccountQuestion.UseAnotherAddress -> choices.useAnotherAddress()
        AccountQuestion.SignOut -> choices.signOut()
    }

    private fun moveTo(button: AccountButton) {
        focused = button
        moveFocus()
    }
}
