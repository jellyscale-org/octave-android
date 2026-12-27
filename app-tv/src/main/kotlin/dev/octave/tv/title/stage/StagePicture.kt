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
import dev.octave.tv.pictures.Turn
import dev.octave.tv.pictures.fetchPatiently
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.roundToInt

// Where a wide picture is kept when it covers a stage of another shape: toward its trailing side, and its upper third.
private const val ACROSS = 0.66f
private const val DOWN = 0.35f

// A stage's picture as drawn, and its source, kept for reading the pixels under the words.
internal class StagePicture(val bitmap: Bitmap, val source: StageSource)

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
// thread. Held by the page that shows it, never by the posters' cache, and let go when the page closes, its encoded
// bytes once the scrim has read them.
@Composable
internal fun rememberStagePicture(name: String, width: Int, height: Int, rtl: Boolean): StageLoad {
    val source = LocalPictureSource.current
    val loaded = remember(name, width, height, rtl) { mutableStateOf<StageLoad>(StageLoad.Loading) }
    LaunchedEffect(name, width, height, rtl) {
        var late = false
        val fetched = fetchPatiently(source, name) {
            late = true
            loaded.value = StageLoad.Later
        }
        if (fetched !is Fetched.Bytes) {
            loaded.value = StageLoad.Failed
            return@LaunchedEffect
        }
        val refetch = suspend { (source.fetch(name) as? Fetched.Bytes)?.bytes }
        val picture = withContext(Dispatchers.Default) { decodeStagePicture(fetched.bytes, width, height, rtl, refetch) }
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
