package dev.octave.tv

import dev.octave.contract.Action
import dev.octave.tv.library.Library
import dev.octave.tv.library.LibraryLists
import dev.octave.tv.library.ListFilters
import dev.octave.tv.library.Loaded
import dev.octave.tv.library.SampleLibrary
import dev.octave.tv.pictures.FETCH_AT_ONCE
import dev.octave.tv.pictures.Fetched
import dev.octave.tv.pictures.PREFETCH_AT_ONCE
import dev.octave.tv.pictures.PictureFetches
import dev.octave.tv.pictures.PicturePriority
import dev.octave.tv.pictures.PictureSlots
import dev.octave.tv.sample.SampleRow
import dev.octave.tv.sample.SampleTitle
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val SERVER = "https://order.example.test/"

class VisiblePicturesFirstTest {
    @After
    fun cleanUp() {
        PictureFetches.forgetAll()
    }

    @Test
    fun awaitReadyDoesNotHoldASlotIdle() = runBlocking {
        val slots = PictureSlots(FETCH_AT_ONCE, PREFETCH_AT_ONCE)
        val releaseEarly = CompletableDeferred<Unit>()
        val waitingInEarly = CountDownLatch(FETCH_AT_ONCE)
        val order = CopyOnWriteArrayList<String>()

        val earlyWaiters = List(FETCH_AT_ONCE) { index ->
            async(Dispatchers.IO) {
                PictureFetches.withFetched(
                    server = SERVER,
                    name = "early-$index",
                    context = Dispatchers.IO,
                    places = slots,
                    priority = PicturePriority.Visible,
                    awaitReady = {
                        waitingInEarly.countDown()
                        releaseEarly.await()
                    },
                    fetch = {
                        order.add("early-$index")
                        Fetched.Missing
                    },
                    use = { it },
                )
            }
        }
        assertTrue(waitingInEarly.await(5, TimeUnit.SECONDS))

        val recent = withTimeoutOrNull(2_000) {
            PictureFetches.withFetched(
                server = SERVER,
                name = "recent-poster",
                context = Dispatchers.IO,
                places = slots,
                priority = PicturePriority.Visible,
                fetch = {
                    order.add("recent-poster")
                    Fetched.Missing
                },
                use = { it },
            )
        }
        assertNotNull("visible Recently added poster must not wait behind awaitReady", recent)
        assertEquals(listOf("recent-poster"), order.toList())

        releaseEarly.complete(Unit)
        earlyWaiters.forEach { it.await() }
    }

    @Test
    fun focusedDequeuesBeforeVisibleAndVisibleBeforePrefetch() = runBlocking {
        val slots = PictureSlots(FETCH_AT_ONCE, PREFETCH_AT_ONCE)
        val started = CopyOnWriteArrayList<String>()
        val blockers = List(FETCH_AT_ONCE) { slots.open(PicturePriority.Visible) }
        blockers.forEach { slots.acquire(it) }

        val prefetch = slots.open(PicturePriority.Prefetch)
        val visible = slots.open(PicturePriority.Visible)
        val focused = slots.open(PicturePriority.Focused)
        val focusedStarted = CompletableDeferred<Unit>()
        val visibleStarted = CompletableDeferred<Unit>()
        val prefetchStarted = CompletableDeferred<Unit>()
        val releaseQueued = CompletableDeferred<Unit>()

        val jobs = listOf(
            async(Dispatchers.IO) {
                slots.acquire(prefetch)
                started.add("prefetch")
                prefetchStarted.complete(Unit)
                releaseQueued.await()
                slots.release()
            },
            async(Dispatchers.IO) {
                slots.acquire(visible)
                started.add("visible")
                visibleStarted.complete(Unit)
                releaseQueued.await()
                slots.release()
            },
            async(Dispatchers.IO) {
                slots.acquire(focused)
                started.add("focused")
                focusedStarted.complete(Unit)
                releaseQueued.await()
                slots.release()
            },
        )
        // Let all three enqueue behind the 5 active tickets.
        delay(100)
        assertTrue(started.isEmpty())

        // Release one blocker at a time so each queued ticket wakes in strict priority order.
        slots.release()
        focusedStarted.await()
        assertEquals(listOf("focused"), started.toList())

        slots.release()
        visibleStarted.await()
        assertEquals(listOf("focused", "visible"), started.toList())

        // Prefetch may start only once active drops below prefetchLimit (2).
        repeat(FETCH_AT_ONCE - 1) { slots.release() }
        prefetchStarted.await()
        releaseQueued.complete(Unit)
        jobs.forEach { it.await() }
        assertEquals(listOf("focused", "visible", "prefetch"), started.toList())
    }

