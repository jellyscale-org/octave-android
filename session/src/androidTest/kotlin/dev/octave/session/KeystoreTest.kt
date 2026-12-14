package dev.octave.session

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import javax.crypto.AEADBadTagException

// Runs on a device: the Android Keystore, its keys and the file system are the real ones.
@RunWith(AndroidJUnit4::class)
class KeystoreTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val file = File(context.noBackupFilesDir, "sign-in")
    private val credential = "made-up-credential-for-device-tests"

    @Before
    @After
    fun forgetEverything() {
        KeystoreSealingKeys.names().forEach(KeystoreSealingKeys::delete)
        file.delete()
    }

    @Test
    fun aKeystoreKeySealsAndOpensWithoutItsBytesEverReachingTheApp() {
        val key = KeystoreSealingKeys.create("device-test")
        val plain = "something to keep".toByteArray()

        val sealed = seal(key, plain)

        assertNull(key.encoded)
        assertArrayEquals(plain, unseal(key, sealed))
        assertFalse(sealed.contentEquals(seal(key, plain)))
        assertTrue("device-test" in KeystoreSealingKeys.names())
    }

    @Test
    fun sealedBytesThatChangedOrBelongToAnotherKeyAreRefused() {
        val key = KeystoreSealingKeys.create("device-test")
        val sealed = seal(key, "something to keep".toByteArray())
        val changed = sealed.copyOf().also { it[it.size - 1] = (it[it.size - 1].toInt() xor 1).toByte() }

        assertThrows(AEADBadTagException::class.java) { unseal(key, changed) }
        assertThrows(AEADBadTagException::class.java) { unseal(KeystoreSealingKeys.create("other"), sealed) }
    }

    @Test
    fun aDeletedKeyIsGone() {
        KeystoreSealingKeys.create("device-test")

        KeystoreSealingKeys.delete("device-test")

        assertNull(KeystoreSealingKeys.find("device-test"))
        assertFalse("device-test" in KeystoreSealingKeys.names())
    }

    @Test
    fun aSignInOutlastsTheStoreAndSigningOutLeavesNoKeyOrFile() {
        val server = (ServerAddress.parse("https://films.example.com") as ParsedAddress.Ready).address
        SignInStore(context).save(listOf(SignIn(server, credential, System.currentTimeMillis())))

        val restored = SignInStore(context).load().single()
        assertEquals("films.example.com", restored.server.url.host)
        assertEquals(credential, restored.credential)
        assertFalse(credential in file.readBytes().toString(Charsets.ISO_8859_1))
        assertEquals(1, KeystoreSealingKeys.names().size)

        SignInStore(context).clear()

        assertTrue(SignInStore(context).load().isEmpty())
        assertFalse(file.exists())
        assertTrue(KeystoreSealingKeys.names().isEmpty())
    }
}
