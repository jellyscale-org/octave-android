package dev.octave.tv

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.octave.catalog.ServerAnswer
import dev.octave.session.ParsedAddress
import dev.octave.session.ServerAddress
import dev.octave.session.SignInState
import dev.octave.tv.library.ContractExamples
import dev.octave.tv.library.Loaded
import dev.octave.tv.pictures.Fetched
import dev.octave.tv.player.KIND_FILM
import dev.octave.tv.player.PlayAsk
import dev.octave.tv.player.PlaySource
import dev.octave.tv.player.request
import dev.octave.tv.signin.serverOpening
import java.io.File
import java.net.InetAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val WAIT_SECONDS = 10L

// What every build but debug opens on: sign-in by approval to the viewer's own server, then that server's titles,
// sent with the sign-in. Here the server is on this computer, approves at once, and answers the lists with the pinned
// contract's examples.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ServerOpeningTest {
    private val server = MockWebServer()
    private val jellyscale = ApprovingServer()

    @Before
    fun start() {
        server.dispatcher = jellyscale
        server.start(InetAddress.getByName("127.0.0.1"), 0)
    }

    @After
    fun stop() = server.close()

    @Test
    fun signingInShowsTheServersTitlesAndOctaveOpenedAgainIsSignedIn() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val first = serverOpening(context)
        assertTrue(checkNotNull(first.signIns).signedIn.value.isEmpty())

        val address = listeningAddress()
        val signIn = checkNotNull(first.signIn)
        withTimeout(TimeUnit.SECONDS.toMillis(WAIT_SECONDS)) {
            signIn.signIn(address).first { it == SignInState.SignedIn }
        }

        val films = first.library.films() as Loaded.Ready
        assertEquals(listOf("The Quiet Coast"), films.value.map { it.title })
        assertEquals(listOf("Bearer the-credential"), jellyscale.listsAskedWith.distinct())
        // A start after it opens on Choose an account, the sign-in still held.
        assertEquals(1, checkNotNull(serverOpening(context).signIns).signedIn.value.size)
    }

    // Every build but debug shows the signed-in server's posters, and never sends the credential with one.
    @Test
    fun aPosterComesFromTheSignedInServerWithoutTheCredential() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val opening = serverOpening(context)
        val address = listeningAddress()
        withTimeout(TimeUnit.SECONDS.toMillis(WAIT_SECONDS)) {
            checkNotNull(opening.signIn).signIn(address).first { it == SignInState.SignedIn }
        }

        val fetched = opening.library.pictures(context.assets).fetch(POSTER)

        assertEquals(POSTER_BYTES, (fetched as Fetched.Bytes).bytes.decodeToString())
        assertEquals(listOf(""), jellyscale.postersAskedWith)
    }

    // Every build but debug plays the signed-in server's own film: Play, Resume and Start over all ask the server,
    // which keeps the viewer's place. The release opening is this default.
    @Test
    fun aServersTitlePlaysFromTheServerOpening() = runBlocking {
        val opening = serverOpening(ApplicationProvider.getApplicationContext())
        val asks = listOf(
            PlayAsk("The Quiet Coast", "film-id", KIND_FILM),
            PlayAsk("The Quiet Coast", "film-id", KIND_FILM, place = 0.5f),
            PlayAsk("The Quiet Coast", "film-id", KIND_FILM, fromStart = true),
        )
        asks.forEach { ask ->
            val request = checkNotNull(ask.request(opening.library.plays)) { "$ask opens no player" }
            assertTrue(request.source is PlaySource.Server)
        }
        // Resume leaves the place to the server; Start over says where to start.
        assertNull(asks[1].request(opening.library.plays)?.positionMs)
        assertEquals(0L, asks[2].request(opening.library.plays)?.positionMs)
    }

    // The address the server listens on: its URL names "localhost", which may reach another program here first.
    private fun listeningAddress(): ServerAddress =
        (ServerAddress.parse("http://127.0.0.1:${server.port}/") as ParsedAddress.NeedsWarning).address
}

// Starts a code and approves it at once; answers everything else as the contract's examples do.
private class ApprovingServer : Dispatcher() {
    private val examples = ContractExamples(File("../spec/contract/contract.json").readText())

    val listsAskedWith = CopyOnWriteArrayList<String>()
    val postersAskedWith = CopyOnWriteArrayList<String>()

    override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.url.encodedPath
        if (path == "/api/v1/tv-sign-ins") return json(201, STARTED)
        if (path == "/api/v1/tv-sign-ins/finish") return json(201, APPROVED)
        if (path == POSTER) {
            postersAskedWith.add(request.headers["Authorization"].orEmpty())
            return MockResponse.Builder().code(200).addHeader("Content-Type", "image/webp").body(POSTER_BYTES).build()
        }
        listsAskedWith.add(request.headers["Authorization"].orEmpty())
        val query = request.url.queryParameterNames.associateWith { request.url.queryParameter(it).orEmpty() }
        val answer = examples.get(path, query) as ServerAnswer.Answer
        return json(answer.status, answer.body)
    }
}

private const val POSTER = "/api/stream/v1/pictures/5eb97db7-0e14-4f7e-a883-38f7173f875f/q8bVb0d2mJx4Lk1nT7pZcA3sR9yE6uWf0hG2jK5oN1M"
private const val POSTER_BYTES = "a poster"

private const val STARTED =
    """{"approveAt":"http://127.0.0.1/tv","code":"MPRT-VWXZ","expiresAt":"2099-01-01T00:00:00Z","pollAfter":1}"""

private const val APPROVED =
    """{"credential":"the-credential","device":{"app":"android-tv","current":true,""" +
        """"id":"5eb97db7-0e14-4f7e-a883-38f7173f875f","lastUsedAt":"2026-12-04T18:04:11Z","name":"Test TV",""" +
        """"signedInAt":"2026-12-04T18:04:11Z"}}"""

private fun json(status: Int, body: String): MockResponse =
    MockResponse.Builder().code(status).addHeader("Content-Type", "application/json").body(body).build()
