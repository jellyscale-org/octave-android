package dev.octave.tv.title.stage

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ColorSpace
import android.graphics.Rect
import android.os.Build
import androidx.core.graphics.createBitmap
import java.io.IOException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.math.min

// Rows read at a time: 64 rows of a 3,840-pixel-wide picture are 0.98 MB.
internal const val STRIP_ROWS = 64

// The source's pixels under each box, read at their own size, one strip of rows at a time through one reused bitmap,
// never the whole picture and never shrunk first. Null when the picture can't be read, or when the read ends after
// `deadline` (on `clock`, System.nanoTime): a late answer is never used. Leaving the page cancels the read between
// strips.
internal suspend fun readBrightest(
    bytes: ByteArray,
    boxes: List<SourceBox>,
    deadline: Long,
    clock: () -> Long = System::nanoTime,
): BrightestUnder? {
    val brightest = BrightestUnder(boxes)
    val around = brightest.around ?: return brightest
    val decoder = try {
        newDecoder(bytes)
    } catch (unreadable: IOException) {
        return null
    }
    val width = around.right - around.left
    var strip: Bitmap? = null
    try {
        strip = createBitmap(width, min(STRIP_ROWS, around.bottom - around.top))
        val options = stripOptions(strip)
        val pixels = IntArray(width * strip.height)
        for (top in around.top until around.bottom step STRIP_ROWS) {
            currentCoroutineContext().ensureActive()
            if (clock() > deadline) return null
            val rows = min(STRIP_ROWS, around.bottom - top)
            val decoded = decoder.decodeRegion(Rect(around.left, top, around.right, top + rows), options) ?: return null
            // Where the reused bitmap is refused, the strip comes in a bitmap of its own.
            decoded.getPixels(pixels, 0, width, 0, 0, width, rows)
            if (decoded !== strip) decoded.recycle()
            brightest.fold(pixels, around.left, top, width, rows)
        }
        if (clock() > deadline) return null
        return brightest
    } catch (refused: IllegalArgumentException) {
        return null
    } catch (full: OutOfMemoryError) {
        return null
    } finally {
        strip?.recycle()
        decoder.recycle()
    }
}

private fun stripOptions(strip: Bitmap) = BitmapFactory.Options().apply {
    inSampleSize = 1
    inMutable = true
    inBitmap = strip
    inPreferredConfig = Bitmap.Config.ARGB_8888
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        inPreferredColorSpace = ColorSpace.get(ColorSpace.Named.SRGB)
    }
}
