package dev.octave.tv.accounts

import dev.octave.contract.Profile
import dev.octave.session.Answered
import dev.octave.session.ParsedAddress
import dev.octave.session.ServerAddress
import dev.octave.session.SignIns
import dev.octave.session.SignedInServer
import dev.octave.tv.player.ServerPlaying
import dev.octave.tv.settings.fingerprintOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import okhttp3.Dns
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Nothing answers at these, so a sign-out sent there fails on this computer.
private const val FIRST = "http://127.0.0.1:1"
private const val SECOND = "http://127.0.0.1:2"

private fun SignIns.hold(address: String, day: Long): SignedInServer {
    val server = (ServerAddress.parse(address) as ParsedAddress.NeedsWarning).address
    add(server, "credential-$day", Dns.SYSTEM, day)
    return signedIn.value.last()
}

// Which profile this TV is in, through everything a server may answer. Two accounts: the first has Maya, whom the
// server has this TV act as, and Sam; the second has Leo.
class TvProfilesTest {
    private val signIns = SignIns()
    private val first = signIns.hold(FIRST, day = 1)
    private val second = signIns.hold(SECOND, day = 2)
    private val server = ScriptedProfiles().apply {
        has(first, MAYA to "Maya", SAM to "Sam")
        has(second, LEO to "Leo")
    }
    private val profiles = TvProfiles(signIns, server)

    private fun shown(account: SignedInServer) = (profiles.profilesOf(account) as AccountProfiles.Ready).profiles

    private fun choice(account: SignedInServer, id: String) =
        AccountProfile(account, shown(account).first { it.id == id })

    private suspend fun openMaya() {
        profiles.refreshAll()
        assertTrue(profiles.open(choice(first, MAYA)))
    }

    @Test
    fun aProfileIsInUseOnlyOnceTheServerSaysSo() = runBlocking {
        val answer = CompletableDeferred<Unit>()
        profiles.refreshAll()
        server.selection = { _, _ -> answer.await(); null }

        val opening = async { profiles.open(choice(first, SAM)) }
        while (server.asked.none { it.startsWith("select") }) yield()
        assertNull(profiles.inUse)
        assertEquals("Sam", profiles.opening?.profile?.name)

        answer.complete(Unit)
        assertTrue(opening.await())
        assertEquals(SAM, profiles.inUse?.profile?.id)
        assertEquals(first, signIns.active.value)
        assertNull(profiles.opening)
    }

    @Test
    fun aListAskedEarlierThatArrivesLastBringsBackNoOldName() = runBlocking {
        openMaya()
        val late = CompletableDeferred<Unit>()
        val old = server.of(first)
        server.list = { late.await(); Answered.Ok(old) }
        val listsBefore = server.asked.count { it == "list" }
        val older = async { profiles.recheck() }
        while (server.asked.count { it == "list" } == listsBefore) yield()

        server.list = { null }
        server.makeRenamed(first, MAYA, "Robin")
        profiles.recheck()
        late.complete(Unit)
        older.await()

        assertEquals("Robin", profiles.inUse?.profile?.name)
        assertEquals("Robin", shown(first).first { it.id == MAYA }.name)
    }

    // Nor does the second choice clear what the viewer hasn't seen yet.
    @Test
    fun aSecondChoiceIsRefusedWhileTheFirstOpens() = runBlocking {
        val answer = CompletableDeferred<Unit>()
        profiles.refreshAll()
        server.selection = { _, id -> if (id == MAYA) answer.await(); null }
        val opening = async { profiles.open(choice(first, MAYA)) }
        while (server.asked.none { it.startsWith("select") }) yield()
        server.list = { account -> SESSION_ENDED.takeIf { account === second } }
        profiles.refresh(second)

        assertFalse(profiles.open(choice(first, SAM)))

        assertEquals(listOf("http://127.0.0.1:2"), profiles.signedOutOf)
        assertEquals(MAYA, profiles.opening?.profile?.id)
        answer.complete(Unit)
        assertTrue(opening.await())
        assertEquals(MAYA, profiles.inUse?.profile?.id)
        assertEquals(listOf("select $MAYA"), server.asked.filter { it.startsWith("select") })
    }

