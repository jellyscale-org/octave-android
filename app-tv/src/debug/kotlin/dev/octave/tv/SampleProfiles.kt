package dev.octave.tv

import dev.octave.contract.Me
import dev.octave.contract.Profile
import dev.octave.session.Answered
import dev.octave.session.SignedInServer
import dev.octave.tv.accounts.ProfileCalls

private val SAMPLE_PROFILES = listOf("maya" to "Maya", "sam" to "Sam", "leo" to "Leo")

private val NAME_TAKEN = Answered.Refused("name-taken", "reload")

// The stand-in accounts' profiles, with no server behind them: every account has the same three, and those added. Which
// one each is on is kept while the app runs.
internal class SampleProfiles : ProfileCalls {
    private val selected = mutableMapOf<SignedInServer, String>()

    private val profiles = SAMPLE_PROFILES.toMap(LinkedHashMap())

    override suspend fun profiles(of: SignedInServer): Answered<List<Profile>> {
        val current = selected[of] ?: SAMPLE_PROFILES.first().first
        return Answered.Ok(profiles.map { (id, name) -> Profile(current = id == current, id = id, name = name) })
    }

    override suspend fun select(on: SignedInServer, profileId: String): Answered<Unit> {
        selected[on] = profileId
        return Answered.Ok(Unit)
    }

    override suspend fun add(to: SignedInServer, name: String): Answered<Profile> {
        if (isTaken(name)) return NAME_TAKEN
        val id = "added-${profiles.size}"
        profiles[id] = name.trim()
        return Answered.Ok(Profile(current = false, id = id, name = name.trim()))
    }

    override suspend fun rename(on: SignedInServer, profileId: String, name: String): Answered<Profile> {
        if (isTaken(name, exceptId = profileId)) return NAME_TAKEN
        profiles[profileId] = name.trim()
        return Answered.Ok(Profile(current = profileId == selected[on], id = profileId, name = name.trim()))
    }

    private fun isTaken(name: String, exceptId: String? = null) =
        profiles.any { (id, kept) -> id != exceptId && kept.equals(name.trim(), ignoreCase = true) }

    override suspend fun me(of: SignedInServer): Answered<Me> =
        Answered.Ok(Me(accountName = "Maya Linden", isOperator = false))
}
