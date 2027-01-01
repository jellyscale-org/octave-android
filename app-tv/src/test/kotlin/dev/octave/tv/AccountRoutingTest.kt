package dev.octave.tv

import dev.octave.catalog.Catalog
import dev.octave.catalog.ServerAnswer
import dev.octave.contract.DeviceStatement
import dev.octave.session.ParsedAddress
import dev.octave.session.ServerAddress
import dev.octave.session.SignedInServer
import dev.octave.session.SignIns
import dev.octave.tv.accounts.MAYA
import dev.octave.tv.library.CatalogLibrary
import dev.octave.tv.library.KeptPictures
import dev.octave.tv.library.ServerPictures
import dev.octave.tv.library.SignedInCall
import dev.octave.tv.library.readyValue
import dev.octave.tv.player.PlaySource
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.player.ServerPlaying
import dev.octave.tv.player.ServerViewing
import java.net.InetAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockWebServer
import okhttp3.Dns
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

private const val WAIT_SECONDS = 10L
private const val TITLE_ID = "5eb97db7-0e14-4f7e-a883-38f7173f875f"
private const val SIGN_OUT = "/api/v1/sign-out"

// A poster's path, in the only shape a picture's path takes.
private const val POSTER = "/api/stream/v1/pictures/5eb97db7-0e14-4f7e-a883-38f7173f875f/q8bVb0d2mJx4Lk1nT7pZcA3sR9yE6uWf0hG2jK5oN1M"

