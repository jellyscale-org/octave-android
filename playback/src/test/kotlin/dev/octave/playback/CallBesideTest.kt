package dev.octave.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

class CallBesideTest {
    private val wait = CallBeside(everyMs = 1)
    private val answered = CountDownLatch(1)
    private lateinit var caller: Thread

    // A call that answers only once something else has run meanwhile.
    private fun call(): ServerAnswer {
        caller = Thread.currentThread()
        val released = answered.await(1, TimeUnit.SECONDS)
        return if (released) ServerAnswer.Answer(204, "") else ServerAnswer.NoAnswer
    }

    @Test
    fun theCallingThreadGoesOnWhileACallIsOut() {
        val test = Thread.currentThread()
        var ranOn: Thread? = null
        val finished = AtomicBoolean(false)

        val answer = wait.await(
            call = {
                val result = call()
                finished.set(true)
                result
            },
            meanwhile = {
                ranOn = Thread.currentThread()
                answered.countDown()
            },
        )

        assertEquals(204, (answer as ServerAnswer.Answer).status)
        assertSame(test, ranOn)
        assertNotSame(test, caller)
        assertTrue(caller.isDaemon)
        assertTrue(caller.name.startsWith("octave-playback-call"))
        assertTrue(finished.get())
    }

    @Test
    fun whatACallThrowsReachesTheCallingThread() {
        val failure = IllegalStateException("no client")

        val thrown = assertThrows(IllegalStateException::class.java) { wait.await({ throw failure }) {} }

        assertSame(failure, thrown)
    }

    @Test
    fun failingMeanwhileCancelsPendingCallWithoutHanging() {
        val interrupted = CountDownLatch(1)
        val started = CountDownLatch(1)
        val worker = AtomicReference<Thread>()

        val thrown = assertThrows(IllegalStateException::class.java) {
            wait.await(
                call = {
                    worker.set(Thread.currentThread())
                    started.countDown()
                    try {
                        CountDownLatch(1).await()
                        ServerAnswer.Answer(204, "")
                    } catch (canceled: InterruptedException) {
                        interrupted.countDown()
                        ServerAnswer.NoAnswer
                    }
                },
                meanwhile = {
                    started.await(1, TimeUnit.SECONDS)
                    error("meanwhile failed")
                },
            )
        }

        assertEquals("meanwhile failed", thrown.message)
        assertNotSame(Thread.currentThread(), worker.get())
        assertTrue(interrupted.await(2, TimeUnit.SECONDS))
    }

    @Test
    fun interruptingCallerCancelsPendingCallAndRestoresInterruptFlag() {
        val started = CountDownLatch(1)
        val callInterrupted = CountDownLatch(1)
        val callerInterruptedFlag = AtomicBoolean(false)
        val thrown = AtomicReference<Throwable?>()

        val waitingThread = thread(isDaemon = true, name = "test-call-waiter") {
            try {
                wait.await(
                    call = {
                        started.countDown()
                        try {
                            CountDownLatch(1).await()
                            ServerAnswer.Answer(204, "")
                        } catch (canceled: InterruptedException) {
                            callInterrupted.countDown()
                            ServerAnswer.NoAnswer
                        }
                    },
                    meanwhile = {},
                )
            } catch (error: Throwable) {
                callerInterruptedFlag.set(Thread.currentThread().isInterrupted)
                thrown.set(error)
            }
        }

        assertTrue(started.await(2, TimeUnit.SECONDS))
        waitingThread.interrupt()
        waitingThread.join(2_000)

        assertFalse(waitingThread.isAlive)
        assertTrue(thrown.get() is InterruptedException)
        assertTrue(callerInterruptedFlag.get())
        assertTrue(callInterrupted.await(2, TimeUnit.SECONDS))
    }

    @Test
    fun subsequentCallsStillSucceedAfterCancellation() {
        val started = CountDownLatch(1)
        assertThrows(IllegalStateException::class.java) {
            wait.await(
                call = {
                    started.countDown()
                    try {
                        CountDownLatch(1).await()
                        ServerAnswer.Answer(204, "")
                    } catch (canceled: InterruptedException) {
                        ServerAnswer.NoAnswer
                    }
                },
                meanwhile = {
                    started.await(1, TimeUnit.SECONDS)
                    error("abort")
                },
            )
        }

        val answer = wait.await({ ServerAnswer.Answer(200, "ok") }) {}

        assertEquals(200, (answer as ServerAnswer.Answer).status)
    }
}