    @Test
    fun promoteMovesQueuedVisibleCardAheadOfOtherVisibleCards() = runBlocking {
        val slots = PictureSlots(FETCH_AT_ONCE, PREFETCH_AT_ONCE)
        val releaseBlockers = List(FETCH_AT_ONCE) { CompletableDeferred<Unit>() }
        val blockersStarted = CountDownLatch(FETCH_AT_ONCE)
        val activeNow = AtomicInteger()
        val peakActive = AtomicInteger()
        val order = CopyOnWriteArrayList<String>()
        val promotedStarted = CompletableDeferred<Unit>()

        fun trackStart(name: String) {
            val now = activeNow.incrementAndGet()
            peakActive.accumulateAndGet(now, ::maxOf)
            order.add(name)
        }

        val blockers = List(FETCH_AT_ONCE) { index ->
            async(Dispatchers.IO) {
                PictureFetches.withFetched(
                    server = SERVER,
                    name = "block-$index",
                    context = Dispatchers.IO,
                    places = slots,
                    priority = PicturePriority.Visible,
                    fetch = {
                        trackStart("block-$index")
                        try {
                            blockersStarted.countDown()
                            releaseBlockers[index].await()
                            Fetched.Missing
                        } finally {
                            activeNow.decrementAndGet()
                        }
                    },
                    use = { it },
                )
            }
        }
        assertTrue(blockersStarted.await(5, TimeUnit.SECONDS))

        val unpromoted = async(Dispatchers.IO) {
            PictureFetches.withFetched(
                server = SERVER,
                name = "unpromoted",
                context = Dispatchers.IO,
                places = slots,
                priority = PicturePriority.Visible,
                fetch = {
                    trackStart("unpromoted")
                    try {
                        Fetched.Missing
                    } finally {
                        activeNow.decrementAndGet()
                    }
                },
                use = { it },
            )
        }
        delay(50)
        val queuedThenFocused = async(Dispatchers.IO) {
            PictureFetches.withFetched(
                server = SERVER,
                name = "promoted-card",
                context = Dispatchers.IO,
                places = slots,
                priority = PicturePriority.Visible,
                fetch = {
                    trackStart("promoted-card")
                    try {
                        promotedStarted.complete(Unit)
                        Fetched.Missing
                    } finally {
                        activeNow.decrementAndGet()
                    }
                },
                use = { it },
            )
        }
        delay(100)

        PictureFetches.promote(SERVER, "promoted-card", null, slots, PicturePriority.Focused)
        // Release exactly one blocker so only the highest-priority queued ticket can run first.
        releaseBlockers[0].complete(Unit)
        assertNotNull(withTimeoutOrNull(2_000) { promotedStarted.await() })
        releaseBlockers.drop(1).forEach { it.complete(Unit) }
        blockers.forEach { it.await() }
        unpromoted.await()
        queuedThenFocused.await()

        val afterBlockers = order.drop(FETCH_AT_ONCE)
        assertEquals(listOf("promoted-card", "unpromoted"), afterBlockers)
        assertTrue("concurrency must stay capped at $FETCH_AT_ONCE, was ${peakActive.get()}", peakActive.get() <= FETCH_AT_ONCE)
    }

    @Test
    fun promoteBeforeAcquireUsesPromotedPriority() = runBlocking {
        val slots = PictureSlots(FETCH_AT_ONCE, PREFETCH_AT_ONCE)
        val blockers = List(FETCH_AT_ONCE) { slots.open(PicturePriority.Visible) }
        blockers.forEach { slots.acquire(it) }

        val ticket = slots.open(PicturePriority.Prefetch)
        // Promote before `acquire` has placed the ticket in a queue.
        slots.promote(ticket, PicturePriority.Visible)
        val otherPrefetch = slots.open(PicturePriority.Prefetch)
        val started = CopyOnWriteArrayList<String>()
        val promotedStarted = CompletableDeferred<Unit>()
        val releaseQueued = CompletableDeferred<Unit>()

        val otherJob = async(Dispatchers.IO) {
            slots.acquire(otherPrefetch)
            started.add("other-prefetch")
            releaseQueued.await()
            slots.release()
        }
        delay(50)
        val promotedJob = async(Dispatchers.IO) {
            slots.acquire(ticket)
            started.add("promoted-visible")
            promotedStarted.complete(Unit)
            releaseQueued.await()
            slots.release()
        }
        delay(50)

        // With active == 5, releasing one slot drops active to 4 (>= prefetchLimit 2): only a Visible ticket wakes.
        slots.release()
        assertNotNull(withTimeoutOrNull(2_000) { promotedStarted.await() })
        assertEquals(listOf("promoted-visible"), started.toList())

        repeat(FETCH_AT_ONCE - 1) { slots.release() }
        releaseQueued.complete(Unit)
        otherJob.await()
        promotedJob.await()
        assertEquals(listOf("promoted-visible", "other-prefetch"), started.toList())
    }

