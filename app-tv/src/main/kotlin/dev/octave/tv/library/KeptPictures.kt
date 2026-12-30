package dev.octave.tv.library

import dev.octave.session.SignIns
import dev.octave.session.SignedInServer
import dev.octave.session.serverClient
import dev.octave.tv.pictures.KeptColours
import dev.octave.tv.pictures.Pictures
import dev.octave.tv.settings.fingerprintOf
import dev.octave.tv.title.stage.StagePictures
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.Cache
import okhttp3.OkHttpClient
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

// The server may hold a picture's request up to 10 seconds at each step before it answers.
private const val ANSWER_TIMEOUT_SECONDS = 20L
private const val CALL_LIMIT_SECONDS = 60L

private const val KEPT_BYTES_PER_SIGN_IN = 50L * 1024 * 1024

// How long a sign-in that ended waits for its pictures' calls to stop before their folder is deleted.
private const val STOP_SECONDS = 5L

/**
 * The pictures kept on disk between starts, in a folder for each sign-in, so that one account's are never another's.
 * A sign-in's folder goes with it: as it ends while the app runs, when the pictures held in memory are forgotten too,
 * or else at the next start. The app holds one, so that a folder is never written through two caches.
 */
internal class KeptPictures(
    private val signIns: SignIns,
    private val folder: File,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val limit: Long = KEPT_BYTES_PER_SIGN_IN,
) {
    private class Kept(val client: OkHttpClient, val cache: Cache)

    private val open = HashMap<String, Kept>()

    // The pictures being downloaded ahead of a choice, by sign-in and name.
    private val ahead = ConcurrentHashMap<Pair<SignedInServer, String>, Job>()

    init {
        scope.launch { signIns.signedIn.collect { deleteEnded() } }
    }

    /** The client that fetches [signedIn]'s pictures, or null once it is signed out. Reads no disk. */
    @Synchronized
    fun clientFor(signedIn: SignedInServer): OkHttpClient? {
        if (signedIn !in signIns.signedIn.value) return null
        return open.getOrPut(fingerprintOf(signedIn)) { opened(signedIn) }.client
    }

    /** Runs [download], of [signedIn]'s picture [name] ahead of its choice, which [downloadedAhead] waits for. */
    suspend fun <T> downloadingAhead(signedIn: SignedInServer, name: String, download: suspend () -> T): T {
        val done = Job()
        ahead[signedIn to name] = done
        try {
            return download()
        } finally {
            ahead.remove(signedIn to name, done)
            done.complete()
        }
    }

    /** Returns once no download of the picture ahead of a choice is under way, so that it is in the folder. */
    suspend fun downloadedAhead(signedIn: SignedInServer, name: String) {
        ahead[signedIn to name]?.join()
    }

    private fun opened(signedIn: SignedInServer): Kept {
        val cache = pictureCache(folder.resolve(fingerprintOf(signedIn)), limit)
        val client = serverClient(signedIn.server).newBuilder()
            .readTimeout(ANSWER_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .callTimeout(CALL_LIMIT_SECONDS, TimeUnit.SECONDS)
            .keepingPictures(cache)
            .build()
        return Kept(client, cache)
    }

    private fun deleteEnded() {
        val ended = takeEnded()
        // At once, as a stalled call takes seconds to stop. A picture still on its way was asked for before this, so it
        // is not kept in memory.
        if (ended.isNotEmpty()) forgetDrawn()
        ended.forEach(::stop)
        // Listed before the sign-ins are read, so the folder of one added meanwhile is not taken for an ended one's.
        val folders = folder.listFiles().orEmpty()
        val held = heldFingerprints()
        folders.filterNot { it.name in held }.forEach { it.deleteRecursively() }
    }

    // Accounts on one server share pictures' addresses, so what was drawn from memory would never reach the folder of
    // the account that draws it next.
    private fun forgetDrawn() {
        Pictures.forgetAll()
        KeptColours.forgetAll()
        StagePictures.forgetAll()
    }

    private fun heldFingerprints(): Set<String> = signIns.signedIn.value.map(::fingerprintOf).toSet()

    // Taken out under the lock and stopped outside it, since [clientFor] is asked on the main thread.
    @Synchronized
    private fun takeEnded(): List<Kept> = (open.keys - heldFingerprints()).mapNotNull(open::remove)

    // Nothing may still be writing as the folder is deleted, or a picture on its way would be put back.
    private fun stop(ended: Kept) {
        val calls = ended.client.dispatcher.executorService
        // Shut down first, so that no call starts after the rest are cancelled.
        calls.shutdown()
        ended.client.dispatcher.cancelAll()
        calls.awaitTermination(STOP_SECONDS, TimeUnit.SECONDS)
        try {
            ended.cache.close()
        } catch (_: IOException) {
            // Its folder is deleted next whether or not its journal could be written.
        }
    }
}
