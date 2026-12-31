package dev.octave.tv.pictures

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext

// Bounds fetches and decodes together so encoded bytes stay capped however many slots wait.
// Visible loads always go ahead of prefetches, and prefetches leave places open for visible loads.
internal class PictureSlots(
    private val total: Int,
    private val prefetchLimit: Int,
) {
    class Ticket(var prefetch: Boolean, var granted: Boolean = false, var cancelled: Boolean = false) {
        val ready = CompletableDeferred<Unit>()
    }

    private val lock = Any()
    private var active = 0
    private val visibleWaiting = ArrayDeque<Ticket>()
    private val prefetchWaiting = ArrayDeque<Ticket>()

    fun open(prefetch: Boolean): Ticket = Ticket(prefetch)

    // Promotes a queued prefetch ticket to visible priority so a visible card never waits behind prefetches.
    fun promote(ticket: Ticket) {
        val wake = synchronized(lock) {
            if (!ticket.prefetch || ticket.granted || ticket.cancelled) return
            ticket.prefetch = false
            if (!prefetchWaiting.remove(ticket)) return
            if (active < total) {
                active++
                ticket.granted = true
                ticket
            } else {
                visibleWaiting.addLast(ticket)
                null
            }
        }
        wake?.ready?.complete(Unit)
    }

    suspend fun acquire(ticket: Ticket) {
        val mustWait = synchronized(lock) {
            val canStart = if (ticket.prefetch) {
                visibleWaiting.isEmpty() && active < prefetchLimit
            } else {
                active < total
            }
            if (canStart) {
                active++
                ticket.granted = true
                false
            } else {
                if (ticket.prefetch) prefetchWaiting.addLast(ticket) else visibleWaiting.addLast(ticket)
                true
            }
        }
        if (!mustWait) return
        try {
            ticket.ready.await()
        } catch (stop: CancellationException) {
            val mustRelease = synchronized(lock) {
                ticket.cancelled = true
                val queue = if (ticket.prefetch) prefetchWaiting else visibleWaiting
                queue.remove(ticket)
                ticket.granted
            }
            if (mustRelease) release()
            throw stop
        }
    }

    fun release() {
        val next = synchronized(lock) {
            val candidate = when {
                visibleWaiting.isNotEmpty() && active - 1 < total -> visibleWaiting.removeFirst()
                prefetchWaiting.isNotEmpty() && active - 1 < prefetchLimit -> prefetchWaiting.removeFirst()
                else -> null
            }
            if (candidate != null) {
                candidate.granted = true
                candidate
            } else {
                active--
                null
            }
        }
        next?.ready?.complete(Unit)
    }
}

// Shares an in-flight byte fetch across concurrent callers for the same server and picture name.
// Each caller joins the flight before taking a place, so a queued visible load keeps a prefetch
// alive when the prefetch leaves. The flight itself holds the place from fetch start until the
// last waiter finishes using the bytes, and cancels only once every waiter has left.
internal object PictureFetches {
    private data class Key(val server: String, val name: String, val widthTier: Int?)

    private class Flight(
        val scope: CoroutineScope,
        val ticket: PictureSlots.Ticket,
        val skipChecks: MutableList<() -> Boolean>,
        var waiters: Int,
    ) {
        val answer = CompletableDeferred<Fetched?>()
        val waitersDone = CompletableDeferred<Unit>()
        var reusable = true
    }

    private val lock = Any()
    private val flights = HashMap<Key, Flight>()

    // Joins or starts the flight for `server` and `name`, runs `fetch` on `context` (keeping the
    // caller's context elements when `context` is empty), and invokes `use` while the flight holds
    // its place. Returns `null` when every waiter already had its picture cached before starting.
    suspend fun <T> withFetched(
        server: String,
        name: String,
        context: CoroutineContext,
        places: PictureSlots,
        widthTier: Int? = null,
        prefetch: Boolean = false,
        alreadyCached: () -> Boolean = { false },
        fetch: suspend () -> Fetched,
        use: suspend (Fetched?) -> T,
    ): T {
        val key = Key(server, name, widthTier)
        val callerContext = coroutineContext
        val flight = acquire(key, callerContext + context, places, prefetch, alreadyCached, fetch)
        return try {
            use(flight.answer.await())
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
        context: CoroutineContext,
        places: PictureSlots,
        prefetch: Boolean,
        alreadyCached: () -> Boolean,
        fetch: suspend () -> Fetched,
    ): Flight {
        val toPromote: PictureSlots.Ticket?
        val flight = synchronized(lock) {
            val existing = flights[key]?.takeIf { it.reusable && it.scope.isActive }
            if (existing != null) {
                existing.waiters++
                existing.skipChecks.add(alreadyCached)
                toPromote = if (!prefetch) existing.ticket else null
                return@synchronized existing
            }
            toPromote = null
            val ticket = places.open(prefetch)
            val scope = CoroutineScope(context + SupervisorJob())
            val created = Flight(scope, ticket, mutableListOf(alreadyCached), waiters = 1)
            flights[key] = created
            scope.async { runFlight(key, created, places, fetch) }
            created
        }
        toPromote?.let(places::promote)
        return flight
    }

    private suspend fun runFlight(
        key: Key,
        flight: Flight,
        places: PictureSlots,
        fetch: suspend () -> Fetched,
    ) {
        try {
            places.acquire(flight.ticket)
        } catch (stop: CancellationException) {
            flight.answer.completeExceptionally(stop)
            throw stop
        }
        try {
            val skip = synchronized(lock) {
                val allCached = flight.skipChecks.all { it() }
                if (allCached) {
                    flight.reusable = false
                    if (flights[key] === flight) flights.remove(key)
                }
                allCached
            }
            if (skip) {
                flight.answer.complete(null)
                return
            }
            val fetched = fetch()
            if (fetched !is Fetched.Bytes) {
                unpublish(key, flight)
                flight.answer.complete(fetched)
                return
            }
            flight.answer.complete(fetched)
            // Keep holding the place until every caller waiting on these bytes finishes decoding.
            flight.waitersDone.await()
        } catch (error: Throwable) {
            unpublish(key, flight)
            flight.answer.completeExceptionally(error)
            throw error
        } finally {
            places.release()
        }
    }

    private fun unpublish(key: Key, flight: Flight) = synchronized(lock) {
        flight.reusable = false
        if (flights[key] === flight) flights.remove(key)
    }

    private fun release(key: Key, flight: Flight) {
        val last = synchronized(lock) {
            flight.waiters--
            if (flight.waiters > 0) return@synchronized false
            flight.reusable = false
            if (flights[key] === flight) flights.remove(key)
            true
        }
        if (last) {
            flight.waitersDone.complete(Unit)
            flight.scope.cancel()
        }
    }
}
