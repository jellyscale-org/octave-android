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
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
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

// OkHttp sends at most five requests to one host at once. One place is held from the start of a fetch until its
// decode ends, so encoded bytes in memory stay bounded however many slots wait. Prefetches leave at least three places
// open for visible cards.
internal const val FETCH_AT_ONCE = 5
internal const val PREFETCH_AT_ONCE = 2
internal val DECODE_AT_ONCE = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)

// A server that says to try again is asked again after 1 second, then each time after twice as long, up to 16.
internal const val FIRST_RETRY_WAIT_MS = 1_000L
internal const val LONGEST_RETRY_WAIT_MS = 16_000L

// A picture still unanswered after this long shows its stand-in while the request keeps running behind it.
internal const val PICTURE_WAIT_BEFORE_CARD_MS = 10_000L

// A server that says to try again is asked again, each time after twice as long, until the caller is cancelled.
// `onLater` hears each time it says so.
internal suspend fun fetchPatiently(source: PictureSource, name: String, onLater: () -> Unit = {}): Fetched {
    var wait = FIRST_RETRY_WAIT_MS
    while (true) {
        val fetched = Pictures.fetchBytes(source, name)
        if (fetched != Fetched.Later) return fetched
        onLater()
        delay(wait)
        wait = (wait * 2).coerceAtMost(LONGEST_RETRY_WAIT_MS)
    }
}

// Prefetches the pictures named by `wanted`, cancelling only those that leave the window so moving focus along a row
// or grid never restarts downloads that are still wanted.
internal suspend fun prefetchWindow(source: PictureSource, wanted: Flow<Set<DrawnPicture>>) = coroutineScope {
    val running = HashMap<DrawnPicture, Job>()
    try {
        wanted.distinctUntilChanged().collect { next ->
            val iterator = running.entries.iterator()
            while (iterator.hasNext()) {
                val (picture, job) = iterator.next()
                if (picture !in next) {
                    job.cancel()
                    iterator.remove()
                }
            }
            for (picture in next) {
                if (picture in running) continue
                if (Pictures.cached(source.server, picture) != null) continue
                running[picture] = launch { Pictures.prefetch(source, picture) }
            }
        }
    } finally {
        running.values.forEach { it.cancel() }
    }
}

// One try at drawing a picture.
private sealed interface Attempt {
    class Drawn(val picture: ImageBitmap) : Attempt

    data object Retry : Attempt

    data object Later : Attempt

    data object Missing : Attempt

    data object Undecodable : Attempt
}

// A picture of one server: two servers can give their pictures the same name, and one server's picture is never
// drawn for another's title.
private data class OfServer(val server: String, val picture: DrawnPicture)

// Pictures, each decoded at the size it is drawn and never larger, its shape kept, off the main thread, and kept
// while there is room.
object Pictures {
    private class CachedSize(val key: OfServer, val width: Int, val height: Int)

    private val byName = HashMap<Pair<String, String>, MutableList<CachedSize>>()
    private val onForget = ArrayList<() -> Unit>()

    private val cache = object : LruCache<OfServer, ImageBitmap>(CACHE_BYTES) {
        override fun sizeOf(key: OfServer, value: ImageBitmap) = value.width * value.height * BYTES_PER_PIXEL

        override fun entryRemoved(evicted: Boolean, key: OfServer, oldValue: ImageBitmap, newValue: ImageBitmap?) {
            if (newValue != null) return
            val nameKey = key.server to key.picture.name
            byName[nameKey]?.let { entries ->
                entries.removeAll { it.key == key }
                if (entries.isEmpty()) byName.remove(nameKey)
            }
        }
    }

    private val places = PictureSlots(FETCH_AT_ONCE, PREFETCH_AT_ONCE)
    private val decodePlaces = Semaphore(DECODE_AT_ONCE)

    // Each picture being decoded, and how many want it: a second slot decoding the same picture waits for the first.
    private class Wanted {
        val turn = Mutex()
        var wanting = 0
    }

    private val wanted = HashMap<OfServer, Wanted>()

    // Where pictures are fetched and decoded: off the main thread. Tests inject their own context.
    internal var decodeContext: CoroutineContext = Dispatchers.IO

    // How many times every picture was forgotten: a picture fetched before the latest time is not kept.
    @Volatile
    private var forgotten = 0

    internal fun generation(): Int = forgotten

    internal fun onForget(clear: () -> Unit) = synchronized(cache) {
        onForget.add(clear)
    }

    internal suspend fun awaitVisibleIdle() = places.awaitVisibleIdle()

