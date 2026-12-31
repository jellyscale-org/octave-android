package dev.octave.tv.pictures

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext

// Relative priority for picture fetches, ordered lowest to highest so promotions compare naturally.
internal enum class PicturePriority {
    Prefetch,
    Visible,
    Focused,
}

// Bounds fetches and decodes together so encoded bytes stay capped however many slots wait.
// Focused loads always go ahead of other visible loads, visible loads always go ahead of prefetches, and prefetches
// leave places open for visible loads.
internal class PictureSlots(
    private val total: Int,
    private val prefetchLimit: Int,
) {
    class Ticket(var priority: PicturePriority, var granted: Boolean = false, var cancelled: Boolean = false) {
        val ready = CompletableDeferred<Unit>()
    }

    private val lock = Any()
    private var active = 0
    private val focusedWaiting = ArrayDeque<Ticket>()
    private val visibleWaiting = ArrayDeque<Ticket>()
    private val prefetchWaiting = ArrayDeque<Ticket>()
    private val visibleInFlight = MutableStateFlow(0)

    fun open(priority: PicturePriority): Ticket = Ticket(priority)

    fun beginVisible() = visibleInFlight.update { it + 1 }

    fun endVisible() = visibleInFlight.update { (it - 1).coerceAtLeast(0) }

    suspend fun awaitVisibleIdle() {
        visibleInFlight.first { it == 0 }
    }

    // Promotes a ticket to a higher priority so focused or visible cards never wait behind lower work.
    // Updates `ticket.priority` before checking the queue so a promotion racing ahead of `acquire` still takes effect.
    fun promote(ticket: Ticket, priority: PicturePriority) {
        val wake = synchronized(lock) {
            if (priority <= ticket.priority || ticket.granted || ticket.cancelled) return
            val oldQueue = queueFor(ticket.priority)
            ticket.priority = priority
            if (!oldQueue.remove(ticket)) return
            if (active < total) {
                active++
                ticket.granted = true
                ticket
            } else {
                queueFor(priority).addLast(ticket)
                null
            }
        }
        wake?.ready?.complete(Unit)
    }

    suspend fun acquire(ticket: Ticket) {
        val mustWait = synchronized(lock) {
            val canStart = when (ticket.priority) {
                PicturePriority.Prefetch ->
                    focusedWaiting.isEmpty() && visibleWaiting.isEmpty() && active < prefetchLimit
                PicturePriority.Visible, PicturePriority.Focused ->
                    active < total
            }
            if (canStart) {
                active++
                ticket.granted = true
                false
            } else {
                queueFor(ticket.priority).addLast(ticket)
                true
            }
        }
        if (!mustWait) return
        try {
            ticket.ready.await()
        } catch (stop: CancellationException) {
            val mustRelease = synchronized(lock) {
                ticket.cancelled = true
                queueFor(ticket.priority).remove(ticket)
                ticket.granted
            }
            if (mustRelease) release()
            throw stop
        }
    }

    fun release() {
        val next = synchronized(lock) {
            val candidate = when {
                focusedWaiting.isNotEmpty() && active - 1 < total -> focusedWaiting.removeFirst()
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

    private fun queueFor(priority: PicturePriority): ArrayDeque<Ticket> = when (priority) {
        PicturePriority.Focused -> focusedWaiting
        PicturePriority.Visible -> visibleWaiting
        PicturePriority.Prefetch -> prefetchWaiting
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

    // Waits for `awaitReady` BEFORE taking a place in `places`, so waiting on an ahead-of-selection download never
    // holds a slot idle. Then joins or starts the flight for `server` and `name`, runs `fetch` on `context`, and
    // invokes `use` while the flight holds its place. Returns `null` when every waiter already had its picture cached.
    suspend fun <T> withFetched(
        server: String,
        name: String,
        context: CoroutineContext,
        places: PictureSlots,
        widthTier: Int? = null,
        priority: PicturePriority = PicturePriority.Visible,
        alreadyCached: () -> Boolean = { false },
        awaitReady: suspend () -> Unit = {},
        fetch: suspend () -> Fetched,
        use: suspend (Fetched?) -> T,
    ): T {
        val trackVisible = priority != PicturePriority.Prefetch
        if (trackVisible) places.beginVisible()
        try {
            awaitReady()
            if (alreadyCached()) return use(null)
            val key = Key(server, name, widthTier)
            val callerContext = coroutineContext
            val flight = acquire(key, callerContext + context, places, priority, alreadyCached, fetch)
            return try {
                use(flight.answer.await())
            } finally {
                release(key, flight)
            }
        } finally {
            if (trackVisible) places.endVisible()
        }
    }

    // Promotes an existing flight for `server`, `name`, and `widthTier` if it is still waiting in `places`.
    fun promote(
        server: String,
        name: String,
        widthTier: Int?,
        places: PictureSlots,
        priority: PicturePriority,
    ) {
        val ticket = synchronized(lock) {
            flights[Key(server, name, widthTier)]?.takeIf { it.reusable && it.scope.isActive }?.ticket
        } ?: return
        places.promote(ticket, priority)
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
        priority: PicturePriority,
        alreadyCached: () -> Boolean,
        fetch: suspend () -> Fetched,
    ): Flight {
        val toPromote: PictureSlots.Ticket?
        val flight = synchronized(lock) {
            val existing = flights[key]?.takeIf { it.reusable && it.scope.isActive }
            if (existing != null) {
                existing.waiters++
                existing.skipChecks.add(alreadyCached)
                toPromote = if (priority != PicturePriority.Prefetch) existing.ticket else null
                return@synchronized existing
            }
            toPromote = null
            val ticket = places.open(priority)
            val scope = CoroutineScope(context + SupervisorJob())
            val created = Flight(scope, ticket, mutableListOf(alreadyCached), waiters = 1)
            flights[key] = created
            scope.async { runFlight(key, created, places, fetch) }
            created
        }
        toPromote?.let { places.promote(it, priority) }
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
