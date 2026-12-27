package dev.octave.tv.pictures

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext
import kotlin.math.roundToInt

// More than every picture Home draws at once, at the sizes it draws them.
private const val CACHE_BYTES = 16 * 1024 * 1024
private const val BYTES_PER_PIXEL = 4

// A picture with more pixels than this is not drawn: a few compressed bytes can name billions of pixels, and every row
// is read to decode even a small copy. It is larger than an 8K picture (33 megapixels), far past any poster.
internal const val LARGEST_PICTURE_PIXELS = 40_000_000L

// How many pictures are fetched and decoded at once, so their bytes in memory stay bounded. A picture no longer
// wanted, its slot gone from the screen, gives its place up at once.
private const val AT_ONCE = 3

// A server that says to try again is asked again after 1 second, then each time after twice as long, up to 16.
internal const val FIRST_RETRY_WAIT_MS = 1_000L
internal const val LONGEST_RETRY_WAIT_MS = 16_000L

// A server that says to try again is asked again, each time after twice as long, until the caller is cancelled.
// `onLater` hears each time it says so.
internal suspend fun fetchPatiently(source: PictureSource, name: String, onLater: () -> Unit = {}): Fetched {
    var wait = FIRST_RETRY_WAIT_MS
    while (true) {
        val fetched = source.fetch(name)
        if (fetched != Fetched.Later) return fetched
        onLater()
        delay(wait)
        wait = (wait * 2).coerceAtMost(LONGEST_RETRY_WAIT_MS)
    }
}

// One try at drawing a picture.
private sealed interface Attempt {
    class Drawn(val picture: ImageBitmap) : Attempt

    data object Later : Attempt

    data object Missing : Attempt
}

// A picture of one server: two servers can give their pictures the same name, and one server's picture is never
// drawn for another's title.
private data class OfServer(val server: String, val picture: DrawnPicture)

// Pictures, each decoded at the size it is drawn and never larger, its shape kept, off the main thread, and kept
// while there is room.
object Pictures {
    private val cache = object : LruCache<OfServer, ImageBitmap>(CACHE_BYTES) {
        override fun sizeOf(key: OfServer, value: ImageBitmap) = value.width * value.height * BYTES_PER_PIXEL
    }

    private val places = Semaphore(AT_ONCE)

    // Each picture being loaded, and how many want it: a second slot drawing the same picture waits for the first.
    private class Wanted {
        val turn = Mutex()
        var wanting = 0
    }

    private val wanted = HashMap<OfServer, Wanted>()

    // Where pictures are decoded: off the main thread. Tests decode where they ask, to draw each frame alike.
    internal var decodeContext: CoroutineContext = Dispatchers.IO

    // How many times every picture was forgotten: a picture fetched before the latest time is not kept.
    private var forgotten = 0

    fun cached(server: String, picture: DrawnPicture): ImageBitmap? = cache.get(OfServer(server, picture))

    // Every decoded picture is forgotten, as when the server they came from is no longer the one signed in.
    fun forgetAll() = synchronized(cache) {
        forgotten++
        cache.evictAll()
    }

    private fun keep(ofServer: OfServer, drawn: ImageBitmap, fetchedAfter: Int) = synchronized(cache) {
        if (fetchedAfter == forgotten) cache.put(ofServer, drawn)
    }

    // Asked again for as long as the picture is wanted while the source says to try later, never shown as no
    // picture. Cancelling the caller stops the fetch.
    suspend fun load(source: PictureSource, picture: DrawnPicture): ImageBitmap? {
        val ofServer = OfServer(source.server, picture)
        cached(source.server, picture)?.let { return it }
        return oneAtATime(ofServer) { cache.get(ofServer) ?: fetchAndDecode(source, ofServer) }
    }

    private suspend fun <T> oneAtATime(ofServer: OfServer, load: suspend () -> T): T {
        val entry = synchronized(wanted) { wanted.getOrPut(ofServer, ::Wanted).also { it.wanting++ } }
        try {
            return entry.turn.withLock { load() }
        } finally {
            synchronized(wanted) { if (--entry.wanting == 0) wanted.remove(ofServer) }
        }
    }

