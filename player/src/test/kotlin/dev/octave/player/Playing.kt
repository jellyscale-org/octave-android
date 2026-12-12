package dev.octave.player

import android.os.Looper
import org.junit.Assert.assertTrue
import org.robolectric.Shadows.shadowOf
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Duration

internal const val WAV_PCM = 1
internal const val WAV_A_LAW = 6

// The player reports on the main looper, whose clock moves only when the test moves it. A test playing a
// film longer than the default wait extends it: under load the film can take longer than realtime to play.
internal fun waitUntil(player: VideoPlayer, timeoutSeconds: Long = 30, condition: () -> Boolean) {
    val deadline = System.nanoTime() + Duration.ofSeconds(timeoutSeconds).toNanos()
    while (!condition()) {
        assertTrue("timed out in ${player.state}", System.nanoTime() < deadline)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10))
        Thread.sleep(1)
    }
}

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
