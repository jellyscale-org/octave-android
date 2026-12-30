package dev.octave.tv.pictures

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.RectF
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayInputStream
import kotlin.math.roundToInt

// How a picture is turned and mirrored to stand upright, as its EXIF orientation says. The server sends a poster as
// stored, its orientation kept, and a camera's picture is often stored on its side.
internal class Turn private constructor(private val degrees: Float, private val mirrored: Boolean) {
    private val sideways get() = degrees == QUARTER || degrees == -QUARTER

    // A width and height as they are once turned.
    fun shown(width: Int, height: Int): Pair<Int, Int> = if (sideways) height to width else width to height

    fun matrix(): Matrix = Matrix().apply {
        setRotate(degrees)
        if (mirrored) postScale(-1f, 1f)
    }

    // A rectangle of the picture as it stands, as the same pixels where the picture is stored.
    fun stored(shown: Rect, storedWidth: Int, storedHeight: Int): Rect {
        val standing = matrix()
        val whole = RectF(0f, 0f, storedWidth.toFloat(), storedHeight.toFloat()).also { standing.mapRect(it) }
        standing.postTranslate(-whole.left, -whole.top)
        val back = Matrix().also { standing.invert(it) }
        val area = RectF(shown).also { back.mapRect(it) }
        return Rect(
            area.left.roundToInt().coerceIn(0, storedWidth),
            area.top.roundToInt().coerceIn(0, storedHeight),
            area.right.roundToInt().coerceIn(0, storedWidth),
            area.bottom.roundToInt().coerceIn(0, storedHeight),
        )
    }

    // Turned upright, then scaled to the size it is drawn, in one step. Returns the decoded bitmap
    // directly when no rotation, mirroring, or scaling is needed.
    fun upright(decoded: Bitmap, width: Int, height: Int): Bitmap {
        if (degrees == 0f && !mirrored && decoded.width == width && decoded.height == height) return decoded
        val (turnedWidth, turnedHeight) = shown(decoded.width, decoded.height)
        val scaling = matrix().apply { postScale(width.toFloat() / turnedWidth, height.toFloat() / turnedHeight) }
        val drawn = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, scaling, true)
        if (drawn !== decoded) decoded.recycle()
        return drawn
    }

    companion object {
        private const val QUARTER = 90f
        private const val HALF = 180f
        private val UPRIGHT = Turn(0f, mirrored = false)

        fun of(bytes: ByteArray): Turn {
            val orientation = try {
                ExifInterface(ByteArrayInputStream(bytes))
                    .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            } catch (unreadable: Exception) {
                // An orientation that can't be read leaves the picture as stored, whatever ExifInterface throws.
                ExifInterface.ORIENTATION_NORMAL
            }
            return when (orientation) {
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> Turn(0f, mirrored = true)
                ExifInterface.ORIENTATION_ROTATE_180 -> Turn(HALF, mirrored = false)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> Turn(HALF, mirrored = true)
                ExifInterface.ORIENTATION_TRANSPOSE -> Turn(QUARTER, mirrored = true)
                ExifInterface.ORIENTATION_ROTATE_90 -> Turn(QUARTER, mirrored = false)
                ExifInterface.ORIENTATION_TRANSVERSE -> Turn(-QUARTER, mirrored = true)
                ExifInterface.ORIENTATION_ROTATE_270 -> Turn(-QUARTER, mirrored = false)
                else -> UPRIGHT
            }
        }
    }
}
