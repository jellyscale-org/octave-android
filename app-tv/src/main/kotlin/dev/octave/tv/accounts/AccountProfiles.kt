package dev.octave.tv.accounts

import dev.octave.contract.Profile
import dev.octave.session.SignedInServer
import dev.octave.tv.settings.fingerprintOf

// A profile, and the account it belongs to.
internal data class AccountProfile(val account: SignedInServer, val profile: Profile) {
    // Names this profile on this TV without saying who it is, for the choices the TV keeps.
    val fingerprint: String get() = fingerprintOf(account, profile.id)

    fun isSameAs(other: AccountProfile?): Boolean =
        other != null && other.account === account && other.profile.id == profile.id
}

// An account's profiles, as last read from its server.
internal sealed interface AccountProfiles {
    data object Loading : AccountProfiles

    data class Ready(val profiles: List<Profile>) : AccountProfiles

    // `noAnswer`: the server couldn't be reached; otherwise it answered with something else.
    data class Failed(val noAnswer: Boolean) : AccountProfiles
}

// Why the profile chosen didn't open.
internal sealed interface OpenProblem {
    // Whose profile it is.
    val account: SignedInServer

    // `still` is the profile in use all the same, if one is.
    data class Couldnt(
        override val account: SignedInServer,
        val name: String,
        val still: String?,
        val noAnswer: Boolean,
    ) : OpenProblem

    // `name` is null where it was never known.
    data class Removed(override val account: SignedInServer, val name: String?) : OpenProblem
}

// Which profile Octave opens without asking.
internal sealed interface Wanted {
    // The one chosen in Settings, by its fingerprint.
    data class Kept(val fingerprint: String) : Wanted

    // The one the account is on: a choice kept before accounts had profiles names the account only.
    data object Current : Wanted

    // After a new sign-in, an account's only profile; with more, the viewer chooses.
    data object OnlyOne : Wanted
}

internal data class Entering(val account: SignedInServer, val wanted: Wanted)
