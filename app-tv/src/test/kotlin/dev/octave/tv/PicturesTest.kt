package dev.octave.tv

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.exifinterface.media.ExifInterface
import dev.octave.tv.pictures.DrawnPicture
import dev.octave.tv.pictures.Fetched
import dev.octave.tv.pictures.PictureSource
import dev.octave.tv.pictures.Pictures
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.util.zip.CRC32
import java.util.zip.DeflaterOutputStream
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// How a picture a library names is fetched and decoded for the slot that draws it. Each test names its own pictures:
// decoded ones are kept.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class PicturesTest {
    @Before
    fun inStep() = drawPicturesInStep()

    @After
    fun restore() = restorePictureDispatchers()

    @Test
    fun aPictureIsDecodedAtTheSizeItIsDrawn() = runBlocking {
        val source = PictureSource { Fetched.Bytes(png(2000, 3000)) }

        val drawn = Pictures.load(source, DrawnPicture("large", 216, 324))

        assertEquals(216 to 324, drawn?.let { it.width to it.height })
    }

    @Test
    fun tooBusyIsAskedAgainUntilThePictureIsSent() = runBlocking {
        val asked = AtomicInteger()
        val source = PictureSource { if (asked.incrementAndGet() <= 2) Fetched.Later else Fetched.Bytes(png(200, 300)) }

        val drawn = Pictures.load(source, DrawnPicture("busy", 200, 300))

        assertEquals(3, asked.get())
        assertEquals(200, drawn?.width)
    }

    // A picture of another shape is drawn whole inside its slot, never stretched to it.
    @Test
    fun aPictureOfAnotherShapeKeepsItsShape() = runBlocking {
        val square = PictureSource { Fetched.Bytes(png(600, 600)) }
        val tall = PictureSource { Fetched.Bytes(png(100, 20_000)) }

        val drawnSquare = Pictures.load(square, DrawnPicture("square", 200, 300))
        val drawnTall = Pictures.load(tall, DrawnPicture("tall", 100, 150))

        assertEquals(200 to 200, drawnSquare?.let { it.width to it.height })
        assertEquals(1 to 150, drawnTall?.let { it.width to it.height })
    }

    @Test
    fun whatIsNotAPictureIsNotDrawn() = runBlocking {
        val source = PictureSource { Fetched.Bytes("<html>not a picture</html>".toByteArray()) }

        assertNull(Pictures.load(source, DrawnPicture("words", 200, 300)))
    }

    // A picture whose bytes stop partway, or turn to noise after its header, leaves the placeholder.
    @Test
    fun aBrokenPictureIsNotDrawn() = runBlocking {
        val whole = jpeg(400, 600)
        val cut = PictureSource { Fetched.Bytes(whole.copyOf(64)) }
        val noise = PictureSource { Fetched.Bytes(whole.copyOf(32) + ByteArray(4_096) { it.toByte() }) }

        assertNull(Pictures.load(cut, DrawnPicture("cut", 200, 300)))
        assertNull(Pictures.load(noise, DrawnPicture("noise", 200, 300)))
    }

    // A wide picture with a red top-left corner, stored turned or mirrored as each EXIF orientation says, stands as
    // it was taken: its shape, and where the red corner lands, follow the orientation.
    @Test
    fun aPictureStandsAsItsOrientationSays() = runBlocking {
        val expected = mapOf(
            ExifInterface.ORIENTATION_NORMAL to ("wide" to "top left"),
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL to ("wide" to "top right"),
            ExifInterface.ORIENTATION_ROTATE_180 to ("wide" to "bottom right"),
            ExifInterface.ORIENTATION_FLIP_VERTICAL to ("wide" to "bottom left"),
            ExifInterface.ORIENTATION_TRANSPOSE to ("tall" to "top left"),
            ExifInterface.ORIENTATION_ROTATE_90 to ("tall" to "top right"),
            ExifInterface.ORIENTATION_TRANSVERSE to ("tall" to "bottom right"),
            ExifInterface.ORIENTATION_ROTATE_270 to ("tall" to "bottom left"),
        )

        val drawn = expected.keys.associateWith { orientation ->
            val source = PictureSource { Fetched.Bytes(jpeg(60, 30, orientation, redCorner = true)) }
            val picture = checkNotNull(Pictures.load(source, DrawnPicture("turned-$orientation", 60, 60)))
            shapeOf(picture.asAndroidBitmap()) to redCornerOf(picture.asAndroidBitmap())
        }

        assertEquals(expected, drawn)
    }

    // A few kilobytes can name tens of millions of pixels, every row of which is read to decode it: it is not drawn.
    @Test
    fun aPictureWithTooManyPixelsIsNotDrawn() = runBlocking {
        val thin = thinPng(100_000, 500)
        val source = PictureSource { Fetched.Bytes(thin) }

        assertTrue("${thin.size} bytes", thin.size < 64 * 1024)
        assertNull(Pictures.load(source, DrawnPicture("thin", 300, 200)))
    }
}

