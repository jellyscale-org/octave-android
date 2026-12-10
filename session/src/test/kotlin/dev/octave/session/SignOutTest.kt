package dev.octave.session

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStoreException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SignOutTest : SignInFixture() {
    @Test
    fun signingOutRemovesTheSignInAndItsKey() {
        store.save(signIn("https://films.example.com"))

        store.clear()

        assertNull(restart())
        assertFalse(file.exists())
        assertTrue(keys.held.isEmpty())
    }

    @Test
    fun savingNoSignInsSignsOut() {
        store.save(signIn("https://films.example.com"))

        store.save(emptyList())

        assertFalse(file.exists())
        assertTrue(keys.held.isEmpty())
    }

    @Test
    fun aSignOutWhoseKeyStaysSaysSoAndCanBeTriedAgain() {
        store.save(signIn("https://films.example.com"))
        val old = file.readBytes()
        keys.deleteFails = true

        assertThrows(KeyStoreException::class.java) { store.clear() }
        assertNull(restart())

        keys.deleteFails = false
        store.clear()
        assertTrue(keys.held.isEmpty())
        file.writeBytes(old)
        assertNull(restart())
    }

    @Test
    fun aSignOutWhoseKeysCannotBeListedSaysItIsNotDone() {
        store.save(signIn("https://films.example.com"))
        keys.listsNothing = true

        assertThrows(IOException::class.java) { store.clear() }

        keys.listsNothing = false
        store.clear()
        assertTrue(keys.held.isEmpty())
    }

    @Test
    fun aSignOutCutShortWhileDeletingKeysIsFinishedOnTheNextStart() {
        store.save(signIn("https://films.example.com"))
        val dies = object : SealingKeys by keys {
            override fun delete(name: String) = throw Error("the process ends here")
        }

        assertThrows(Error::class.java) { SignInStore(context, dies) {}.clear() }

        assertNull(restart())
        assertTrue(keys.held.isEmpty())
    }

    @Test
    fun aSignOutThatCannotRemoveTheFileStillLeavesNothingReadable() {
        store.save(signIn("https://films.example.com"))
        assertTrue(context.noBackupFilesDir.setWritable(false))

        try {
            assertThrows(IOException::class.java) { store.clear() }
            assertNull(restart())
        } finally {
            context.noBackupFilesDir.setWritable(true)
        }

        assertNull(restart())
        assertFalse(file.exists())
        assertTrue(keys.held.isEmpty())
    }

    @Test
    fun aSignOutCutShortBeforeTheDiskHeardOfItLeavesNothingReadable() {
        store.save(signIn("https://films.example.com"))
        val old = file.readBytes()
        val cutShort = SignInStore(context, keys) { throw Error("the power goes here") }

        assertThrows(Error::class.java) { cutShort.clear() }

        // The removal never reached the disk, so the file comes back with the power.
        file.writeBytes(old)
        assertNull(restart())
        assertTrue(keys.held.isEmpty())
    }

    @Test
    fun aSignOutThatMayNotBeOnDiskSaysSoAndLeavesNothingReadable() {
        store.save(signIn("https://films.example.com"))
        val old = file.readBytes()
        syncFails = true

        assertThrows(IOException::class.java) { store.clear() }

        // A power cut now may bring the file back, without its key.
        file.writeBytes(old)
        assertNull(restart())
    }

    @Test
    fun aDirectoryThatCannotBeSyncedIsAnInputOutputFailure() {
        assertThrows(IOException::class.java) { syncDirectory(File(context.noBackupFilesDir, "missing")) }
    }

    @Test
    fun signingOutRemovesWhatACutShortSaveLeft() {
        unfinished.apply { parentFile?.mkdirs() }.writeText("left behind")

        store.clear()

        assertFalse(unfinished.exists())
    }

    @Test
    fun aSignOutWithNoWorkingKeystoreRemovesTheFileAndSaysItIsNotDone() {
        store.save(signIn("https://films.example.com"))

        // Off a device the Keystore is missing, which Java reports as a security failure.
        assertThrows(GeneralSecurityException::class.java) { SignInStore(context, KeystoreSealingKeys) {}.clear() }

        assertFalse(file.exists())
    }
}