    // Promotes an already-queued picture load to focused priority when focus lands on its card.
    internal fun promote(server: String, picture: DrawnPicture) {
        PictureFetches.promote(server, picture.name, pictureWidthTier(picture.width), places, PicturePriority.Focused)
    }

    internal suspend fun fetchBytes(
        source: PictureSource,
        name: String,
        widthTier: Int? = null,
        priority: PicturePriority = PicturePriority.Visible,
    ): Fetched = withFetchedBytes(source, name, widthTier = widthTier, priority = priority) { it ?: Fetched.Missing }

    // Joins or starts the flight before taking a place, so queued visible loads keep in-flight prefetches alive and
    // run off the main thread through [decodeContext]. Waits for any ahead-of-selection download before acquiring a
    // slot, and holds the flight's place until `use` returns.
    internal suspend fun <T> withFetchedBytes(
        source: PictureSource,
        name: String,
        widthTier: Int? = null,
        priority: PicturePriority = PicturePriority.Visible,
        alreadyCached: () -> Boolean = { false },
        use: suspend (Fetched?) -> T,
    ): T = PictureFetches.withFetched(
        server = source.server,
        name = name,
        context = decodeContext,
        places = places,
        widthTier = widthTier,
        priority = priority,
        alreadyCached = alreadyCached,
        awaitReady = { source.awaitReady(name) },
        fetch = { source.fetchReady(name, widthTier) },
        use = use,
    )

    // Runs a decode inside the shared decode limit on [decodeContext].
    internal suspend fun <T> withDecodePlace(block: () -> T): T = decodePlaces.withPermit {
        withContext(decodeContext) { block() }
    }

    // Exact match first, otherwise the smallest cached bitmap of the same server and name that is at
    // least as large as `picture` and within twice its size on each side.
    fun cached(server: String, picture: DrawnPicture): ImageBitmap? = synchronized(cache) {
        cache.get(OfServer(server, picture))?.let { return it }
        val entries = byName[server to picture.name] ?: return null
        val maxWidth = picture.width * 2
        val maxHeight = picture.height * 2
        var best: CachedSize? = null
        var bestArea = Long.MAX_VALUE
        for (entry in entries) {
            if (entry.width < picture.width || entry.height < picture.height) continue
            if (entry.width > maxWidth || entry.height > maxHeight) continue
            val area = entry.width.toLong() * entry.height
            if (area < bestArea) {
                best = entry
                bestArea = area
            }
        }
        best?.let { cache.get(it.key) }
    }

    // Every decoded picture, dependent cache, and registered flight is forgotten, as when the server they came from
    // is no longer signed in.
    fun forgetAll() {
        synchronized(cache) {
            forgotten++
            cache.evictAll()
            byName.clear()
            onForget.forEach { it() }
        }
        PictureFetches.forgetAll()
    }

    private fun keep(ofServer: OfServer, drawn: ImageBitmap, fetchedAfter: Int) = synchronized(cache) {
        if (fetchedAfter != forgotten) return@synchronized
        cache.put(ofServer, drawn)
        val entries = byName.getOrPut(ofServer.server to ofServer.picture.name) { ArrayList(2) }
        entries.removeAll { it.key == ofServer }
        entries.add(CachedSize(ofServer, drawn.width, drawn.height))
    }

    // Asked again for as long as the picture is wanted while the source says to try later, never shown as no
    // picture. Cancelling the caller stops the fetch once no other waiter remains. `onLater` hears when the server
    // asks to try again so the slot can show its stand-in while retries continue.
    suspend fun load(
        source: PictureSource,
        picture: DrawnPicture,
        focused: Boolean = false,
        onLater: () -> Unit = {},
    ): ImageBitmap? {
        val ofServer = OfServer(source.server, picture)
        cached(source.server, picture)?.let { return it }
        val priority = if (focused) PicturePriority.Focused else PicturePriority.Visible
        return fetchAndDecode(source, ofServer, priority, onLater)
    }

    // Warms a picture in memory ahead of scrolling without retrying on server backoff.
    suspend fun prefetch(source: PictureSource, picture: DrawnPicture) {
        if (picture.width <= 0 || picture.height <= 0) return
        val ofServer = OfServer(source.server, picture)
        if (cached(source.server, picture) != null) return
        attempt(source, ofServer, priority = PicturePriority.Prefetch)
    }

    private suspend fun <T> oneAtATime(ofServer: OfServer, load: suspend () -> T): T {
        val entry = synchronized(wanted) { wanted.getOrPut(ofServer, ::Wanted).also { it.wanting++ } }
        try {
            return entry.turn.withLock { load() }
        } finally {
            synchronized(wanted) { if (--entry.wanting == 0) wanted.remove(ofServer) }
        }
    }

