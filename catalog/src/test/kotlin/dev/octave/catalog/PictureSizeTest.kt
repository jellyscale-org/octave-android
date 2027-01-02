package dev.octave.catalog

import org.junit.Assert.assertEquals
import org.junit.Test

class PictureSizeTest {
    @Test
    fun aPictureIsSizedByItsWidthAtEachBoundary() {
        val named = listOf(4096, 3840, 3839, 1920, 1919, 1280, 1279, 720).map { pictureSize(it).label }

        assertEquals(listOf("4K", "4K", "1080p", "1080p", "720p", "720p", "SD", "SD"), named)
    }
}
