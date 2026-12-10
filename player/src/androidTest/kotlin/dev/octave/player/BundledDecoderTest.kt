package dev.octave.player

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.atomic.AtomicReference

private const val TIMEOUT_MS = 30_000L

/**
 * On a device with no decoder of its own for these formats, such as an emulator, the bundled decoder
 * plays them at another speed. Each file is two seconds of silent 5.1 sound, made with ffmpeg.
 */
@RunWith(AndroidJUnit4::class)
class BundledDecoderTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Test
    fun playsDolbyDigitalDtsAndTrueHdAtOtherSpeedsWithTheBundledDecoder() {
        listOf("ac3", "eac3", "dts", "truehd").forEach { format ->
            val player = onMain { VideoPlayer(context, OkHttpClient()) }
            onMain {
                player.load(Media(film("sound-$format.mkv")))
                player.setSpeed(1.5f)
            }

            waitUntil { player.state.phase == PlayerPhase.ENDED || player.state.failure != null }

            val ended = onMain { player.state }
            assertNull(format, ended.failure)
            assertEquals(format, 1.5f, ended.speed)
            assertTrue(format, ended.speedChangeable)
            assertEquals(format, SoundOutput.DECODED, ended.sound?.output)
            assertTrue("$format: ${ended.sound?.decoder}", ended.sound?.decoder.orEmpty().startsWith("ffmpeg"))
            onMain { player.release() }
        }
    }

    private fun film(name: String): String {
        val file = File(context.cacheDir, name)
        checkNotNull(javaClass.getResourceAsStream("/$name")).use { input -> file.outputStream().use(input::copyTo) }
        return Uri.fromFile(file).toString()
    }

    private fun <T> onMain(block: () -> T): T {
        val result = AtomicReference<T>()
        instrumentation.runOnMainSync { result.set(block()) }
        return result.get()
    }

    private fun waitUntil(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + TIMEOUT_MS
        while (!onMain(condition)) {
            assertTrue("timed out", System.currentTimeMillis() < deadline)
            Thread.sleep(50)
        }
    }
}
