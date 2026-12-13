package dev.octave.session

import kotlinx.coroutines.flow.Flow

/** A TV's sign-in by approval: the TV shows a code, and a signed-in person approves it on their own device. */
interface TvSignIn {
    /** Whether a sign-in outlasts the app. Without it, a restart asks for approval again. */
    val keepsSignIn: Boolean

    /** Asks the server at [address] whether it can sign in a TV. */
    suspend fun check(address: ServerAddress): ServerCheck

    /**
     * One sign-in by approval at [address], from its first code until it ends with [SignInState.SignedIn] or a
     * refusal before a code. A code that runs out or that the server ends is replaced by a new one. While a code
     * waits, a refusal with an action other than retry is passed on, and the same code is asked about again until
     * it runs out, as the contract says; a moment's failure is not passed on. Cancelling the collection abandons it.
     */
    fun signIn(address: ServerAddress): Flow<SignInState>
}

enum class ServerCheck { Ready, NoAnswer, NotJellyscale, VersionNotServed, CantApproveTvs }

sealed interface SignInState {
    /**
     * A code for a signed-in person to approve at [approveAt], the page the server names, as it named it: judge it by
     * the address rules before showing or linking it. [expiresAtMillis] is on this device's clock, in milliseconds
     * since the epoch.
     */
    data class Waiting(val code: String, val expiresAtMillis: Long, val approveAt: String) : SignInState {
        override fun toString(): String = "Waiting([redacted])"
    }

    /**
     * The server is too busy to give a code; it is asked again at [retryAtMillis], on this device's clock.
     * [waitGiven] is false when the server named no wait and Octave chose its own.
     */
    data class Busy(val retryAtMillis: Long, val waitGiven: Boolean = true) : SignInState

    /**
     * The contract's reason and action, as the server sent them, known to Octave or not. [reason] is empty when the
     * answer was not jellyscale's, or there was none; [action] then follows the contract's rule for such an answer.
     */
    data class Refused(val reason: String, val action: String) : SignInState

    /** Signed in: the sign-in is in [SignIns]. */
    data object SignedIn : SignInState
}
