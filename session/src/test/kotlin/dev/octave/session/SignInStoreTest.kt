package dev.octave.session

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.Executors

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SignInStoreTest : SignInFixture() {
    @Test
    fun nothingKeptIsSignedOut() {
        assertTrue(store.load().isEmpty())
        assertTrue(SignInStore(context).load().isEmpty())
    }

    @Test
    fun severalSignInsSurviveARestartInTheirOrderWithTheirDays() {
        val first = signIn("https://first.example.com", "first-credential", SIGNED_IN_ON)
        val second = signIn("http://192.168.1.20:8096", "second-credential", SIGNED_IN_ON + 6 * 24 * 60 * 60 * 1000)
        store.save(listOf(first, second))

        val restored = openStore().load()

        assertEquals(listOf("first.example.com", "192.168.1.20"), restored.map { it.server.url.host })
        assertEquals(listOf("first-credential", "second-credential"), restored.map { it.credential })
        assertEquals(listOf(first.signedInOnMillis, second.signedInOnMillis), restored.map { it.signedInOnMillis })
    }

    @Test
    fun aSignInSurvivesARestartWithItsServer() {
        store.save(signIn("https://films.example.com:8443/media/"))

        val restored = restart()

        assertEquals("https://films.example.com:8443/media/", restored?.server?.url.toString())
        assertEquals(SECRET, restored?.credential)
    }

    @Test
    fun aHomeServerOnPlainHttpStaysSignedIn() {
        store.save(signIn("http://192.168.1.20:8096"))

        assertEquals("http://192.168.1.20:8096/", restart()?.server?.url.toString())
    }

    @Test
    fun theStoredBytesShowNeitherTheCredentialNorTheServer() {
        store.save(signIn("https://films.example.com"))

        val stored = file.readBytes().toString(Charsets.ISO_8859_1)

        assertFalse(SECRET in stored)
        assertFalse("example" in stored)
    }

    @Test
    fun aSignInNeverPrintsItsSecretOrItsServer() {
        val printed = signIn("https://films.example.com").toString()

        assertFalse(SECRET in printed)
        assertFalse("example" in printed)
    }

    @Test
    fun aNewSignInReplacesTheOneBefore() {
        store.save(signIn("https://first.example.com"))
        store.save(signIn("https://second.example.com", "another-made-up-credential"))

        val restored = restart()

        assertEquals("second.example.com", restored?.server?.url?.host)
        assertEquals("another-made-up-credential", restored?.credential)
    }

    @Test
    fun damagedBytesAreSignedOut() {
        store.save(signIn("https://films.example.com"))
        val good = file.readBytes()
        val damaged = listOf(
            byteArrayOf(),
            good.copyOf(5),
            good.copyOf(good.size - 1),
            good.changedAt(0),
            good.changedAt(1),
            good.changedAt(36),
            good.changedAt(37),
            good.changedAt(good.size - 1),
            "not a sign-in".toByteArray(),
        )

        damaged.forEach { bytes ->
            file.writeBytes(bytes)
            assertNull(restart())
        }
    }

    @Test
    fun aRestoredFileWithoutItsKeyIsSignedOutAndSigningInWorksAgain() {
        store.save(signIn("https://films.example.com"))

        val name = keys.held.keys.single()
        keys.create(name)
        assertNull(restart())
        keys.held.clear()
        assertNull(restart())

        store.save(signIn("https://films.example.com"))
        assertNotNull(restart())
    }

    @Test
    fun aKeystoreThatFailsForAWhileCostsNoSignIn() {
        store.save(signIn("https://films.example.com"))
        val kept = file.readBytes()

        keys.findFails = true
        assertTrue(store.load().isEmpty())
        assertArrayEquals(kept, file.readBytes())

        keys.findFails = false
        assertEquals(SECRET, store.load().single().credential)
    }

    @Test
    fun aDeviceWithNoWorkingKeystoreIsSignedOutWithoutCrashing() {
        store.save(signIn("https://films.example.com"))

        // There is no Android Keystore here, so the app's own store meets one that fails.
        assertTrue(SignInStore(context).load().isEmpty())
    }

    @Test
    fun storesUsedFromManyThreadsAlwaysReadAWholeSignIn() {
        val threads = Executors.newFixedThreadPool(8)
        val results = (0 until 200).map { turn ->
            threads.submit {
                val own = openStore()
                own.save(signIn("https://server$turn.example.com", "credential-$turn"))
                val read = own.load().single()
                assertEquals("credential-" + read.server.url.host.removePrefix("server").substringBefore('.'), read.credential)
            }
        }

        results.forEach { it.get() }
        threads.shutdown()
    }
}
