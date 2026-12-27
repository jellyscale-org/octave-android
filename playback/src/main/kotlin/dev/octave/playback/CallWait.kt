package dev.octave.playback

import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import kotlin.concurrent.thread

/** How a session waits for a server call while a film plays. */
fun interface CallWait {
    /** Answers what [call] answers, running [meanwhile] on the calling thread now and then until it has. */
    fun await(call: () -> ServerAnswer, meanwhile: () -> Unit): ServerAnswer
}

/**
 * Makes the call on a thread of its own, so the calling thread runs `meanwhile` every [everyMs] while the server is
 * slow. That thread is over before this returns or throws.
 */
class CallBeside(private val everyMs: Long = 1_000) : CallWait {
    override fun await(call: () -> ServerAnswer, meanwhile: () -> Unit): ServerAnswer {
        val answer = FutureTask(call)
        val helper = thread(isDaemon = true, name = "octave-playback-call") { answer.run() }
        try {
            helper.join(everyMs)
            while (helper.isAlive) {
                meanwhile()
                helper.join(everyMs)
            }
        } finally {
            helper.join()
        }
        try {
            return answer.get()
        } catch (failed: ExecutionException) {
            throw failed.cause ?: failed
        }
    }
}
