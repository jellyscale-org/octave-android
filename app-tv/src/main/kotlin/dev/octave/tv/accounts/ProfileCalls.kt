package dev.octave.tv.accounts

import dev.octave.contract.Me
import dev.octave.contract.Profile
import dev.octave.session.Answered
import dev.octave.session.SignedInServer

// What is asked of a server about an account's profiles.
internal interface ProfileCalls {
    suspend fun profiles(of: SignedInServer): Answered<List<Profile>>

    // Makes this TV act as the profile, for everything it asks the server from then on.
    suspend fun select(on: SignedInServer, profileId: String): Answered<Unit>

    suspend fun me(of: SignedInServer): Answered<Me>
}

// Each account's own server answers, through Session's one signed-in client.
internal object ServerProfileCalls : ProfileCalls {
    override suspend fun profiles(of: SignedInServer) = of.listProfiles()

    override suspend fun select(on: SignedInServer, profileId: String) = on.selectProfile(profileId)

    override suspend fun me(of: SignedInServer) = of.me()
}