    // The server keeps a report only while this TV acts as the profile it was made under.
    @Test
    fun aSwitchWaitsForTheLastReportOfWhatWasPlaying() = runBlocking {
        openMaya()
        server.asked.clear()
        ServerPlaying.reports.execute {
            Thread.sleep(200)
            server.asked += "last report"
        }

        profiles.open(choice(first, SAM))

        assertEquals(listOf("last report", "select $SAM"), server.asked)
    }

    @Test
    fun aRefusedSwitchStaysInTheProfileInUse() = runBlocking {
        openMaya()
        server.selection = { _, _ -> BUSY }

        assertFalse(profiles.open(choice(first, SAM)))

        assertEquals(MAYA, profiles.inUse?.profile?.id)
        assertEquals(OpenProblem.Couldnt(first, "Sam", still = "Maya", noAnswer = false), profiles.problem)
        assertFalse(profiles.unsure)
    }

    @Test
    fun aRefusedFirstProfileLeavesNoneInUse() = runBlocking {
        profiles.refreshAll()
        server.selection = { _, _ -> BUSY }

        assertFalse(profiles.open(choice(first, SAM)))

        assertNull(profiles.inUse)
        assertEquals(OpenProblem.Couldnt(first, "Sam", still = null, noAnswer = false), profiles.problem)
    }

    // The answer was lost, but the server made the switch: it is found out by asking, not guessed.
    @Test
    fun aSwitchWhoseAnswerIsLostOpensOnceTheServerSaysItWasMade() = runBlocking {
        openMaya()
        server.selection = { account, id -> server.make(account, id); Answered.NoAnswer }

        assertTrue(profiles.open(choice(first, SAM)))

        assertEquals(SAM, profiles.inUse?.profile?.id)
        assertNull(profiles.problem)
    }

    // With no answer at all, this TV can't know which profile the server has it in until it asks again.
    @Test
    fun aSwitchNobodyAnswersIsUnsureUntilTheServerIsBack() = runBlocking {
        openMaya()
        server.selection = { account, id -> server.make(account, id); Answered.NoAnswer }
        server.list = { Answered.NoAnswer }

        assertFalse(profiles.open(choice(first, SAM)))
        assertTrue(profiles.unsure)
        assertEquals(OpenProblem.Couldnt(first, "Sam", still = "Maya", noAnswer = true), profiles.problem)

        server.list = { null }
        profiles.recheck()

        // The switch had been made, so Maya's screens go.
        assertNull(profiles.inUse)
        assertFalse(profiles.unsure)
    }

    @Test
    fun aProfileRemovedElsewhereIsSaidAndLeavesTheRow() = runBlocking {
        openMaya()
        server.remove(first, SAM)

        assertFalse(profiles.open(AccountProfile(first, Profile(current = false, id = SAM, name = "Sam"))))

        assertEquals(OpenProblem.Removed(first, "Sam"), profiles.problem)
        assertEquals(listOf(MAYA), shown(first).map { it.id })
        assertEquals(MAYA, profiles.inUse?.profile?.id)
    }

    @Test
    fun theProfileInUseRemovedElsewhereIsLeft() = runBlocking {
        openMaya()
        server.remove(first, MAYA)

        profiles.recheck()

        assertNull(profiles.inUse)
        assertEquals(OpenProblem.Removed(first, "Maya"), profiles.problem)
    }

    @Test
    fun aRecheckNobodyAnswersChangesNothing() = runBlocking {
        openMaya()
        server.list = { Answered.NoAnswer }

        profiles.recheck()

        assertEquals(MAYA, profiles.inUse?.profile?.id)
        assertEquals(listOf(MAYA, SAM), shown(first).map { it.id })
    }