    private suspend fun fetchAndDecode(
        source: PictureSource,
        ofServer: OfServer,
        priority: PicturePriority,
        onLater: () -> Unit = {},
    ): ImageBitmap? {
        var wait = FIRST_RETRY_WAIT_MS
        while (true) {
            cached(source.server, ofServer.picture)?.let { return it }
            when (val attempt = attempt(source, ofServer, priority = priority)) {
                is Attempt.Drawn -> return attempt.picture
                Attempt.Retry -> continue
                Attempt.Missing, Attempt.Undecodable -> return null
                Attempt.Later -> {
                    onLater()
                    delay(wait)
                }
            }
            wait = (wait * 2).coerceAtMost(LONGEST_RETRY_WAIT_MS)
        }
    }

    // Fetches and decodes under the flight's place so encoded bytes stay bounded; `oneAtATime` guards only the decode
    // so a visible load always joins an in-flight prefetch download immediately. Falls back once to the original when
    // sized bytes cannot be decoded.
    private suspend fun attempt(
        source: PictureSource,
        ofServer: OfServer,
        priority: PicturePriority,
        widthTier: Int? = pictureWidthTier(ofServer.picture.width),
    ): Attempt {
        val fetchedAfter = forgotten
        val result = withFetchedBytes(
            source = source,
            name = ofServer.picture.name,
            widthTier = widthTier,
            priority = priority,
            alreadyCached = { cached(source.server, ofServer.picture) != null },
        ) { fetched ->
            when (fetched) {
                null -> cached(source.server, ofServer.picture)?.let(Attempt::Drawn) ?: Attempt.Retry
                is Fetched.Bytes -> oneAtATime(ofServer) {
                    cached(source.server, ofServer.picture)?.let(Attempt::Drawn)
                        ?: withDecodePlace { decode(fetched.bytes, ofServer.picture) }
                            ?.also { keep(ofServer, it, fetchedAfter) }
                            ?.let(Attempt::Drawn)
                        ?: Attempt.Undecodable
                }
                Fetched.Later -> Attempt.Later
                Fetched.Missing -> Attempt.Missing
            }
        }
        if (result == Attempt.Undecodable && widthTier != null) {
            source.markSizedFailed(ofServer.picture.name, widthTier)
            return attempt(source, ofServer, priority, widthTier = null)
        }
        return result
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
fun rememberPicture(
    picture: DrawnPicture?,
    focused: Boolean = false,
): ImageBitmap? = (rememberPictureState(picture, focused) as? PictureState.Shown)?.picture

// Where a picture's slot stands: waiting for it, showing it, or without it, for none named or none to be had, so the
// slot can show what stands in for it.
sealed interface PictureState {
    data object Loading : PictureState

    data class Shown(val picture: ImageBitmap) : PictureState

    data object Missing : PictureState
}

@Composable
fun rememberPictureState(picture: DrawnPicture?, focused: Boolean = false): PictureState {
    val source = LocalPictureSource.current
    // Keyed by the server and the picture, so a slot never shows the picture it showed before for a frame, nor one
    // server's picture for another's title.
    val state = remember(source.server, picture) { mutableStateOf(startingState(source.server, picture)) }
    LaunchedEffect(source.server, picture) {
        if (picture == null || state.value != PictureState.Loading) return@LaunchedEffect
        // If no answer arrives within 10 seconds, show the stand-in while the load keeps running behind it.
        val waitTimer = launch {
            delay(PICTURE_WAIT_BEFORE_CARD_MS)
            if (state.value == PictureState.Loading) state.value = PictureState.Missing
        }
        val loaded = try {
            Pictures.load(
                source,
                picture,
                focused,
                onLater = {
                    waitTimer.cancel()
                    if (state.value == PictureState.Loading) state.value = PictureState.Missing
                },
            )
        } finally {
            waitTimer.cancel()
        }
        state.value = loaded?.let { PictureState.Shown(it) } ?: PictureState.Missing
    }
    LaunchedEffect(source.server, picture, focused) {
        if (focused && picture != null && state.value !is PictureState.Shown) {
            Pictures.promote(source.server, picture)
        }
    }
    return state.value
}

private fun startingState(server: String, picture: DrawnPicture?): PictureState {
    if (picture == null) return PictureState.Missing
    return Pictures.cached(server, picture)?.let { PictureState.Shown(it) } ?: PictureState.Loading
}
