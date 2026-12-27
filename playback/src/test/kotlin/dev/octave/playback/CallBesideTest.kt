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

        val answer = wait.await(::call) {
            ranOn = Thread.currentThread()
            answered.countDown()
        }

        assertEquals(204, (answer as ServerAnswer.Answer).status)
        assertSame(test, ranOn)
        assertNotSame(test, caller)
        assertFalse(caller.isAlive)
    }

    @Test
    fun whatACallThrowsReachesTheCallingThread() {
        val failure = IllegalStateException("no client")

        val thrown = assertThrows(IllegalStateException::class.java) { wait.await({ throw failure }) {} }

        assertSame(failure, thrown)
    }

    @Test
    fun theCallIsOverBeforeWhatRanMeanwhileFails() {
        assertThrows(IllegalStateException::class.java) {
            wait.await(::call) {
                answered.countDown()
                error("meanwhile failed")
            }
        }

        assertTrue(caller !== Thread.currentThread())
        assertFalse(caller.isAlive)
    }
}
