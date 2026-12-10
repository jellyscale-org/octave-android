package dev.octave.tv.signin

import dev.octave.session.ServerAddress
import dev.octave.session.ServerCheck
import dev.octave.session.SignInState
import dev.octave.session.TvSignIn
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

// The names the debug network security config allows plain http to. From the emulator they reach this computer
// through adb reverse.
private val THIS_COMPUTER = setOf("localhost", "127.0.0.1")

/**
 * A development build signs in only to a development server on this computer: any other address is never asked, and
 * reads as one that can't be reached.
 */
internal class ThisComputerOnly(private val signIn: TvSignIn) : TvSignIn {
    override val keepsSignIn: Boolean get() = signIn.keepsSignIn

    override suspend fun check(address: ServerAddress): ServerCheck {
        if (!isThisComputer(address)) return ServerCheck.NoAnswer
        return signIn.check(address)
    }

    override fun signIn(address: ServerAddress): Flow<SignInState> {
        if (!isThisComputer(address)) return flowOf(SignInState.Refused("", "check-address"))
        return signIn.signIn(address)
    }

    private fun isThisComputer(address: ServerAddress) = address.url.host in THIS_COMPUTER
}
