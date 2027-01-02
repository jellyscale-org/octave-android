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

    // Each answers the profile with its name as the server keeps it.
    suspend fun add(to: SignedInServer, name: String): Answered<Profile>

    suspend fun rename(on: SignedInServer, profileId: String, name: String): Answered<Profile>

    suspend fun me(of: SignedInServer): Answered<Me>
}

// Each account's own server answers, through Session's one signed-in client.
internal object ServerProfileCalls : ProfileCalls {
    override suspend fun profiles(of: SignedInServer) = of.listProfiles()

    override suspend fun select(on: SignedInServer, profileId: String) = on.selectProfile(profileId)

    override suspend fun add(to: SignedInServer, name: String) = to.createProfile(name)

    override suspend fun rename(on: SignedInServer, profileId: String, name: String) = on.renameProfile(profileId, name)

    override suspend fun me(of: SignedInServer) = of.me()
}