    private suspend fun fetchAndDecode(source: PictureSource, ofServer: OfServer): ImageBitmap? {
        var wait = FIRST_RETRY_WAIT_MS
        while (true) {
            val fetchedAfter = synchronized(cache) { forgotten }
            when (val attempt = places.withPermit { attempt(source, ofServer.picture) }) {
                is Attempt.Drawn -> return attempt.picture.also { keep(ofServer, it, fetchedAfter) }
                Attempt.Missing -> return null
                Attempt.Later -> delay(wait)
            }
            wait = (wait * 2).coerceAtMost(LONGEST_RETRY_WAIT_MS)
        }
    }

    private suspend fun attempt(source: PictureSource, picture: DrawnPicture): Attempt =
        withContext(decodeContext) {
            when (val fetched = source.fetch(picture.name)) {
                is Fetched.Bytes -> decode(fetched.bytes, picture)?.let(Attempt::Drawn) ?: Attempt.Missing
                Fetched.Later -> Attempt.Later
                Fetched.Missing -> Attempt.Missing
            }
        }

    // Anything that isn't a picture of a sensible size, or that the TV has no memory left to decode, draws nothing,
    // leaving the slot's placeholder tone.
    private fun decode(bytes: ByteArray, picture: DrawnPicture): ImageBitmap? = try {
        decoded(bytes, picture)?.asImageBitmap()
    } catch (full: OutOfMemoryError) {
        null
    }

    private fun decoded(bytes: ByteArray, picture: DrawnPicture): Bitmap? {
        if (picture.width <= 0 || picture.height <= 0) return null
        val stored = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, stored)
        if (stored.outWidth <= 0 || stored.outHeight <= 0) return null
        if (stored.outWidth.toLong() * stored.outHeight > LARGEST_PICTURE_PIXELS) return null
        val turn = Turn.of(bytes)
        val (width, height) = fitted(turn.shown(stored.outWidth, stored.outHeight), picture)
        // Halved to no more than twice the fitted size each way, whatever the picture's shape, before it is decoded.
        val (storedWidth, storedHeight) = turn.shown(width, height)
        val options = BitmapFactory.Options().apply { inSampleSize = sampleSize(stored, storedWidth, storedHeight) }
        val sampled = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return null
        return turn.upright(sampled, width, height)
    }

    // The largest the picture is inside its slot, its shape kept: a picture of another shape is never stretched.
    private fun fitted(shown: Pair<Int, Int>, picture: DrawnPicture): Pair<Int, Int> {
        val (shownWidth, shownHeight) = shown
        val scale = minOf(picture.width.toFloat() / shownWidth, picture.height.toFloat() / shownHeight)
        val width = (shownWidth * scale).roundToInt().coerceIn(1, picture.width)
        val height = (shownHeight * scale).roundToInt().coerceIn(1, picture.height)
        return width to height
    }

    // The largest halving that still leaves the picture at least as large as it is drawn.
    private fun sampleSize(stored: BitmapFactory.Options, width: Int, height: Int): Int {
        var size = 1
        while (stored.outWidth / (size * 2) >= width && stored.outHeight / (size * 2) >= height) {
            size *= 2
        }
        return size
    }
}

// The picture once decoded; null until then, or for no picture.
@Composable
fun rememberPicture(picture: DrawnPicture?): ImageBitmap? = (rememberPictureState(picture) as? PictureState.Shown)?.picture

// Where a picture's slot stands: waiting for it, showing it, or without it, for none named or none to be had, so the
// slot can show what stands in for it.
sealed interface PictureState {
    data object Loading : PictureState

    data class Shown(val picture: ImageBitmap) : PictureState

    data object Missing : PictureState
}

@Composable
fun rememberPictureState(picture: DrawnPicture?): PictureState {
    val source = LocalPictureSource.current
    // Keyed by the server and the picture, so a slot never shows the picture it showed before for a frame, nor one
    // server's picture for another's title.
    val state = remember(source.server, picture) { mutableStateOf(startingState(source.server, picture)) }
    LaunchedEffect(source.server, picture) {
        if (picture == null || state.value != PictureState.Loading) return@LaunchedEffect
        state.value = Pictures.load(source, picture)?.let { PictureState.Shown(it) } ?: PictureState.Missing
    }
    return state.value
}

private fun startingState(server: String, picture: DrawnPicture?): PictureState {
    if (picture == null) return PictureState.Missing
    return Pictures.cached(server, picture)?.let { PictureState.Shown(it) } ?: PictureState.Loading
}
