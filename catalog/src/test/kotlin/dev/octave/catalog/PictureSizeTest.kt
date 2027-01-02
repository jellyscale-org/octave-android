package dev.octave.catalog

import org.junit.Assert.assertEquals
import org.junit.Test

class PictureSizeTest {
    @Test
    fun eitherSideIsEnoughForA4kName() = assertNamed("4K", "1080p", 3600 to 1, 1 to 2000, 3599 to 1999)

    @Test
    fun eitherSideIsEnoughForA1080pName() = assertNamed("1080p", "720p", 1800 to 1, 1 to 1000, 1799 to 999)

    @Test
    fun eitherSideIsEnoughForA720pName() = assertNamed("720p", "SD", 1200 to 1, 1 to 680, 1199 to 679)

    // A picture as wide as its limit, one as high as it, and one just short of both.
    private fun assertNamed(
        size: String,
        below: String,
        wideEnough: Pair<Int, Int>,
        highEnough: Pair<Int, Int>,
        short: Pair<Int, Int>,
    ) {
        val named = listOf(wideEnough, highEnough, short).map { (width, height) -> pictureSize(width, height).label }

        assertEquals(listOf(size, size, below), named)
    }
}
