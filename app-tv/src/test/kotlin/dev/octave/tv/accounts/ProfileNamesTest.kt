package dev.octave.tv.accounts

import dev.octave.contract.Profile
import dev.octave.session.Answered
import dev.octave.session.ParsedAddress
import dev.octave.session.ServerAddress
import dev.octave.session.SignIns
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import okhttp3.Dns
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Adding a profile and renaming one, through everything a server may answer, on an account with Maya, in use, and Sam.
class ProfileNamesTest {
    private val signIns = SignIns()
    private val account = signIns.add(
        // Nothing answers at it, so a sign-out sent there fails on this computer.
        (ServerAddress.parse("http://127.0.0.1:1") as ParsedAddress.NeedsWarning).address,
        "credential",
        Dns.SYSTEM,
        1,
    )
    private val server = ScriptedProfiles().apply { has(account, MAYA to "Maya", SAM to "Sam") }
    private val profiles = TvProfiles(signIns, server)
    private val adding = NewProfile(profiles, account)

    private val names get() = (profiles.profilesOf(account) as AccountProfiles.Ready).profiles.map { it.name }
    private val sent get() = server.asked.filter { it.startsWith("add") || it.startsWith("rename") }

    private suspend fun openMaya() {
        profiles.refreshAll()
        assertTrue(profiles.open(AccountProfile(account, server.of(account).first())))
    }

    private fun Named.name() = (this as Named.As).profile.profile.name

    private fun refused(why: NameRefusal) = Named.Refused(why)

    @Test
    fun aProfileAddedShowsByTheNameTheServerKeptAndIsNotInUse() = runBlocking {
        openMaya()

        assertEquals("Leo", adding.add(" Leo ").name())

        assertEquals(listOf("Maya", "Sam", "Leo"), names)
        assertEquals(MAYA, profiles.inUse?.profile?.id)
    }

    @Test
    fun aNameThatIsBlankIsNotSent() = runBlocking {
        openMaya()

        assertEquals(refused(NameRefusal.Empty), adding.add("  "))
        assertEquals(refused(NameRefusal.Empty), profiles.rename(profiles.inUse!!, ""))

        assertEquals(emptyList<String>(), sent)
    }

    @Test
    fun eachRefusalOfANewProfileIsToldApart() = runBlocking {
        fun answering(reason: String) {
            server.adding = { _, _ -> Answered.Refused(reason, "reload") }
        }

        assertEquals(refused(NameRefusal.Taken), adding.add("sam"))
        answering("too-many-people")
        assertEquals(refused(NameRefusal.TooMany), adding.add("Leo"))
        answering("name-not-valid")
        assertEquals(refused(NameRefusal.Empty), adding.add("\u200B"))
        answering("a-reason-from-later")
        assertEquals(refused(NameRefusal.Other), adding.add("Leo"))
    }

    // The server added it, but its answer was lost: it is found out by asking, not added again.
    @Test
    fun aProfileAddedWhoseAnswerIsLostIsFoundOut() = runBlocking {
        server.adding = { to, name -> server.makeNew(to, name); Answered.NoAnswer }

        assertEquals("Leo", adding.add("Leo").name())
    }

    // Nor does the next press say that the viewer's own new profile has taken the name.
    @Test
    fun pressingAgainAfterALostAnswerAddsNoSecondOne() = runBlocking {
        server.adding = { to, name ->
            server.makeNew(to, name)
            server.list = { Answered.NoAnswer }
            Answered.NoAnswer
        }
        assertEquals(refused(NameRefusal.Other), adding.add("Leo"))
        server.list = { null }
        server.adding = { _, _ -> null }

        assertEquals("Leo", adding.add("Leo").name())

        assertEquals(listOf("add Leo"), sent)
        assertEquals(listOf("Maya", "Sam", "Leo"), names)
    }

    // The server may still be adding the first one as the second is asked for.
    @Test
    fun aNameTakenByTheProfileJustAddedIsNotARefusal() = runBlocking {
        server.adding = { _, _ -> Answered.NoAnswer }
        assertEquals(refused(NameRefusal.Other), adding.add("Leo"))
        server.adding = { to, name -> server.makeNew(to, name); NAME_TAKEN }

        assertEquals("Leo", adding.add("Leo").name())
    }

