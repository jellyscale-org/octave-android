package dev.octave.tv.pictures

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

// Shares an in-flight byte fetch across concurrent callers for the same server and picture name.
// Cancels the underlying call only once every caller waiting on it has left, so one slot leaving
// never cuts off another slot, a stage backdrop, or a title color read waiting on the same bytes.
internal object PictureFetches {
    private data class Key(val server: String, val name: String)

    private class Flight(
        val scope: CoroutineScope,
        val deferred: Deferred<Fetched>,
        var waiters: Int,
    )

    private val lock = Any()
    private val flights = HashMap<Key, Flight>()

    // Runs `fetch` on `context`, optionally holding one of `permits` while it runs, or joins the
    // call already in flight for `server` and `name`. When `context` is empty, runs inline so
    // callers asking for in-step execution never jump to a background pool.
    suspend fun fetch(
        server: String,
        name: String,
        context: CoroutineContext = Dispatchers.IO,
        permits: Semaphore? = null,
        fetch: suspend () -> Fetched,
    ): Fetched {
        if (context === EmptyCoroutineContext) {
            return if (permits == null) fetch() else permits.withPermit { fetch() }
        }
        val key = Key(server, name)
        val flight = acquire(key, context, permits, fetch)
        return try {
            flight.deferred.await()
        } finally {
            release(key, flight)
        }
    }

    // Stops every in-flight fetch, as when the server or account they were asked for is left.
    fun forgetAll() {
        val active = synchronized(lock) {
            flights.values.toList().also { flights.clear() }
        }
        active.forEach { it.scope.cancel() }
    }

    private fun acquire(
        key: Key,
        context: CoroutineContext,
        permits: Semaphore?,
        fetch: suspend () -> Fetched,
    ): Flight = synchronized(lock) {
        val existing = flights[key]?.takeIf { !it.deferred.isCompleted && it.scope.isActive }
        if (existing != null) {
            existing.waiters++
            return existing
        }
        val scope = CoroutineScope(SupervisorJob() + context)
        val deferred = scope.async {
            if (permits == null) fetch() else permits.withPermit { fetch() }
        }
        Flight(scope, deferred, waiters = 1).also { flights[key] = it }
    }

    private fun release(key: Key, flight: Flight) {
        val last = synchronized(lock) {
            flight.waiters--
            if (flight.waiters > 0) return@synchronized false
            if (flights[key] === flight) flights.remove(key)
            true
        }
        if (last) flight.scope.cancel()
    }
}
