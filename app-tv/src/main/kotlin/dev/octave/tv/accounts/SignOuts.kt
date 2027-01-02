package dev.octave.tv.accounts

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.octave.session.Answered
import dev.octave.session.SignIns
import dev.octave.session.SignOut
import dev.octave.session.SignedInServer
import dev.octave.tv.signin.shownAddress

// The reason a server gives when it has too much to do to answer now.
private const val BUSY_REASON = "unavailable"

internal enum class NotSignedOut { NoAnswer, Offline, Busy, Other }

// The sign-in at `address` wasn't ended, and stays on this TV.
internal data class StillSignedIn(val address: String, val why: NotSignedOut)

// Signs accounts out for the viewer, each only once its server has ended it.
internal class SignOuts(
    private val signIns: SignIns,
    private val profiles: TvProfiles,
    private val offline: () -> Boolean,
) {
    // An account that goes meanwhile was signed out here, not by its server.
    var underWay by mutableStateOf(false)
        private set

    // The account in use, and only it. Null once it is signed out.
    suspend fun signOut(): StillSignedIn? {
        val account = profiles.inUse?.account ?: return null
        return whileUnderWay { end(account) }
    }

    // Every account on this TV, the one in use last, so its profile stays in use where one can't be ended.
    suspend fun signOutOfAll(): StillSignedIn? = whileUnderWay {
        val inUse = profiles.inUse?.account
        profiles.stillHeld(signIns.signedIn.value).sortedBy { it === inUse }.firstNotNullOfOrNull { end(it) }
    }

    private suspend fun <Result> whileUnderWay(work: suspend () -> Result): Result {
        underWay = true
        try {
            return work()
        } finally {
            underWay = false
        }
    }

    private suspend fun end(account: SignedInServer): StillSignedIn? {
        val why = when (val answer = account.signOutOnceTheServerSaysSo()) {
            is Answered.Ok -> {
                profiles.signedOut(account, notice = answer.value == SignOut.HadEnded)
                return null
            }
            Answered.NoAnswer -> if (offline()) NotSignedOut.Offline else NotSignedOut.NoAnswer
            Answered.Failed -> NotSignedOut.Other
            is Answered.Refused -> if (answer.reason == BUSY_REASON) NotSignedOut.Busy else NotSignedOut.Other
        }
        return StillSignedIn(shownAddress(account.server), why)
    }
}