    @Test
    fun aProfileRenamedShowsItsNewNameWhereItIsInUseToo() = runBlocking {
        openMaya()

        assertEquals("May", profiles.rename(profiles.inUse!!, " May ").name())

        assertEquals(listOf("May", "Sam"), names)
        assertEquals("May", profiles.railProfile()?.name)
    }

    @Test
    fun aRenameTheServerRefusesChangesNothing() = runBlocking {
        openMaya()

        assertEquals(refused(NameRefusal.Taken), profiles.rename(profiles.inUse!!, "Sam"))
        server.renaming = { _, _ -> BUSY }
        assertEquals(refused(NameRefusal.Other), profiles.rename(profiles.inUse!!, "May"))

        assertEquals(listOf("Maya", "Sam"), names)
        assertEquals("Maya", profiles.railProfile()?.name)
    }

    @Test
    fun aRenameWhoseAnswerIsLostIsFoundOut() = runBlocking {
        openMaya()
        server.renaming = { on, name -> server.makeRenamed(on, MAYA, name); Answered.NoAnswer }

        assertEquals("May", profiles.rename(profiles.inUse!!, "May").name())

        assertEquals("May", profiles.railProfile()?.name)
    }

    // Who's watching? asks for the list as it opens, and may hear it only after a profile was added.
    @Test
    fun aListAskedForBeforeAProfileWasAddedDoesNotTakeItAway() = runBlocking {
        val answer = CompletableDeferred<Unit>()
        val before: List<Profile> = server.of(account)
        server.list = { server.list = { null }; answer.await(); Answered.Ok(before) }
        val late = async { profiles.refreshAll() }
        while (server.asked.isEmpty()) yield()

        adding.add("Leo")
        answer.complete(Unit)
        late.await()

        assertEquals(listOf("Maya", "Sam", "Leo"), names)
    }

    // The list may have come before the rename and still be waiting for the account's name.
    @Test
    fun aRenameWhileAListWaitsForTheAccountsNameStays() = runBlocking {
        openMaya()
        val nameHeard = CompletableDeferred<Unit>()
        server.naming = { nameHeard.await(); null }
        server.asked.clear()
        val late = async { profiles.refreshAll() }
        while (server.asked.isEmpty()) yield()
        repeat(5) { yield() }

        profiles.rename(profiles.inUse!!, "May")
        nameHeard.complete(Unit)
        late.await()

        assertEquals(listOf("May", "Sam"), names)
        assertEquals("May", profiles.railProfile()?.name)
    }

    @Test
    fun aRenameWhileAListIsSavedStaysAndIsSaved() = runBlocking {
        val store = HeldStore()
        val kept = TvProfiles(signIns, server, store)
        kept.refreshAll()
        assertTrue(kept.open(AccountProfile(account, server.of(account).first())))
        val held = store.holdTheNextSave()
        val late = async { kept.refreshAll() }
        store.saving.await()

        val renaming = async { kept.rename(kept.inUse!!, "May") }
        while (kept.railProfile()?.name != "May") yield()
        repeat(5) { yield() }
        held.complete(Unit)
        late.await()
        renaming.await()

        assertEquals("May", kept.railProfile()?.name)
        assertEquals(listOf("May", "Sam"), store.saved?.profiles?.map { it.name })
    }

    @Test
    fun aSignInFoundEndedAsAProfileIsAddedIsGivenUp() = runBlocking {
        server.adding = { _, _ -> SESSION_ENDED }

        adding.add("Leo")

        assertEquals(emptyList<Any>(), profiles.stillHeld(listOf(account)))
        assertEquals(listOf("http://127.0.0.1:1"), profiles.signedOutOf)
    }
}

// One account's profiles, whose next save can be held.
private class HeldStore : RememberedProfilesStore {
    var saved: RememberedAccount? = null
        private set
    var saving = CompletableDeferred<Unit>()
        private set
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

    override suspend fun forget(fingerprint: String) = Unit

    override suspend fun keepOnly(fingerprints: Set<String>) = Unit
}
