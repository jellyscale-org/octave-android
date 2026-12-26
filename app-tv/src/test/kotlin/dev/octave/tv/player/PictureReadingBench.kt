package dev.octave.tv.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import dev.octave.contract.decodeBitmapCueManifest
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

internal const val PART_MS = 300_000L
internal val BITMAP = File("../spec/contract/fixtures/subtitles/bitmap")

// A track being read in virtual time from a server that answers with the published examples, after the time a test
// gives it.
@OptIn(ExperimentalCoroutinesApi::class)
abstract class PictureReadingBench {
    internal var place by mutableLongStateOf(0L)

    // A server that has read every part unless a test says otherwise.
    internal class Server(private val clock: () -> Long, film: String = "hd") : PictureSource {
        private val folder = BITMAP.resolve(film)
        private val whole = decodeBitmapCueManifest(folder.resolve("manifest.json").readText())
        val asked = mutableListOf<String>()
        val stopped = mutableListOf<String>()
        val times = mutableListOf<Long>()

        // The parts read so far, where the server hasn't read all.
        var read: Set<Int>? = null

        // An answer in place of the server's own, by what is asked for: "list", or the part's number.
        var instead: (String) -> PictureAnswer? = { null }

        // What never answers, so that its request runs out.
        var silent: Set<String> = emptySet()

        // How long each answer takes.
        var takesMs = 0L

        val packsAsked get() = asked.filter { it != "list" }

        private fun packFile(window: Int): ByteArray = folder.resolve("windows/$window.pack").readBytes()

        override suspend fun cues() = answer("list") {
            val done = read
            val listed = if (done == null) whole else whole.copy(
                complete = false,
                readyWindows = done.sorted(),
                cues = whole.cues.filter { it.window in done },
            )
            PictureAnswer.Cues(checkNotNull(pictureCuesOf(listed)))
        }

        override suspend fun pack(window: Int) = answer("$window") {
            if (read?.contains(window) == false) PictureAnswer.Reading(1_000) else PictureAnswer.Pack(window, packFile(window))
        }

        private suspend fun answer(name: String, own: () -> PictureAnswer): PictureAnswer {
            asked += name
            times += clock()
            if (name in silent) {
                try {
                    delay(7_000)
                } catch (stop: CancellationException) {
                    stopped += name
                    throw stop
                }
                return PictureAnswer.Failed
            }
            delay(takesMs)
            return instead(name) ?: own()
        }
    }

    // Runs `test` with a track being read from `server`, the film at `startMs`.
    internal fun reading(
        startMs: Long = 0,
        shiftMs: Long = 0,
        film: String = "hd",
        server: Server.() -> Unit = {},
        test: suspend TestScope.(PictureReading, Server, Deferred<PicturesEnd>) -> Unit,
    ) = runTest {
        val written = Channel<Unit>(Channel.CONFLATED)
        val observer = Snapshot.registerGlobalWriteObserver { written.trySend(Unit) }
        backgroundScope.launch { for (write in written) Snapshot.sendApplyNotifications() }
        try {
            place = startMs
            val from = Server({ currentTime }, film).apply(server)
            val reading = PictureReading(from, shiftMs) { place }
            val end = async { reading.follow() }
            runCurrent()
            test(reading, from, end)
            end.cancel()
        } finally {
            observer.dispose()
        }
    }

    internal fun TestScope.seek(ms: Long) {
        place = ms
        runCurrent()
    }

    internal fun PictureReading.startsDrawn() = drawn?.cues.orEmpty().map { it.startMs }
}
