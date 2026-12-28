package dev.octave.player

import android.os.Looper
import org.junit.Assert.assertTrue
import org.robolectric.Shadows.shadowOf
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Duration

internal const val WAV_PCM = 1
internal const val WAV_A_LAW = 6

private val CLOCK_STEP = Duration.ofMillis(10)
private val WORKING = setOf(Thread.State.RUNNABLE, Thread.State.BLOCKED)

// The player reports on the main looper, whose clock moves only when the test moves it. The clock stands still while the
// player's own threads work: they read and decode in real time, and on a slow computer the clock would otherwise run
// past the limits after which Media3 calls a film stuck. A test playing a film longer than the default wait extends it:
// under load the film can take longer than realtime to play.
internal fun waitUntil(player: VideoPlayer, timeoutSeconds: Long = 30, condition: () -> Boolean) {
    val deadline = System.nanoTime() + Duration.ofSeconds(timeoutSeconds).toNanos()
    while (!condition()) {
        assertTrue("timed out in ${player.state}", System.nanoTime() < deadline)
        shadowOf(Looper.getMainLooper()).idleFor(if (playerIsWorking()) Duration.ZERO else CLOCK_STEP)
        Thread.sleep(1)
    }
}

// Media3 names its threads, for playback, loading and decoding alike, and subtitle pictures decode on one of ours. One with nothing to do waits. One that waits for a
// server has nothing to do either, but Java calls it runnable: only where it stands tells.
internal fun playerIsWorking(): Boolean {
    val group = checkNotNull(Thread.currentThread().threadGroup)
    val threads = arrayOfNulls<Thread>(group.activeCount() * 2)
    group.enumerate(threads)
    return threads.filterNotNull().any { isPlayers(it) && it.state in WORKING && !waitsForServer(it) }
}

private fun isPlayers(thread: Thread) = thread.name.startsWith("ExoPlayer:") || thread.name == PictureTimeline.DECODING_THREAD

private fun waitsForServer(thread: Thread) = thread.stackTrace.firstOrNull()?.className == "sun.nio.ch.Net"

// Silence, 8 kHz mono: 16-bit for PCM, 8-bit for A-law.
internal fun wav(seconds: Int, format: Int = WAV_PCM): ByteArray {
    val rate = 8_000
    val frameBytes = if (format == WAV_PCM) 2 else 1
    val dataBytes = seconds * rate * frameBytes
    return ByteBuffer.allocate(44 + dataBytes).order(ByteOrder.LITTLE_ENDIAN)
        .put("RIFF".toByteArray()).putInt(36 + dataBytes).put("WAVE".toByteArray())
        .put("fmt ".toByteArray()).putInt(16)
        .putShort(format.toShort()).putShort(1).putInt(rate).putInt(rate * frameBytes)
        .putShort(frameBytes.toShort()).putShort((8 * frameBytes).toShort())
        .put("data".toByteArray()).putInt(dataBytes)
        .array()
}
