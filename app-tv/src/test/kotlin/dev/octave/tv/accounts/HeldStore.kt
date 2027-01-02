package dev.octave.tv.accounts

import kotlinx.coroutines.CompletableDeferred

// One account's profiles, whose next save can be held.
internal class HeldStore : RememberedProfilesStore {
    var saved: RememberedAccount? = null
        private set
    var saving = CompletableDeferred<Unit>()
        private set
    val forgotten = CompletableDeferred<Unit>()
    private var held: CompletableDeferred<Unit>? = null

    fun holdTheNextSave(): CompletableDeferred<Unit> {
        saving = CompletableDeferred()
        return CompletableDeferred<Unit>().also { held = it }
    }

    override suspend fun save(fingerprint: String, account: RememberedAccount) {
        val hold = held
        held = null
        saving.complete(Unit)
        hold?.await()
        saved = account
    }

    override suspend fun readAll() = emptyMap<String, RememberedAccount>()

    override suspend fun forget(fingerprint: String) {
        saved = null
        forgotten.complete(Unit)
    }

    override suspend fun keepOnly(fingerprints: Set<String>) = Unit
}
