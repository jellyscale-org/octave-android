package dev.octave.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Profile7To81CapabilityTest {
    @Test
    fun allowsConversionOnlyWithDolbyVisionDisplayProfile8NoProfile7AndNativeLibrary() {
        assertTrue(
            canConvertProfile7To81(
                displayRanges = listOf(DynamicRange.HDR10, DynamicRange.DOLBY_VISION),
                dolbyVisionProfiles = listOf(5, 8),
                converterAvailable = true,
            ),
        )
        assertFalse(
            canConvertProfile7To81(
                displayRanges = listOf(DynamicRange.HDR10),
                dolbyVisionProfiles = listOf(5, 8),
                converterAvailable = true,
            ),
        )
        assertFalse(
            canConvertProfile7To81(
                displayRanges = listOf(DynamicRange.DOLBY_VISION),
                dolbyVisionProfiles = listOf(5),
                converterAvailable = true,
            ),
        )
        assertFalse(
            canConvertProfile7To81(
                displayRanges = listOf(DynamicRange.DOLBY_VISION),
                dolbyVisionProfiles = listOf(5, 7, 8),
                converterAvailable = true,
            ),
        )
        assertFalse(
            canConvertProfile7To81(
                displayRanges = listOf(DynamicRange.DOLBY_VISION),
                dolbyVisionProfiles = listOf(5, 8),
                converterAvailable = false,
            ),
        )
    }
}
