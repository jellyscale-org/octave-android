package dev.octave.session

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.security.InvalidKeyException
import java.security.KeyStoreException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SignInSaveTest : SignInFixture() {
    @Test
    fun signingInWorksWhenTheOldKeyStoppedWorking() {
        store.save(signIn("https://films.example.com"))
        keys.findFails = true

        store.save(signIn("https://films.example.com", "another-made-up-credential"))

        keys.findFails = false
        assertEquals("another-made-up-credential", restart()?.credential)
    }

    @Test
    fun aKeystoreThatCannotMakeAKeyLeavesTheSignInThatWasThere() {
        store.save(signIn("https://films.example.com"))
        keys.createFails = true

        assertThrows(KeyStoreException::class.java) { store.save(signIn("https://other.example.com", "new")) }

        assertEquals(SECRET, restart()?.credential)
    }

    @Test
    fun aSealThatFailsLeavesTheSignInThatWasThere() {
        store.save(signIn("https://films.example.com"))
        keys.createsUnusable = true

        assertThrows(InvalidKeyException::class.java) { store.save(signIn("https://other.example.com", "new")) }

        assertEquals(SECRET, restart()?.credential)
    }

    @Test
    fun aWriteThatFailsLeavesTheSignInThatWasThere() {
        store.save(signIn("https://films.example.com"))
        unfinished.mkdirs()

        assertThrows(IOException::class.java) { store.save(signIn("https://other.example.com", "new")) }

        assertEquals(SECRET, restart()?.credential)
    }

    @Test
    fun aSaveThatCannotBePutInPlaceSaysSoAndKeepsTheSignInThatWasThere() {
        store.save(signIn("https://films.example.com"))
        // The half-written file can still be written to, but nothing can be renamed.
        unfinished.writeText("left behind")
        assertTrue(context.noBackupFilesDir.setWritable(false))

        try {
            assertThrows(IOException::class.java) { store.save(signIn("https://other.example.com", "new")) }
        } finally {
            context.noBackupFilesDir.setWritable(true)
        }

        assertEquals(SECRET, restart()?.credential)
    }

    @Test
    fun aSaveCutShortLeavesTheSignInThatWasThere() {
        store.save(signIn("https://films.example.com"))
        unfinished.writeBytes(file.readBytes().copyOf(7))

        assertEquals(SECRET, restart()?.credential)
        store.save(signIn("https://films.example.com", "another-made-up-credential"))
        assertEquals("another-made-up-credential", restart()?.credential)
    }

    @Test
    fun aReplacedSignInCannotBeBroughtBack() {
        store.save(signIn("https://films.example.com"))
        val old = file.readBytes()
        store.save(signIn("https://films.example.com", "another-made-up-credential"))

        file.writeBytes(old)

        assertNull(restart())
    }

    @Test
    fun aSignInWhoseOldKeyStaysIsNotReportedAsKeptUntilATryRemovesIt() {
        store.save(signIn("https://films.example.com"))
        val old = file.readBytes()
        keys.deleteFails = true

        assertThrows(KeyStoreException::class.java) { store.save(signIn("https://films.example.com", "new")) }
        assertEquals("new", restart()?.credential)

        keys.deleteFails = false
        store.save(signIn("https://films.example.com", "new"))
        assertEquals(1, keys.held.size)
        file.writeBytes(old)
        assertNull(restart())
    }

    @Test
    fun aSaveWhoseKeysCannotBeListedIsNotReportedAsKept() {
        store.save(signIn("https://films.example.com"))
        keys.listsNothing = true

        assertThrows(IOException::class.java) { store.save(signIn("https://films.example.com", "new")) }
        assertEquals(2, keys.held.size)

        keys.listsNothing = false
        store.save(signIn("https://films.example.com", "new"))
        assertEquals(1, keys.held.size)
    }

    @Test
    fun aChangedKeyNameAndAFailedSaveDoNotDestroyTheSignIn() {
        store.save(signIn("https://films.example.com"))
        val good = file.readBytes()
        file.writeBytes(good.changedAt(0))
        unfinished.mkdirs()

        assertThrows(IOException::class.java) { store.save(signIn("https://other.example.com", "new")) }

        file.writeBytes(good)
        assertEquals(SECRET, restart()?.credential)
    }

    @Test
    fun aSaveThatMayNotBeOnDiskSaysSoAndKeepsBothKeys() {
        store.save(signIn("https://films.example.com"))
        val old = file.readBytes()
        syncFails = true

        assertThrows(IOException::class.java) { store.save(signIn("https://films.example.com", "new")) }

        // A power cut now may bring back either file.
        assertEquals("new", restart()?.credential)
        file.writeBytes(old)
        assertEquals(SECRET, restart()?.credential)
    }
}
