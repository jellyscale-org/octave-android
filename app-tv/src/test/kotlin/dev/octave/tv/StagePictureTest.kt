package dev.octave.tv

import androidx.exifinterface.media.ExifInterface
import dev.octave.tv.title.stage.decodeStagePicture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// The wide picture behind a title's page, cut to cover its stage and decoded from that part alone.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class StagePictureTest {
    // A wide picture with a red top-left corner, stored turned or mirrored as each EXIF orientation says, stands on
    // a stage of its own shape as it was taken.
    @Test
    fun aStagePictureStandsAsItsOrientationSays() {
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

        val drawn = expected.mapValues { (orientation, standing) ->
            val (width, height) = if (standing.first == "wide") 60 to 30 else 30 to 60
            val stored = jpeg(60, 30, orientation, redCorner = true)
            val picture = checkNotNull(decodeStagePicture(stored, width, height, false) { null }).bitmap
            shapeOf(picture) to redCornerOf(picture)
        }

        assertEquals(expected, drawn)
    }

    // On a stage of another shape the picture keeps its trailing side: the right, or right to left the left, where
    // its red top-left corner then shows.
    @Test
    fun aStageOfAnotherShapeKeepsThePicturesTrailingSide() {
        val picture = jpeg(120, 60, redCorner = true)

        val leftToRight = checkNotNull(decodeStagePicture(picture, 60, 60, rtl = false) { null }).bitmap
        val rightToLeft = checkNotNull(decodeStagePicture(picture, 60, 60, rtl = true) { null }).bitmap

        assertEquals("red at []", redCornerOf(leftToRight))
        assertEquals("top left", redCornerOf(rightToLeft))
    }

    // A few kilobytes can name tens of millions of pixels: such a picture is not drawn.
    @Test
    fun aPictureWithTooManyPixelsIsNotDrawn() {
        assertNull(decodeStagePicture(thinPng(100_000, 500), 1920, 908, false) { null })
    }
}