    @Test
    fun awaitVisibleIdleReturnsAfterFirstAttemptEvenOnLater() = runBlocking {
        val slots = PictureSlots(FETCH_AT_ONCE, PREFETCH_AT_ONCE)
        val gotLater = PictureFetches.withFetched(
            server = SERVER,
            name = "busy-poster",
            context = Dispatchers.IO,
            places = slots,
            priority = PicturePriority.Visible,
            fetch = { Fetched.Later },
            use = { it },
        )
        assertEquals(Fetched.Later, gotLater)
        assertNotNull(withTimeoutOrNull(1_000) { slots.awaitVisibleIdle() })
    }

    @Test
    fun libraryListsDefersFilmsAndShowsUntilBackgroundReleased() = runBlocking {
        val filmsCalls = AtomicInteger()
        val showsCalls = AtomicInteger()
        val genreCalls = AtomicInteger()
        val homeGate = CountDownLatch(1)
        val library = object : Library by SampleLibrary {
            override val atHand = false
            override fun home(): Loaded<List<SampleRow>> {
                homeGate.countDown()
                return SampleLibrary.home()
            }
            override fun films(filters: ListFilters): Loaded<List<SampleTitle>> {
                filmsCalls.incrementAndGet()
                return Loaded.Ready(emptyList())
            }
            override fun shows(filters: ListFilters): Loaded<List<SampleTitle>> {
                showsCalls.incrementAndGet()
                return Loaded.Ready(emptyList())
            }
            override fun genreCandidates(profileKey: String): List<String> {
                genreCalls.incrementAndGet()
                return emptyList()
            }
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val lists = LibraryLists(library, scope)
            assertTrue(homeGate.await(5, TimeUnit.SECONDS))
            delay(100)
            assertEquals("films must wait for Home visible pictures", 0, filmsCalls.get())
            assertEquals("shows must wait for Home visible pictures", 0, showsCalls.get())
            assertEquals("genre rows must wait for Home visible pictures", 0, genreCalls.get())

            lists.films.ensure()
            delay(100)
            assertEquals(1, filmsCalls.get())
            assertEquals(0, showsCalls.get())
            assertEquals(0, genreCalls.get())

            lists.releaseBackground()
            delay(100)
            assertEquals(1, filmsCalls.get())
            assertEquals(1, showsCalls.get())
            assertEquals(1, genreCalls.get())
            assertFalse(lists.films.titles == Loaded.Loading)
            assertFalse(lists.shows.titles == Loaded.Loading)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun libraryListsReleasesBackgroundImmediatelyWhenHomeFails() = runBlocking {
        val filmsCalls = AtomicInteger()
        val showsCalls = AtomicInteger()
        val bothCalled = CountDownLatch(2)
        val library = object : Library by SampleLibrary {
            override val atHand = false
            override fun home(): Loaded<List<SampleRow>> = Loaded.Problem("down", Action.RETRY)
            override fun films(filters: ListFilters): Loaded<List<SampleTitle>> {
                filmsCalls.incrementAndGet()
                bothCalled.countDown()
                return Loaded.Ready(emptyList())
            }
            override fun shows(filters: ListFilters): Loaded<List<SampleTitle>> {
                showsCalls.incrementAndGet()
                bothCalled.countDown()
                return Loaded.Ready(emptyList())
            }
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            LibraryLists(library, scope)
            assertTrue(bothCalled.await(5, TimeUnit.SECONDS))
            assertEquals(1, filmsCalls.get())
            assertEquals(1, showsCalls.get())
        } finally {
            scope.cancel()
        }
    }
}
