package dev.octave.tv

import dev.octave.contract.Me
import dev.octave.contract.Profile
import dev.octave.session.Answered
import dev.octave.session.SignedInServer
import dev.octave.tv.accounts.ProfileCalls

private val SAMPLE_PROFILES = listOf("maya" to "Maya", "sam" to "Sam", "leo" to "Leo")

// The stand-in accounts' profiles, with no server behind them: every account has the same three. Which one each is on
// is kept while the app runs.
internal class SampleProfiles : ProfileCalls {
    private val selected = mutableMapOf<SignedInServer, String>()

    override suspend fun profiles(of: SignedInServer): Answered<List<Profile>> {
        val current = selected[of] ?: SAMPLE_PROFILES.first().first
        return Answered.Ok(SAMPLE_PROFILES.map { (id, name) -> Profile(current = id == current, id = id, name = name) })
    }

    override suspend fun select(on: SignedInServer, profileId: String): Answered<Unit> {
        selected[on] = profileId
        return Answered.Ok(Unit)
    }

    override suspend fun me(of: SignedInServer): Answered<Me> =
        Answered.Ok(Me(accountName = "Maya Linden", isOperator = false))
}