internal fun shapeOf(drawn: Bitmap): String = if (drawn.width > drawn.height) "wide" else "tall"

// The one corner drawn red, looked at a few pixels in.
internal fun redCornerOf(drawn: Bitmap): String {
    val inset = 4
    val right = drawn.width - 1 - inset
    val bottom = drawn.height - 1 - inset
    val corners = mapOf(
        "top left" to (inset to inset),
        "top right" to (right to inset),
        "bottom right" to (right to bottom),
        "bottom left" to (inset to bottom),
    )
    val red = corners.filterValues { (x, y) -> isRed(drawn.getPixel(x, y)) }.keys
    return red.singleOrNull() ?: "red at $red"
}

private fun isRed(pixel: Int): Boolean = Color.red(pixel) > 180 && Color.green(pixel) < 100 && Color.blue(pixel) < 100

private fun png(width: Int, height: Int): ByteArray {
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
}

// A one-bit grey PNG of nothing but black, so its pixels compress to almost nothing.
internal fun thinPng(width: Int, height: Int): ByteArray {
    val pixels = ByteArrayOutputStream()
    DeflaterOutputStream(pixels).use { deflating ->
        // Each row: no filter, then one bit for each pixel.
        val row = ByteArray(1 + (width + 7) / 8)
        repeat(height) { deflating.write(row) }
    }
    val header = ByteBuffer.allocate(13).putInt(width).putInt(height).put(byteArrayOf(1, 0, 0, 0, 0)).array()
    return ByteArrayOutputStream().apply {
        write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
        chunk("IHDR", header)
        chunk("IDAT", pixels.toByteArray())
        chunk("IEND", ByteArray(0))
    }.toByteArray()
}

private fun ByteArrayOutputStream.chunk(type: String, data: ByteArray) {
    val typed = type.toByteArray(Charsets.US_ASCII) + data
    write(ByteBuffer.allocate(4).putInt(data.size).array())
    write(typed)
    write(ByteBuffer.allocate(4).putInt(CRC32().apply { update(typed) }.value.toInt()).array())
}

internal fun jpeg(
    width: Int,
    height: Int,
    orientation: Int = ExifInterface.ORIENTATION_NORMAL,
    redCorner: Boolean = false,
): ByteArray {
    val file = File.createTempFile("picture", ".jpg")
    try {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        if (redCorner) {
            bitmap.eraseColor(Color.WHITE)
            Canvas(bitmap).drawRect(0f, 0f, height / 2f, height / 2f, Paint().apply { color = Color.RED })
        }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 100, it) }
        ExifInterface(file).apply { setAttribute(ExifInterface.TAG_ORIENTATION, "$orientation") }.saveAttributes()
        return file.readBytes()
    } finally {
        file.delete()
    }
}