    // A list asked for before a switch, and answered after it, names the profile of before.
    @Test
    fun aListAskedForBeforeASwitchDoesNotUndoIt() = runBlocking {
        openMaya()
        val answer = CompletableDeferred<Unit>()
        val before = server.of(first)
        server.list = { answer.await(); Answered.Ok(before) }
        val late = async { profiles.recheck() }
        while (server.asked.count { it == "list" } < 3) yield()

        server.list = { null }
        assertTrue(profiles.open(choice(first, SAM)))
        answer.complete(Unit)
        late.await()

        assertEquals(SAM, profiles.inUse?.profile?.id)
    }

    @Test
    fun oneSignInEndedByItsServerLeavesTheOther() = runBlocking {
        server.list = { account -> SESSION_ENDED.takeIf { account === first } }

        profiles.refreshAll()

        assertEquals(listOf(second), profiles.stillHeld(signIns.signedIn.value))
        assertEquals(listOf("http://127.0.0.1:1"), profiles.signedOutOf)
        assertEquals(listOf(LEO), shown(second).map { it.id })
        assertTrue(profiles.open(choice(second, LEO)))
        assertEquals(emptyList<String>(), profiles.signedOutOf)
    }

    // Two accounts on one server: signing out of one leaves what is said of the other.
    @Test
    fun signingOutOfOneAccountKeepsTheNoticeOfAnotherOnItsServer() = runBlocking {
        val third = signIns.hold(FIRST, day = 3)
        server.list = { account -> SESSION_ENDED.takeIf { account === first } }
        profiles.refreshAll()

        profiles.signedOut(third, notice = false)

        assertEquals(listOf("http://127.0.0.1:1"), profiles.signedOutOf)
    }

    // Each thing that was asking finds the sign-in ended on its own, some long after the viewer has read of it.
    @Test
    fun aSignInFoundEndedAgainIsNotToldOfAgain() = runBlocking {
        openMaya()
        profiles.signedOut(first, notice = true)
        profiles.clearNotices()

        profiles.signedOut(first, notice = true)

        assertEquals(emptyList<String>(), profiles.signedOutOf)
    }

    @Test
    fun aSignInEndedAsAProfileIsChosenIsGivenUp() = runBlocking {
        openMaya()
        server.selection = { _, _ -> SESSION_ENDED }

        assertFalse(profiles.open(choice(first, SAM)))

        assertNull(profiles.inUse)
        assertNull(profiles.problem)
        assertEquals(listOf("http://127.0.0.1:1"), profiles.signedOutOf)
    }

    // The message of a switch that failed says who is still watching; an account that ends takes its names with it.
    @Test
    fun aFailedSwitchNamesNoProfileOfAnAccountThatHasEnded() = runBlocking {
        server.has(second, SAM to "Sam", LEO to "Leo")
        openMaya()
        server.selection = { _, _ -> BUSY }
        profiles.open(choice(second, LEO))
        assertEquals(OpenProblem.Couldnt(second, "Leo", still = "Maya", noAnswer = false), profiles.problem)

        profiles.signedOut(first, notice = true)
        assertEquals(OpenProblem.Couldnt(second, "Leo", still = null, noAnswer = false), profiles.problem)

        profiles.signedOut(second, notice = true)
        assertNull(profiles.problem)
    }

    @Test
    fun oneAccountThatDoesNotAnswerLeavesTheOther() = runBlocking {
        server.list = { account -> Answered.NoAnswer.takeIf { account === first } }

        profiles.refreshAll()

        assertEquals(AccountProfiles.Failed(noAnswer = true), profiles.profilesOf(first))
        assertEquals(listOf(LEO), shown(second).map { it.id })
    }

    // Every account has a profile, so a server that names none has answered wrongly.
    @Test
    fun anEmptyListIsAFailure() = runBlocking {
        server.list = { Answered.Ok(emptyList()) }

        profiles.refreshAll()

        assertEquals(AccountProfiles.Failed(noAnswer = false), profiles.profilesOf(first))
    }

    @Test
    fun aProfileWithNoNameGoesByItsAccounts() = runBlocking {
        server.has(first, MAYA to "")
        server.has(second, LEO to "\u202E ")
        server.named(second, "Leo\u202E Example")

        profiles.refreshAll()

        assertEquals("http://127.0.0.1:1", profiles.nameOf(choice(first, MAYA)))
        assertEquals("Leo Example", profiles.nameOf(choice(second, LEO)))
    }

