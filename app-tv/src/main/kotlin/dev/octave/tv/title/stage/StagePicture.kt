package dev.octave.tv.title.stage

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import dev.octave.tv.pictures.Fetched
import dev.octave.tv.pictures.LARGEST_PICTURE_PIXELS
import dev.octave.tv.pictures.LocalPictureSource
import dev.octave.tv.pictures.Pictures
import dev.octave.tv.pictures.Turn
import dev.octave.tv.pictures.fetchPatiently
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.roundToInt

// Up to two full-size 1080p backdrops (~7 MB each), or three smaller ones.
private const val STAGE_CACHE_BYTES = 16 * 1024 * 1024
private const val STAGE_CACHE_MAX_ENTRIES = 3
private const val BYTES_PER_PIXEL = 4

// Where a wide picture is kept when it covers a stage of another shape: toward its trailing side, and its upper third.
private const val ACROSS = 0.66f
private const val DOWN = 0.35f

// A stage's picture as drawn, and its source, kept for reading the pixels under the words.
internal class StagePicture(val bitmap: Bitmap, val source: StageSource)

private data class StageKey(val server: String, val name: String, val width: Int, val height: Int, val rtl: Boolean)

private class KeptStage(val picture: StagePicture, val generation: Int)

// Small bounded LRU of decoded stage backdrops so returning to Home or reopening a title page
// shows the backdrop at once without re-reading and re-decoding a multi-megabyte bitmap.
internal object StagePictures {
    private val lock = Any()
    private val entries = LinkedHashMap<StageKey, KeptStage>(4, 0.75f, true)
    private var bytes = 0

    fun cached(server: String, name: String, width: Int, height: Int, rtl: Boolean): StagePicture? {
        val key = StageKey(server, name, width, height, rtl)
        val generation = Pictures.generation()
        return synchronized(lock) {
            val kept = entries[key] ?: return@synchronized null
            if (kept.generation != generation || kept.picture.bitmap.isRecycled) {
                entries.remove(key)
                bytes -= bitmapBytes(kept.picture.bitmap)
                return@synchronized null
            }
            kept.picture
        }
    }

    fun keep(
        server: String,
        name: String,
        width: Int,
        height: Int,
        rtl: Boolean,
        picture: StagePicture,
        startedGeneration: Int,
    ) {
        if (startedGeneration != Pictures.generation() || picture.bitmap.isRecycled) return
        val size = bitmapBytes(picture.bitmap)
        if (size <= 0 || size > STAGE_CACHE_BYTES) return
        val key = StageKey(server, name, width, height, rtl)
        synchronized(lock) {
            if (startedGeneration != Pictures.generation()) return
            entries.remove(key)?.let { bytes -= bitmapBytes(it.picture.bitmap) }
            entries[key] = KeptStage(picture, startedGeneration)
            bytes += size
            trim()
        }
    }

    // Clears every cached backdrop, as when signing out or switching servers.
    fun forgetAll() = synchronized(lock) {
        entries.clear()
        bytes = 0
    }

    private fun trim() {
        val iterator = entries.entries.iterator()
        while (iterator.hasNext() && (entries.size > STAGE_CACHE_MAX_ENTRIES || bytes > STAGE_CACHE_BYTES)) {
            val oldest = iterator.next()
            bytes -= bitmapBytes(oldest.value.picture.bitmap)
            iterator.remove()
        }
    }

    private fun bitmapBytes(bitmap: Bitmap): Int = bitmap.width * bitmap.height * BYTES_PER_PIXEL
}

// What a stage's wide picture came to: still loading, drawn, to be asked for again, or not to be had. The stage shows
// the poster while it waits to ask again, and for good where there is none to be had.
internal sealed interface StageLoad {
    data object Loading : StageLoad

    data object Later : StageLoad

    data object Failed : StageLoad

    // `late` where the server first said to try again, so something else stood in its place.
    class Shown(val picture: StagePicture, val late: Boolean) : StageLoad
}

