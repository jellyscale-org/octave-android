package dev.octave.tv.signin

import dev.octave.session.SignIns
import dev.octave.session.TvSignIn
import dev.octave.session.ServerCheck
import dev.octave.session.SignInState
import dev.octave.session.ServerAddress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.Dns
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

// A stand-in for the Session library's sign-in by approval, in the debug build only, until that library exists. It
// sends nothing anywhere. What it does depends on the address's first label, so each screen can be reached by hand:
// slow (a long check), unreachable, web (not jellyscale), old (can't approve TVs), outdated (version not served), busy (58 s, then a
// code), update (invalid-request), off (a code, account-off while waiting, then still asking: approved later), plain (an approval page on public
// plain http), approve (a code, approved after 20 s). Any other address gets a code that is never approved. An approval
// adds the account to `signIns`, which lives while the app runs, so Choose an account can hold several by hand.
internal class FakeTvSignIn(private val signIns: SignIns) : TvSignIn {
    override val keepsSignIn = false

    private var codes = 0

    override suspend fun check(address: ServerAddress): ServerCheck {
        val behaviour = behaviourOf(address)
        delay(if (behaviour == "slow") SLOW_CHECK_MILLIS else CHECK_MILLIS)
        return when (behaviour) {
            "unreachable" -> ServerCheck.NoAnswer
            "web" -> ServerCheck.NotJellyscale
            "old" -> ServerCheck.CantApproveTvs
            "outdated" -> ServerCheck.VersionNotServed
            else -> ServerCheck.Ready
        }
    }

    override fun signIn(address: ServerAddress): Flow<SignInState> = flow {
        val behaviour = behaviourOf(address)
        if (behaviour == "update") {
            emit(SignInState.Refused("invalid-request", "update-app"))
            return@flow
        }
        if (behaviour == "busy") {
            emit(SignInState.Busy(System.currentTimeMillis() + BUSY_WAIT_MILLIS))
            delay(BUSY_WAIT_MILLIS)
        }
        emit(nextCode(address, behaviour))
        when (behaviour) {
            // Account-off reports the approving account; the same code still waits for another.
            "off" -> {
                delay(REFUSE_MILLIS)
                emit(SignInState.Refused("account-off", "sign-in"))
                delay(APPROVE_MILLIS)
                approved(address)
                emit(SignInState.SignedIn)
                return@flow
            }
            "approve" -> {
                delay(APPROVE_MILLIS)
                approved(address)
                emit(SignInState.SignedIn)
                return@flow
            }
        }
        // A code that runs out is replaced by a new one, as the server's sign-in-ended does.
        while (true) {
            delay(CODE_LIFETIME_MILLIS)
            emit(nextCode(address, behaviour))
        }
    }

    private suspend fun approved(address: ServerAddress) = withContext(Dispatchers.IO) {
        signIns.add(address, APPROVED_CREDENTIAL, Dns.SYSTEM, System.currentTimeMillis())
    }

    private fun nextCode(address: ServerAddress, behaviour: String): SignInState.Waiting {
        val code = CODES[codes % CODES.size]
        codes++
        val page = if (behaviour == "plain") PLAIN_PAGE else address.url.resolve("/tv").toString()
        return SignInState.Waiting(code, System.currentTimeMillis() + CODE_LIFETIME_MILLIS, page)
    }

    private fun behaviourOf(address: ServerAddress) = address.url.host.substringBefore('.')

    private companion object {
        const val CHECK_MILLIS = 400L
        const val SLOW_CHECK_MILLIS = 15_000L
        const val REFUSE_MILLIS = 8_000L
        const val APPROVE_MILLIS = 20_000L
        const val BUSY_WAIT_MILLIS = 58_000L
        const val CODE_LIFETIME_MILLIS = 600_000L
        const val PLAIN_PAGE = "http://watch.example.com/tv"
        // A stand-in credential, sent nowhere: the debug build plays sample titles.
        const val APPROVED_CREDENTIAL = "fake-approved"
        // The first is as wide as a code can be, so the screen is seen fitting it.
        val CODES = listOf("MWMW-WMWM", "BDFG-HJKL", "MPRT-VWXZ", "CDGH-KLNP", "QRST-VWXY")
    }
}
