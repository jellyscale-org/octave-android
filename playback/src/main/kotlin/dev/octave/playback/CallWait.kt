package dev.octave.playback

import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicInteger

private val callThreadNumber = AtomicInteger(1)

private val callExecutor: ExecutorService = Executors.newCachedThreadPool { task ->
    Thread(task, "octave-playback-call-${callThreadNumber.getAndIncrement()}").apply { isDaemon = true }
}

/** How a session waits for a server call while a film plays. */
fun interface CallWait {
    /** Answers what [call] answers, running [meanwhile] on the calling thread now and then until it has. */
    fun await(call: () -> ServerAnswer, meanwhile: () -> Unit): ServerAnswer
}

/**
 * Makes the call on a shared daemon worker thread, so the calling thread runs `meanwhile` every [everyMs] while the
 * server is slow. Cancels the pending call if the calling thread is interrupted or `meanwhile` throws.
 */
class CallBeside(private val everyMs: Long = 1_000) : CallWait {
    override fun await(call: () -> ServerAnswer, meanwhile: () -> Unit): ServerAnswer {
        val future: Future<ServerAnswer> = callExecutor.submit(call)
        try {
            while (true) {
                try {
                    return future.get(everyMs, TimeUnit.MILLISECONDS)
                } catch (timedOut: TimeoutException) {
                    meanwhile()
                }
            }
        } catch (failed: ExecutionException) {
            throw failed.cause ?: failed
        } catch (interrupted: InterruptedException) {
            future.cancel(true)
            Thread.currentThread().interrupt()
            throw interrupted
        } catch (error: Throwable) {
            future.cancel(true)
            throw error
        }
    }
}
