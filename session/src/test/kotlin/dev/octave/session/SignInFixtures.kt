package dev.octave.session

import android.content.Context
import org.robolectric.RuntimeEnvironment
import java.io.File
import java.io.IOException
import java.security.KeyStoreException
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

internal const val SECRET = "made-up-credential-for-tests"

/** The day these tests say a sign-in was approved: 3 December 2026, 9:00 UTC. */
internal const val SIGNED_IN_ON = 1_796_298_000_000L

/** Stands in for the Android Keystore, which does not exist off a device. */
internal class MemoryKeys : SealingKeys {
    val held = ConcurrentHashMap<String, SecretKey>()
    var findFails = false
    var createFails = false
    var deleteFails = false
    var createsUnusable = false

    // As a Keystore whose listing fails may answer.
    var listsNothing = false

    override fun names(): List<String> = if (listsNothing) emptyList() else held.keys.toList()

    override fun find(name: String): SecretKey? {
        if (findFails) throw KeyStoreException("unavailable")
        return held[name]
    }

    override fun create(name: String): SecretKey {
        if (createFails) throw KeyStoreException("unavailable")
        // Too short for AES, so sealing with it fails.
        val made = if (createsUnusable) SecretKeySpec(ByteArray(5), "AES") else newKey()
        held[name] = made
        return made
    }

    override fun delete(name: String) {
        if (deleteFails) throw KeyStoreException("unavailable")
        held.remove(name)
    }

    private fun newKey(): SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
}

/** One store over the app's real directory, with keys and a directory sync that tests can make fail. */
abstract class SignInFixture {
    protected val context: Context = RuntimeEnvironment.getApplication()
    internal val keys = MemoryKeys()
    protected var syncFails = false

    // Where neither cloud backup nor device transfer looks.
    protected val file = File(context.noBackupFilesDir, "sign-in")
    protected val unfinished = File(context.noBackupFilesDir, "sign-in.new")

    internal val store by lazy { openStore() }

    // Stands in for the directory sync, which needs a real file system call.
    internal fun openStore() = SignInStore(context, keys) { if (syncFails) throw IOException("not synced") }

    internal fun SignInStore.save(signIn: SignIn) = save(listOf(signIn))

    internal fun restart(): SignIn? = openStore().load().singleOrNull()

    // A fixed day, so a stored date is read back as it was written.
    internal fun signIn(url: String, credential: String = SECRET, signedInOn: Long = SIGNED_IN_ON) =
        SignIn(address(url), credential, signedInOn)

    protected fun address(url: String): ServerAddress = when (val parsed = ServerAddress.parse(url)) {
        is ParsedAddress.Ready -> parsed.address
        is ParsedAddress.NeedsWarning -> parsed.address
        else -> error("not a usable address")
    }

    protected fun ByteArray.changedAt(index: Int) = copyOf().also { it[index] = (it[index].toInt() xor 1).toByte() }
}
