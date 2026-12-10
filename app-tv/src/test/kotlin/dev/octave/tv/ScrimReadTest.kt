package dev.octave.tv

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.compose.ui.geometry.Rect
import androidx.exifinterface.media.ExifInterface
import dev.octave.design.OctaveTokensTvDark
import dev.octave.tv.pictures.Turn
import dev.octave.tv.title.stage.Mark
import dev.octave.tv.title.stage.Rgb
import dev.octave.tv.title.stage.SAFE_STRENGTH
import dev.octave.tv.title.stage.SourceBox
import dev.octave.tv.title.stage.StageFades
import dev.octave.tv.title.stage.StageSource
import dev.octave.tv.title.stage.StoredPicture
import dev.octave.tv.title.stage.WORDS_RATIO
import dev.octave.tv.title.stage.decodeStagePicture
import dev.octave.tv.title.stage.readBrightest
import dev.octave.tv.title.stage.strengthFor
import dev.octave.tv.title.stage.toneBounds
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val STAGE_WIDTH = 1920
private const val STAGE_HEIGHT = 908

// The stage's scrim over a wide picture is as strong as the source's own pixels under the words need: read from the
// encoded picture a strip at a time, never from the shrunk copy on screen.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class ScrimReadTest {
    private val tones = toneBounds(OctaveTokensTvDark)

    // The title, in display text, low on the stage's left.
    private val title = Mark(Rect(96f, 500f, 900f, 600f), Rgb(217f, 212f, 204f), WORDS_RATIO, fill = null)

    // A 3840 by 2160 picture, larger than the stage draws it, dark but for a bright patch under the title.
    @Test
    fun aBrightPatchUnderTheTitleMakesTheScrimStronger() {
        val dark = strength(picture { })
        val brightUnder = strength(picture { drawRect(400f, 1100f, 1600f, 1300f, white) })

        assertTrue("$brightUnder > $dark", brightUnder > dark)
    }

    // The same patch where no word lies changes nothing.
    @Test
    fun aBrightPatchWhereNoWordLiesChangesNothing() {
        val dark = strength(picture { })
        val brightElsewhere = strength(picture { drawRect(2800f, 200f, 3600f, 600f, white) })

        assertEquals(dark, brightElsewhere)
    }

    // A tiny bright detail counts in full: the source is read at its own pixels, never shrunk or averaged.
    @Test
    fun aSinglePixelUnderTheTitleCounts() {
        val dark = strength(picture { })
        val onePixel = strength(picture { drawRect(1000f, 1200f, 1001f, 1201f, white) })

        assertTrue("$onePixel > $dark", onePixel > dark)
    }

    // A picture stored on its side, as a camera often stores it, is read where it stands upright.
    @Test
    fun aPictureStoredOnItsSideIsReadAsItStands() {
        val upright = strength(picture { drawRect(400f, 1100f, 1600f, 1300f, white) })
        val sideways = strength(sidewaysJpeg())

        assertEquals(upright, sideways, 0.03f)
    }

    @Test
    fun aPictureThatCantBeReadInTimeKeepsTheScrimSafe() {
        val source = sourceOf(picture { })

        val passed = System.nanoTime() - 1
        val late = runBlocking { strengthFor(source, listOf(title), tones, StageFades(STAGE_HEIGHT.toFloat(), 1f, 0f), passed) }

        assertEquals(SAFE_STRENGTH, late)
    }

    @Test
    fun aPictureThatCantBeReadKeepsTheScrimSafe() {
        val notAPicture = ByteArray(64)
        val stored = StoredPicture(Turn.of(notAPicture), 3840, 2160)
        val crop = android.graphics.Rect(0, 120, 3840, 1936)
        val broken = StageSource(notAPicture, { notAPicture }, stored, crop, STAGE_WIDTH, STAGE_HEIGHT)

        assertEquals(SAFE_STRENGTH, strengthOf(broken))
    }

    // The bytes the picture was decoded from are read once and let go; a second read fetches them again.
    @Test
    fun thePicturesBytesAreLetGoOnceReadAndFetchedAgainForTheNextRead() {
        val bytes = picture { drawRect(400f, 1100f, 1600f, 1300f, white) }
        var fetched = 0
        val source = sourceOf(bytes) { bytes.also { fetched++ } }

        val first = strengthOf(source)
        assertEquals("fetched again for the first read", 0, fetched)
        val second = strengthOf(source)

        assertEquals(1, fetched)
        assertEquals(first, second)
    }

    // A picture that can't be fetched again leaves the next read at 94%.
    @Test
    fun aPictureThatCantBeFetchedAgainKeepsTheScrimSafe() {
        val source = sourceOf(picture { }) { null }
        assertTrue(strengthOf(source) < SAFE_STRENGTH)

        assertEquals(SAFE_STRENGTH, strengthOf(source))
    }

    // A read that ends after its 2 s is not used, even with every strip read in time.
    @Test
    fun aReadThatEndsAfterItsDeadlineIsNotUsed() {
        val bytes = png(200, 60) { }
        // In time before its one strip, late once it is read.
        var asked = 0
        val clock = { if (asked++ == 0) 0L else 2L }

        val late = runBlocking { readBrightest(bytes, listOf(SourceBox(0, 0, 200, 60)), deadline = 1L, clock) }

        assertNull(late)
    }

    // Strips are 64 rows: bright pixels on the last row of one and the first of the next are both found.
    @Test
    fun brightPixelsEitherSideOfAStripsEdgeAreFound() {
        val bytes = png(200, 200) {
            drawRect(10f, 63f, 11f, 64f, white)
            drawRect(120f, 64f, 121f, 65f, red)
        }
        val boxes = listOf(SourceBox(0, 40, 100, 64), SourceBox(100, 64, 200, 90), SourceBox(0, 150, 200, 200))

        val brightest = checkNotNull(runBlocking { readBrightest(bytes, boxes, Long.MAX_VALUE) })

        assertEquals(Rgb(255f, 255f, 255f), brightest.brightest(0))
        assertEquals(Rgb(255f, 0f, 0f), brightest.brightest(1))
        assertEquals(Rgb(0f, 0f, 0f), brightest.brightest(2))
    }

    private fun strength(bytes: ByteArray): Float = strengthOf(sourceOf(bytes))

    private fun strengthOf(source: StageSource): Float =
        runBlocking { strengthFor(source, listOf(title), tones, StageFades(STAGE_HEIGHT.toFloat(), 1f, 0f), Long.MAX_VALUE) }

    private fun sourceOf(bytes: ByteArray, refetch: suspend () -> ByteArray? = { bytes }): StageSource =
        checkNotNull(decodeStagePicture(bytes, STAGE_WIDTH, STAGE_HEIGHT, rtl = false, refetch)).source

    private fun picture(paint: Canvas.() -> Unit): ByteArray = png(3840, 2160) {
        drawColor(DARK)
        paint()
    }

    // The same picture as `picture` with the patch under the title, stored turned a quarter so it stands upright only
    // as its orientation says.
    private fun sidewaysJpeg(): ByteArray {
        val upright = Bitmap.createBitmap(3840, 2160, Bitmap.Config.ARGB_8888)
        Canvas(upright).apply {
            drawColor(DARK)
            drawRect(400f, 1100f, 1600f, 1300f, white)
        }
        val quarterBack = android.graphics.Matrix().apply { setRotate(-90f) }
        val stored = Bitmap.createBitmap(upright, 0, 0, 3840, 2160, quarterBack, false)
        val file = File.createTempFile("sideways", ".jpg")
        try {
            file.outputStream().use { stored.compress(Bitmap.CompressFormat.JPEG, 95, it) }
            ExifInterface(file).apply {
                setAttribute(ExifInterface.TAG_ORIENTATION, "${ExifInterface.ORIENTATION_ROTATE_90}")
            }.saveAttributes()
            return file.readBytes()
        } finally {
            file.delete()
        }
    }

    private fun png(width: Int, height: Int, paint: Canvas.() -> Unit): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.BLACK)
        Canvas(bitmap).paint()
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    private val white = Paint().apply { color = Color.WHITE }
    private val red = Paint().apply { color = Color.RED }

    private companion object {
        val DARK = Color.rgb(24, 24, 24)
    }
}