    @Test
    fun theProfileKeptInSettingsOpensWithoutAsking() = runBlocking {
        profiles.openWithoutAsking(Entering(first, Wanted.Kept(fingerprintOf(first, SAM))))

        profiles.enter()

        assertEquals(SAM, profiles.inUse?.profile?.id)
        assertEquals(SAM, server.selected(first))
        assertNull(profiles.entering)
    }

    // The profile the server has this TV in already opens with no selection sent.
    @Test
    fun aChoiceKeptBeforeProfilesOpensTheOneTheAccountIsOn() = runBlocking {
        server.make(first, SAM)
        profiles.openWithoutAsking(Entering(first, Wanted.Current))

        profiles.enter()

        assertEquals(SAM, profiles.inUse?.profile?.id)
        assertEquals(listOf("list"), server.asked)
    }

    @Test
    fun aKeptProfileRemovedSinceAsksInstead() = runBlocking {
        profiles.openWithoutAsking(Entering(first, Wanted.Kept(fingerprintOf(first, LEO))))

        profiles.enter()

        assertNull(profiles.inUse)
        assertNull(profiles.entering)
        assertEquals(OpenProblem.Removed(first, name = null), profiles.problem)
    }

    @Test
    fun theKeptProfileOpensOnceTheServerIsReached() = runBlocking {
        profiles.openWithoutAsking(Entering(first, Wanted.Kept(fingerprintOf(first, MAYA))))
        server.list = { Answered.NoAnswer }

        profiles.enter()
        assertEquals(AccountProfiles.Failed(noAnswer = true), profiles.enterFailed)
        assertNull(profiles.inUse)

        server.list = { null }
        profiles.enter()
        assertEquals(MAYA, profiles.inUse?.profile?.id)
        assertNull(profiles.enterFailed)
    }

    @Test
    fun aNewSignInWithOneProfileOpensIt() = runBlocking {
        profiles.openWithoutAsking(Entering(second, Wanted.OnlyOne))

        profiles.enter()

        assertEquals(LEO, profiles.inUse?.profile?.id)
    }

    @Test
    fun aNewSignInWithMoreAsks() = runBlocking {
        profiles.openWithoutAsking(Entering(first, Wanted.OnlyOne))

        profiles.enter()

        assertNull(profiles.inUse)
        assertNull(profiles.entering)
        assertNull(profiles.problem)
    }

    // The viewer went to Who's watching? while the server was slow to answer: the late answer opens nothing.
    @Test
    fun anAnswerThatComesOnceTheViewerAskedToChooseOpensNothing() = runBlocking {
        val answer = CompletableDeferred<Unit>()
        server.list = { answer.await(); null }
        profiles.openWithoutAsking(Entering(first, Wanted.Current))
        val entering = async { profiles.enter() }
        while (server.asked.isEmpty()) yield()

        profiles.ask()
        answer.complete(Unit)
        entering.await()

        assertNull(profiles.inUse)
    }

    @Test
    fun signingOutOfTheAccountInUseLeavesNoProfile() = runBlocking {
        openMaya()

        profiles.signedOut(first, notice = false)

        assertNull(profiles.inUse)
        assertEquals(emptyList<String>(), profiles.signedOutOf)
    }

    // Neither the list being saved as it is signed out nor the one waiting its turn stays on this TV.
    @Test
    fun anAccountSignedOutWhileItsListIsSavedIsForgotten() = runBlocking {
        val store = HeldStore()
        val kept = TvProfiles(signIns, server, store)
        val held = store.holdTheNextSave()
        val underWay = async { kept.refresh(first) }
        store.saving.await()
        val waiting = async { kept.refresh(first) }
        repeat(5) { yield() }

        kept.signedOut(first, notice = false)
        // Forgetting that waits for no save comes before this one ends.
        withContext(Dispatchers.IO) { }
        held.complete(Unit)
        underWay.await()
        waiting.await()
        store.forgotten.await()

        assertNull(store.saved)
    }
}