// Two sign-ins to two servers on this computer, and the app's own callers: the titles' requests, a picture, and a
// viewing's Play, reports and stop. Each goes to the account in use and to that account's server alone, with its
// credential and no other.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AccountRoutingTest {
    private val olderServer = PlaybackJellyscale()
    private val newerServer = PlaybackJellyscale()
    private val older = MockWebServer().apply { dispatcher = olderServer }
    private val newer = MockWebServer().apply { dispatcher = newerServer }
    private val signIns = SignIns()
    private lateinit var olderSignIn: SignedInServer
    private lateinit var newerSignIn: SignedInServer

    @Before
    fun start() {
        older.start(InetAddress.getByName("127.0.0.1"), 0)
        newer.start(InetAddress.getByName("127.0.0.1"), 0)
        olderSignIn = signIns.add(addressOf(older), "older-credential", Dns.SYSTEM, 1_796_288_400_000L)
        newerSignIn = signIns.add(addressOf(newer), "newer-credential", Dns.SYSTEM, 1_796_806_800_000L)
    }

    @After
    fun stop() {
        older.close()
        newer.close()
    }

    // The library's requests carry the account in use, to its server, and reach no other server.
    @Test
    fun theTitlesRequestsCarryTheAccountInUseToItsOwnServer() {
        val calls = SignedInCall(signIns)

        signIns.choose(olderSignIn)
        assertEquals(200, (calls.get("/api/v1/films", emptyMap()) as ServerAnswer.Answer).status)
        assertEquals(listOf("Bearer older-credential"), olderServer.requests.map { it.authorization })
        assertTrue(newerServer.requests.isEmpty())

        signIns.choose(newerSignIn)
        assertEquals(200, (calls.get("/api/v1/films", emptyMap()) as ServerAnswer.Answer).status)
        assertEquals(listOf("Bearer newer-credential"), newerServer.requests.map { it.authorization })
        assertEquals(1, olderServer.requests.size)
    }

    // Continue watching is the account in use's own: each account's list comes from its server, with its credential,
    // and holds nothing of the other's.
    @Test
    fun continueWatchingIsTheAccountInUsesOwn() {
        olderServer.continueWatching = null
        val library = CatalogLibrary(Catalog(SignedInCall(signIns)))

        signIns.choose(olderSignIn)
        assertEquals(TITLE_ID, library.continueWatching().readyValue()?.first()?.id)
        signIns.choose(newerSignIn)
        assertEquals(emptyList<SampleCard>(), library.continueWatching().readyValue())

        val askedOlder = olderServer.requests.filter { it.path == CONTINUE_WATCHING }.map { it.authorization }
        val askedNewer = newerServer.requests.filter { it.path == CONTINUE_WATCHING }.map { it.authorization }
        assertEquals(listOf("Bearer older-credential"), askedOlder)
        assertEquals(listOf("Bearer newer-credential"), askedNewer)
    }

    // A picture loads from the account in use's server, with no credential.
    @Test
    fun aPictureComesFromTheAccountInUsesServerWithoutTheCredential() {
        val folder = RuntimeEnvironment.getApplication().cacheDir.resolve("pictures")
        val pictures = ServerPictures(signIns, KeptPictures(signIns, folder))
        signIns.choose(olderSignIn)

        runBlocking { pictures.fetch(POSTER) }

        awaitUntil("the picture") { olderServer.requests.any { it.path == POSTER } }
        assertEquals(listOf<String?>(null), olderServer.requests.filter { it.path == POSTER }.map { it.authorization })
        assertTrue(newerServer.requests.isEmpty())
    }

    // A viewing's Play, its reports and the stop queued as it leaves go to the account it started under, even once
    // another account is in use: its credential, its server, and no other server asked.
    @Test
    fun aViewingsPlayAndItsStopGoToTheAccountItStartedUnder() {
        signIns.choose(olderSignIn)
        val viewing = viewing()
        viewing.start()
        // Play has been answered and taken up once the reporting thread has nothing of it left to do.
        awaitReportsFinish()
        assertEquals("Bearer older-credential", olderServer.plays.single().authorization)

        signIns.choose(newerSignIn)
        viewing.stop(2_000)
        awaitReportsFinish()

        // Play answered, so the stop reported where the viewer was before it ended the playback.
        assertTrue(olderServer.reports.isNotEmpty())
        assertTrue(olderServer.ends.isNotEmpty())
        assertEquals(setOf("Bearer older-credential"), olderServer.requests.map { it.authorization }.toSet())
        assertTrue(newerServer.requests.isEmpty())
    }

    // A viewing asks for the languages of the profile it started under, whichever account is in use by the time it
    // reads them, and never sends another's.
    @Test
    fun aViewingAsksForTheLanguagesOfTheAccountItStartedUnder() {
        olderServer.languages[MAYA] = """{"audioMode":"preferred","preferredAudioLanguage":"fra","subtitleMode":"off"}"""
        newerServer.languages[MAYA] = """{"audioMode":"preferred","preferredAudioLanguage":"deu","subtitleMode":"off"}"""
        signIns.choose(olderSignIn)
        val older = viewing()
        signIns.choose(newerSignIn)
        older.start()
        awaitReportsFinish()

        assertEquals("fra", olderServer.plays.single().audioLanguage)
        assertEquals("Bearer older-credential", olderServer.languageAsks.single().authorization)
        assertTrue(newerServer.requests.isEmpty())

        viewing().start()
        awaitReportsFinish()
        assertEquals("deu", newerServer.plays.single().audioLanguage)
    }

    // A viewing whose sign-in is given up before its stop runs sends nothing more, to any server.
    @Test
    fun aViewingWhoseSignInIsGoneSendsNothingMore() {
        signIns.choose(olderSignIn)
        val viewing = viewing()
        viewing.start()
        // The title is asked beside Play on a thread of its own: both have arrived before what is sent after is counted.
        awaitUntil("Play and the title") {
            olderServer.plays.isNotEmpty() && olderServer.requests.any { it.path.startsWith("/api/v1/titles/") }
        }

        olderSignIn.signOut()
        awaitUntil("the sign-out") { olderServer.signOuts.isNotEmpty() }
        val asked = olderServer.requests.size

        viewing.stop(1_000)
        awaitReportsFinish()

        assertEquals(asked, olderServer.requests.size)
        assertTrue(olderServer.ends.isEmpty())
        assertTrue(newerServer.requests.isEmpty())
    }

    private fun viewing() = ServerViewing(PlaySource.Server(TITLE_ID, signIns), null) {
        DeviceStatement(delivery = listOf("file"))
    }

    private fun addressOf(server: MockWebServer): ServerAddress =
        (ServerAddress.parse("http://127.0.0.1:${server.port}/") as ParsedAddress.NeedsWarning).address

    // The reporting thread's own work: every call queued before now has run once a call added now has.
    private fun awaitReportsFinish() {
        val finished = CountDownLatch(1)
        ServerPlaying.reports.execute { finished.countDown() }
        assertTrue("the reports thread did not finish", finished.await(WAIT_SECONDS, TimeUnit.SECONDS))
    }

    private fun awaitUntil(what: String, condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT_SECONDS)
        while (!condition()) {
            check(System.nanoTime() < deadline) { "waited too long for $what" }
            Thread.sleep(1)
        }
    }
}