// The stage's wide picture, cropped to cover `width` by `height` pixels and decoded from that part alone, off the main
// thread. Recent backdrops stay in [StagePictures]'s bounded LRU, cleared on sign-out or server change.
@Composable
internal fun rememberStagePicture(name: String, width: Int, height: Int, rtl: Boolean): StageLoad {
    val source = LocalPictureSource.current
    val loaded = remember(source.server, name, width, height, rtl) {
        val cached = StagePictures.cached(source.server, name, width, height, rtl)
        mutableStateOf<StageLoad>(cached?.let { StageLoad.Shown(it, late = false) } ?: StageLoad.Loading)
    }
    LaunchedEffect(source.server, name, width, height, rtl) {
        if (loaded.value is StageLoad.Shown) return@LaunchedEffect
        val startedGeneration = Pictures.generation()
        var late = false
        val fetched = fetchPatiently(source, name) {
            late = true
            loaded.value = StageLoad.Later
        }
        if (fetched !is Fetched.Bytes) {
            loaded.value = StageLoad.Failed
            return@LaunchedEffect
        }
        val refetch = suspend { (Pictures.fetchBytes(source, name) as? Fetched.Bytes)?.bytes }
        val picture = withContext(Dispatchers.Default) { decodeStagePicture(fetched.bytes, width, height, rtl, refetch) }
        if (picture != null) {
            StagePictures.keep(source.server, name, width, height, rtl, picture, startedGeneration)
        }
        loaded.value = picture?.let { StageLoad.Shown(it, late) } ?: StageLoad.Failed
    }
    return loaded.value
}

// The part of the picture the stage shows, stood upright as it says, halved while still at least twice its drawn
// size, then scaled to it. Right to left, the trailing side is the left. Anything that isn't a picture of a sensible
// size, or that the TV has no memory left for, draws nothing.
// `refetch` gives the bytes again when the scrim reads them a second time.
internal fun decodeStagePicture(
    bytes: ByteArray,
    width: Int,
    height: Int,
    rtl: Boolean,
    refetch: suspend () -> ByteArray?,
): StagePicture? = try {
    decodeCovering(bytes, width, height, rtl, refetch)
} catch (full: OutOfMemoryError) {
    null
}

private fun decodeCovering(
    bytes: ByteArray,
    width: Int,
    height: Int,
    rtl: Boolean,
    refetch: suspend () -> ByteArray?,
): StagePicture? {
    if (width <= 0 || height <= 0) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    if (bounds.outWidth.toLong() * bounds.outHeight > LARGEST_PICTURE_PIXELS) return null
    val turn = Turn.of(bytes)
    val (shownWidth, shownHeight) = turn.shown(bounds.outWidth, bounds.outHeight)
    val across = if (rtl) 1 - ACROSS else ACROSS
    val shownCrop = coverCrop(shownWidth, shownHeight, width, height, across)
    val crop = turn.stored(shownCrop, bounds.outWidth, bounds.outHeight)
    val (storedWidth, storedHeight) = turn.shown(width, height)
    val options = BitmapFactory.Options().apply { inSampleSize = sampleSize(crop, storedWidth, storedHeight) }
    val region = decodeRegion(bytes, crop, options) ?: return null
    val stored = StoredPicture(turn, bounds.outWidth, bounds.outHeight)
    return StagePicture(turn.upright(region, width, height), StageSource(bytes, refetch, stored, shownCrop, width, height))
}

// The source's rectangle that covers the stage's shape, kept at `across` and DOWN.
private fun coverCrop(sourceWidth: Int, sourceHeight: Int, width: Int, height: Int, across: Float): Rect {
    val scale = max(width.toFloat() / sourceWidth, height.toFloat() / sourceHeight)
    val cropWidth = (width / scale).roundToInt().coerceIn(1, sourceWidth)
    val cropHeight = (height / scale).roundToInt().coerceIn(1, sourceHeight)
    val left = ((sourceWidth - cropWidth) * across).roundToInt()
    val top = ((sourceHeight - cropHeight) * DOWN).roundToInt()
    return Rect(left, top, left + cropWidth, top + cropHeight)
}

private fun sampleSize(crop: Rect, width: Int, height: Int): Int {
    var size = 1
    while (crop.width() / (size * 2) >= width && crop.height() / (size * 2) >= height) {
        size *= 2
    }
    return size
}

private fun decodeRegion(bytes: ByteArray, crop: Rect, options: BitmapFactory.Options): Bitmap? {
    val decoder = try {
        newDecoder(bytes)
    } catch (unreadable: IOException) {
        return null
    }
    try {
        return decoder.decodeRegion(crop, options)
    } finally {
        decoder.recycle()
    }
}

internal fun newDecoder(bytes: ByteArray): BitmapRegionDecoder {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) return BitmapRegionDecoder.newInstance(bytes, 0, bytes.size)
    @Suppress("DEPRECATION")
    return BitmapRegionDecoder.newInstance(bytes, 0, bytes.size, false)
        ?: throw IOException("not a picture a region can be read from")
}
