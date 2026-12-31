package dev.octave.tv.pictures

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlin.coroutines.coroutineContext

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

    // Runs `fetch` on the caller's dispatcher under a detached supervisor job, or joins the call
    // already in flight for `server` and `name`.
    suspend fun fetch(
        server: String,
        name: String,
        fetch: suspend () -> Fetched,
    ): Fetched {
        val key = Key(server, name)
        val callerContext = coroutineContext
        val flight = acquire(key, callerContext, fetch)
        return try {
            flight.deferred.await()
        } finally {
            release(key, flight)
        }
    }

    // Drops every registered flight without cancelling loads that callers still want. Generation
    // checks keep late answers out of the caches, and switching servers cancels the former client.
    fun forgetAll() = synchronized(lock) {
        flights.clear()
    }

    private fun acquire(
        key: Key,
        callerContext: kotlin.coroutines.CoroutineContext,
        fetch: suspend () -> Fetched,
    ): Flight = synchronized(lock) {
        val existing = flights[key]?.takeIf { !it.deferred.isCompleted && it.scope.isActive }
        if (existing != null) {
            existing.waiters++
            return existing
        }
        val scope = CoroutineScope(callerContext + SupervisorJob())
        val deferred = scope.async { fetch() }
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
