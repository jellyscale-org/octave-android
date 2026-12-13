package dev.octave.session

import android.content.Context
import java.io.File
import java.io.IOException
import java.util.UUID

/** A credential, the one server it is for, and when it was signed in. */
internal class SignIn(val server: ServerAddress, val credential: String, val signedInOnMillis: Long) {
    override fun toString(): String = "SignIn([redacted])"
}

// One lock for every store, because they share the files and the keys.
private val lock = Any()

// The file is the name of its key, always this long, then the sealed sign-ins.
private const val NAME_BYTES = 36

// A key made only to be listed, so a listing that comes back empty is not taken for "no keys".
private const val MARKER = "signing-out"

// The first line of what is kept, so a later format can be told from this one. A store from before it began with a
// server's address and kept two lines an entry.
private const val FORMAT = "sign-ins-1"

/**
 * Keeps the sign-ins, sealed by an Android Keystore key, where neither backup nor device transfer reads them.
 * Each server's address is sealed with its credential, so neither can be swapped for another.
 * Every call reads or writes the disk and may wait on the Keystore: call none on the main thread.
 */
internal class SignInStore(
    context: Context,
    private val keys: SealingKeys,
    private val sync: (File) -> Unit,
) {
    constructor(context: Context) : this(context, KeystoreSealingKeys, ::syncDirectory)

    private val directory = context.noBackupFilesDir
    private val file = File(directory, "sign-in")

    // A save is written here first. Nothing reads it back as a sign-in.
    private val unfinished = File(directory, "sign-in.new")

    /**
     * Empty means signed out, which includes anything that cannot be read back: changed bytes, a lost key,
     * a Keystore that fails. Nothing kept is deleted then, so a passing Keystore failure costs no sign-in.
     */
    fun load(): List<SignIn> = synchronized(lock) {
        if (isSigningOut()) {
            finishSignOut()
            return emptyList()
        }
        try {
            read()
        } catch (_: Exception) {
            // The Keystore fails with checked and unchecked exceptions alike, differing by device.
            emptyList()
        }
    }

    /**
     * Replaces whatever was kept; an empty list signs out. Returns only once the new list is on disk and no
     * other key is left. When it throws, [load] says what is kept: the list from before, or the new one if that
     * had already taken its place. Saving again finishes the work.
     */
    fun save(signIns: List<SignIn>): Unit = synchronized(lock) {
        if (signIns.isEmpty()) return clear()
        val name = UUID.randomUUID().toString()
        val entries = signIns.map { "${it.server.url}\n${it.credential}\n${it.signedInOnMillis}" }
        val plain = (listOf(FORMAT) + entries).joinToString("\n").toByteArray()
        replaceFile(file, unfinished, name.toByteArray() + seal(keys.create(name), plain))
        sync(directory)
        // Only now is no other key needed.
        deleteKeysBut(name)
    }

    /**
     * Signs everyone out. The keys go first, so a file left by a failure or a power cut cannot be read; the file is
     * removed even when the Keystore fails. Throws when it could not finish; calling it again, or [load], finishes
     * the work.
     */
    fun clear(): Unit = synchronized(lock) {
        // The marker stays until the files are gone, so a sign-out cut short is finished by the next load.
        val keysLeft = try {
            keys.create(MARKER)
            deleteKeysBut(MARKER)
            null
        } catch (error: Exception) {
            error
        }
        removeFiles()
        if (keysLeft != null) throw keysLeft
        keys.delete(MARKER)
    }

    // A sign-out was started and not finished, or its file went without its keys.
    private fun isSigningOut(): Boolean = try {
        val names = keys.names()
        MARKER in names || (!file.exists() && names.isNotEmpty())
    } catch (_: Exception) {
        false
    }

    // A failure waits for the next load.
    private fun finishSignOut() {
        try {
            clear()
        } catch (_: Exception) {
            Unit
        }
    }

    private fun removeFiles() {
        removeFile(file)
        removeFile(unfinished)
        sync(directory)
    }

    // A listing that fails can come back empty, so it counts only if it holds the key that must be there.
    private fun deleteKeysBut(keep: String) {
        val names = keys.names()
        if (keep !in names) throw IOException("The Keystore did not list its keys")
        names.filter { it != keep }.forEach(keys::delete)
    }

    private fun read(): List<SignIn> {
        val kept = file.readBytes()
        val key = keys.find(kept.copyOf(NAME_BYTES).decodeToString()) ?: return emptyList()
        val plain = unseal(key, kept.copyOfRange(NAME_BYTES, kept.size))?.decodeToString() ?: return emptyList()
        val lines = plain.split('\n')
        // Another format, an older one's two-line entries included, is not guessed at: it reads as signed out, so the
        // viewer approves once more, and nothing kept is deleted meanwhile.
        if (lines.firstOrNull() != FORMAT) return emptyList()
        val entries = lines.drop(1)
        if (entries.size % 3 != 0) return emptyList()
        return entries.chunked(3).mapNotNull { (url, credential, signedInOn) ->
            val whenSignedIn = signedInOn.toLongOrNull() ?: return@mapNotNull null
            savedServer(url)?.let { SignIn(it, credential, whenSignedIn) }
        }
    }

    // The address rules are applied again, so a stored address the app would now refuse is not used.
    private fun savedServer(url: String): ServerAddress? = when (val parsed = ServerAddress.parse(url)) {
        is ParsedAddress.Ready -> parsed.address
        // The viewer accepted the warning before signing in.
        is ParsedAddress.NeedsWarning -> parsed.address
        ParsedAddress.PublicPlainHttp, ParsedAddress.Invalid -> null
    }
}
