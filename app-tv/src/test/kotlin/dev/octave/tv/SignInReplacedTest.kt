package dev.octave.tv

import dev.octave.session.ApprovalSignIn
import dev.octave.session.ParsedAddress
import dev.octave.session.ServerAddress
import dev.octave.session.SignIns
import dev.octave.session.SignInState
import dev.octave.tv.signin.openSignIns
import java.net.InetAddress
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val WAIT_MS = 10_000L

// A TV holds one person. Use another server saves the new sign-in before the one it replaces ends (screen 08, B11), so
// Octave stopping in between keeps both; the next start ends the former, here and on its server.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SignInReplacedTest {
    private val former = PlaybackJellyscale()
    private val latest = PlaybackJellyscale()
    private val formerServer = MockWebServer().apply { dispatcher = former }
    private val latestServer = MockWebServer().apply { dispatcher = latest }

    @Before
    fun start() {
        formerServer.start(InetAddress.getByName("127.0.0.1"), 0)
        latestServer.start(InetAddress.getByName("127.0.0.1"), 0)
    }

    @After
    fun stop() {
        formerServer.close()
        latestServer.close()
    }

    @Test
    fun aSignInReplacedJustBeforeOctaveStoppedEndsAsOctaveOpensAgain() = runBlocking {
        // What the protected store holds after Octave stopped in the gap: one server's sign-in, then the newer one.
        // That the store keeps both across a restart is Session's own test.
        val kept = SignIns()
        signIn(kept, formerServer)
        signIn(kept, latestServer)

        val opened = openSignIns { kept }

        withTimeout(WAIT_MS) {
            opened.signedIn.first { it.size == 1 }
            while (former.signOuts.isEmpty()) delay(20)
        }
        assertEquals(addressOf(latestServer).url, opened.signedIn.value.single().server.url)
        assertEquals(listOf("Bearer credential-1"), former.signOuts.map { it.authorization })
        assertTrue(latest.signOuts.isEmpty())
    }

    private suspend fun signIn(signIns: SignIns, server: MockWebServer) {
        withTimeout(WAIT_MS) {
            ApprovalSignIn("Test TV", signIns).signIn(addressOf(server)).first { it == SignInState.SignedIn }
        }
    }

    private fun addressOf(server: MockWebServer): ServerAddress =
        (ServerAddress.parse("http://127.0.0.1:${server.port}/") as ParsedAddress.NeedsWarning).address
}
