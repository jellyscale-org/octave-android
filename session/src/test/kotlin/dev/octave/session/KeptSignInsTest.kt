package dev.octave.session

import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.Dns
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.net.InetAddress
import java.util.concurrent.TimeUnit
import javax.crypto.SecretKey
import kotlin.concurrent.thread

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class KeptSignInsTest : SignInFixture() {
    private val server = MockWebServer()

    @Before
    fun start() = server.start(InetAddress.getByName("127.0.0.1"), 0)

    @After
    fun stop() = server.close()

    @Test
    fun aSignInOutlastsTheAppAndStillSignsItsRequests() {
        val signIns = SignIns.opened(store)
        signIns.add(serverAddress(), SECRET, Dns.SYSTEM)
        server.enqueue(MockResponse.Builder().body("{}").build())

        val restored = SignIns.opened(openStore()).signedIn.value.single()
        restored.get("/api/v1/films")

        assertEquals("Bearer $SECRET", server.takeRequest().headers["Authorization"])
        assertTrue(ApprovalSignIn("Test TV", signIns).keepsSignIn)
        assertFalse(ApprovalSignIn("Test TV", SignIns()).keepsSignIn)
    }

    @Test
    fun signingOutForgetsOnlyThatSignInAfterARestart() {
        val signIns = SignIns.opened(store)
        val first = signIns.add(serverAddress(), "first-credential", Dns.SYSTEM)
        signIns.add(serverAddress(), "second-credential", Dns.SYSTEM)
        server.enqueue(MockResponse.Builder().code(204).build())

        first.signOut()

        assertEquals(listOf("second-credential"), openStore().load().map { it.credential })
    }

    @Test
    fun theLastSignOutLeavesNothingKept() {
        val signIns = SignIns.opened(store)
        val only = signIns.add(serverAddress(), SECRET, Dns.SYSTEM)
        server.close()

        only.signOut()

        assertFalse(file.exists())
        assertTrue(keys.held.isEmpty())
        assertTrue(SignIns.opened(openStore()).signedIn.value.isEmpty())
    }

    // The store is sealed under one key, which every save replaces: forgetting one sign-in re-seals the rest under a
    // new key and deletes the one that sealed the sign-in given up.
    @Test
    fun forgettingOneSignInDeletesTheKeystoreKeyThatSealedIt() {
        val signIns = SignIns.opened(store)
        val first = signIns.add(serverAddress(), "first-credential", Dns.SYSTEM)
        signIns.add(serverAddress(), "second-credential", Dns.SYSTEM)
        server.enqueue(MockResponse.Builder().code(204).build())
        val sealingKey = keys.held.keys.single()

        assertEquals(Answered.Ok(SignOut.Ended), runBlocking { first.signOutOnceTheServerSaysSo() })

        assertEquals(1, keys.held.size)
        assertFalse(sealingKey in keys.held.keys)
        assertEquals(listOf("second-credential"), openStore().load().map { it.credential })
    }

    @Test
    fun aViewersSignOutTheServerDidNotHearKeepsTheSignIn() {
        val signIns = SignIns.opened(store)
        signIns.add(serverAddress(), SECRET, Dns.SYSTEM)
        server.close()

        assertEquals(Answered.NoAnswer, runBlocking { signIns.signedIn.value.single().signOutOnceTheServerSaysSo() })

        assertEquals(listOf(SECRET), openStore().load().map { it.credential })
    }

    @Test
    fun aSignOutWhoseRestCannotBeKeptLeavesNoSignInReadable() {
        val signIns = SignIns.opened(store)
        val first = signIns.add(serverAddress(), "first-credential", Dns.SYSTEM)
        signIns.add(serverAddress(), "second-credential", Dns.SYSTEM)
        val old = file.readBytes()
        server.close()
        syncFails = true

        first.signOut()

        // A power cut may bring back the file from before the sign-out, without its key.
        file.writeBytes(old)
        assertTrue(openStore().load().isEmpty())
        assertEquals(1, signIns.signedIn.value.size)
    }

    @Test
    fun aSignInTheStoreCannotKeepLastsUntilTheAppEnds() {
        val signIns = SignIns.opened(store)
        keys.createFails = true

        signIns.add(serverAddress(), SECRET, Dns.SYSTEM)

        assertEquals(1, signIns.signedIn.value.size)
        assertTrue(SignIns.opened(openStore()).signedIn.value.isEmpty())
    }

    @Test
    fun aSignInIsGoneFromDiskBeforeTheServerHearsOfTheSignOut() {
        val signIns = SignIns.opened(store)
        val only = signIns.add(serverAddress(), SECRET, Dns.SYSTEM)
        var keptWhileAsked: List<SignIn>? = null
        var heldWhileAsked: Int? = null
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                keptWhileAsked = openStore().load()
                heldWhileAsked = signIns.signedIn.value.size
                return MockResponse.Builder().code(204).build()
            }
        }

        assertEquals(Answered.Ok(Unit), only.signOut())

        assertEquals("Bearer $SECRET", server.takeRequest().headers["Authorization"])
        assertEquals(emptyList<SignIn>(), keptWhileAsked)
        assertEquals(0, heldWhileAsked)
        assertEquals(Answered.Failed, only.signOut())
        assertEquals(1, server.requestCount)
    }

    @Test
    fun aSignInAddedWhileASignOutWipesTheRestWaitsAndIsKept() {
        lateinit var signIns: SignIns
        var adding: Thread? = null
        var heldDuringWipe = -1
        val watched = object : SealingKeys by keys {
            override fun create(name: String): SecretKey {
                if (name == "signing-out" && adding == null) {
                    syncFails = false
                    adding = thread { signIns.add(serverAddress(), "third-credential", Dns.SYSTEM) }.also(::waitUntilBlocked)
                    heldDuringWipe = signIns.signedIn.value.size
                }
                return keys.create(name)
            }
        }
        signIns = SignIns.opened(SignInStore(context, watched) { if (syncFails) throw IOException("not synced") })
        val first = signIns.add(serverAddress(), "first-credential", Dns.SYSTEM)
        signIns.add(serverAddress(), "second-credential", Dns.SYSTEM)
        server.close()
        // The rest cannot be saved, so the sign-out wipes everything kept.
        syncFails = true

        first.signOut()
        adding?.join()

        assertEquals(1, heldDuringWipe)
        assertEquals(listOf("second-credential", "third-credential"), openStore().load().map { it.credential })
    }

    private fun waitUntilBlocked(other: Thread) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (other.state != Thread.State.BLOCKED && other.isAlive) {
            check(System.nanoTime() < deadline) { "the other thread never waited" }
            Thread.yield()
        }
    }

    private fun serverAddress(): ServerAddress = address(server.url("/").toString())
}
