package dev.octave.tv.accounts

import dev.octave.contract.Profile
import dev.octave.session.Answered
import dev.octave.session.SignedInServer
import dev.octave.tv.shownPlainly

// Adding a profile and renaming one. A name is the viewer's own text: it goes in no log.

// What came of a name the viewer gave.
internal sealed interface Named {
    data class As(val profile: AccountProfile) : Named

    data class Refused(val why: NameRefusal) : Named
}

internal enum class NameRefusal { Empty, Taken, TooMany, Other }

// A name as it was typed, and why it wasn't kept.
internal data class RefusedName(val typed: String, val why: NameRefusal)

private val REFUSALS = mapOf(
    "name-not-valid" to NameRefusal.Empty,
    "name-taken" to NameRefusal.Taken,
    "too-many-people" to NameRefusal.TooMany,
)

private fun refusalIn(answer: Answered<*>): NameRefusal =
    (answer as? Answered.Refused)?.let { REFUSALS[it.reason] } ?: NameRefusal.Other

// The server cleans a name as it keeps it.
private fun Profile.isCalled(typed: String) = shownPlainly(name) == shownPlainly(typed)

// One profile the viewer adds to `account`, however many presses of Add it takes.
internal class NewProfile(private val profiles: TvProfiles, val account: SignedInServer) {
    // The ids there before an Add whose answer was lost, which the server may have made all the same: a profile of that
    // name beyond these is the viewer's own, and is not added again.
    private var unheardSince: Set<String>? = null

    suspend fun add(typed: String): Named {
        if (typed.isBlank()) return Named.Refused(NameRefusal.Empty)
        val there = profiles.read(account) as? Answered.Ok ?: return Named.Refused(NameRefusal.Other)
        val before = unheardSince ?: there.value.map { it.id }.toSet()
        added(there.value, before, typed)?.let { return it }

        val answer = profiles.name(account) { add(account, typed) }
        if (answer is Answered.Ok) return Named.As(AccountProfile(account, answer.value))
        val refusal = refusalIn(answer)
        // These add nothing, so with no answer lost before, nothing was added.
        if (refusal != NameRefusal.Other && unheardSince == null) return Named.Refused(refusal)

        unheardSince = before
        val now = profiles.read(account) as? Answered.Ok ?: return Named.Refused(refusal)
        return added(now.value, before, typed) ?: Named.Refused(refusal)
    }

    private fun added(now: List<Profile>, before: Set<String>, typed: String): Named.As? =
        now.firstOrNull { it.id !in before && it.isCalled(typed) }?.let { Named.As(AccountProfile(account, it)) }
}

internal suspend fun TvProfiles.rename(shown: AccountProfile, typed: String): Named {
    if (typed.isBlank()) return Named.Refused(NameRefusal.Empty)
    val answer = name(shown.account) { rename(shown.account, shown.profile.id, typed) }
    if (answer is Answered.Ok) return Named.As(shown.copy(profile = answer.value))
    val refusal = refusalIn(answer)
    if (refusal != NameRefusal.Other) return Named.Refused(refusal)
    // The server may have renamed it all the same, or have removed it.
    val now = (read(shown.account) as? Answered.Ok)?.value?.firstOrNull { it.id == shown.profile.id }
    if (now?.isCalled(typed) != true) return Named.Refused(refusal)
    return Named.As(shown.copy(profile = now))
}
