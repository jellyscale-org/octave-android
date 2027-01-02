package dev.octave.tv.accounts

import dev.octave.contract.Me
import dev.octave.contract.Profile
import dev.octave.session.Answered
import dev.octave.session.SignedInServer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

internal const val MAYA = "1f8f7c2a-4a63-4b8e-9fd4-6b7f9b4e2a10"
internal const val SAM = "8c2d5e31-7b9a-4c6d-8e2f-1a3b5c7d9e02"
internal const val LEO = "3b1d9a77-0f52-4d3e-a1c6-52e8f7b0c913"

internal val SESSION_ENDED = Answered.Refused("not-signed-in", "sign-in")
internal val BUSY = Answered.Refused("unavailable", "retry")
internal val NAME_TAKEN = Answered.Refused("name-taken", "reload")

// Each account's profiles as its server keeps them, the first one selected until another is. An account nobody named
// profiles for has one. Every answer can be replaced, to fail or to wait.
internal class ScriptedProfiles : ProfileCalls {
    private val kept = ConcurrentHashMap<SignedInServer, List<Profile>>()
    private val names = ConcurrentHashMap<SignedInServer, String>()

    // Each request, in the order the server had them: "list", "select <id>", "add <name>", "rename <id> <name>".
    val asked = CopyOnWriteArrayList<String>()

    // Each answers in the server's place; null leaves the server to answer.
    @Volatile var list: suspend (SignedInServer) -> Answered<List<Profile>>? = { null }
    @Volatile var selection: suspend (SignedInServer, String) -> Answered<Unit>? = { _, _ -> null }
    @Volatile var adding: suspend (SignedInServer, String) -> Answered<Profile>? = { _, _ -> null }
    @Volatile var renaming: suspend (SignedInServer, String) -> Answered<Profile>? = { _, _ -> null }
    @Volatile var naming: suspend (SignedInServer) -> Answered<Me>? = { null }

    fun has(account: SignedInServer, vararg profiles: Pair<String, String>) {
        kept[account] = profiles.mapIndexed { index, (id, name) -> Profile(index == 0, id, name) }
    }

    fun named(account: SignedInServer, name: String) {
        names[account] = name
    }

    // As another device removes one: the earliest left is selected where it was.
    fun remove(account: SignedInServer, id: String) {
        val left = of(account).filterNot { it.id == id }
        val selected = left.firstOrNull { it.current } ?: left.first()
        kept[account] = left.map { it.copy(current = it.id == selected.id) }
    }

    // As the server makes a selection.
    fun make(account: SignedInServer, id: String) {
        kept[account] = of(account).map { it.copy(current = it.id == id) }
    }

    // As the server adds one, its name without the spaces around it.
    fun makeNew(account: SignedInServer, name: String): Profile {
        val added = Profile(current = false, id = "added-${of(account).size}", name = name.trim())
        kept[account] = of(account) + added
        return added
    }

    fun makeRenamed(account: SignedInServer, id: String, name: String): Profile {
        kept[account] = of(account).map { if (it.id == id) it.copy(name = name.trim()) else it }
        return of(account).first { it.id == id }
    }

    private fun isTaken(account: SignedInServer, name: String, exceptId: String? = null) =
        of(account).any { it.id != exceptId && it.name.equals(name.trim(), ignoreCase = true) }

    fun of(account: SignedInServer): List<Profile> =
        kept.getOrPut(account) { listOf(Profile(current = true, id = MAYA, name = "Maya")) }

    fun selected(account: SignedInServer): String = of(account).first { it.current }.id

    override suspend fun profiles(of: SignedInServer): Answered<List<Profile>> {
        asked += "list"
        return list(of) ?: Answered.Ok(of(of))
    }

    override suspend fun select(on: SignedInServer, profileId: String): Answered<Unit> {
        asked += "select $profileId"
        selection(on, profileId)?.let { return it }
        if (of(on).none { it.id == profileId }) return Answered.Refused("invalid-request", "update-app")
        make(on, profileId)
        return Answered.Ok(Unit)
    }

    override suspend fun add(to: SignedInServer, name: String): Answered<Profile> {
        asked += "add $name"
        adding(to, name)?.let { return it }
        if (isTaken(to, name)) return NAME_TAKEN
        return Answered.Ok(makeNew(to, name))
    }

    override suspend fun rename(on: SignedInServer, profileId: String, name: String): Answered<Profile> {
        asked += "rename $profileId $name"
        renaming(on, name)?.let { return it }
        if (isTaken(on, name, exceptId = profileId)) return NAME_TAKEN
        return Answered.Ok(makeRenamed(on, profileId, name))
    }

    override suspend fun me(of: SignedInServer): Answered<Me> =
        naming(of) ?: Answered.Ok(Me(accountName = names[of], isOperator = false))
}
