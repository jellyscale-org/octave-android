package dev.octave.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ColorInfo
import androidx.media3.common.DrmInitData
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.DiscardingTrackOutput
import androidx.media3.extractor.TrackOutput
import java.nio.ByteBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(UnstableApi::class)
class DolbyVisionConversionTest {
    @Test
    fun rewritesProfile7CodecStringsToProfile8PreservingPrefixAndLevel() {
        assertEquals("dvhe.08.06", toProfile8Codecs("dvhe.07.06"))
        assertEquals("dvh1.08.09", toProfile8Codecs("dvh1.07.09"))
        assertEquals("dvhe.08", toProfile8Codecs("dvhe.07"))
        assertNull(toProfile8Codecs("dvhe.08.06"))
        assertNull(toProfile8Codecs("dvhe.05.06"))
        assertNull(toProfile8Codecs("hvc1.2.4.L153"))
        assertNull(toProfile8Codecs(null))
    }

    @Test
    fun skipsEncryptedFullRangeAndNonProfile7Formats() {
        val limitedPq = ColorInfo.Builder()
            .setColorSpace(C.COLOR_SPACE_BT2020)
            .setColorTransfer(C.COLOR_TRANSFER_ST2084)
            .setColorRange(C.COLOR_RANGE_LIMITED)
            .build()
        val fullPq = ColorInfo.Builder()
            .setColorSpace(C.COLOR_SPACE_BT2020)
            .setColorTransfer(C.COLOR_TRANSFER_ST2084)
            .setColorRange(C.COLOR_RANGE_FULL)
            .build()
        val csd = listOf(byteArrayOf(1, 2, 3))

        val p7 = Format.Builder()
            .setSampleMimeType(MimeTypes.VIDEO_DOLBY_VISION)
            .setCodecs("dvhe.07.06")
            .setColorInfo(limitedPq)
            .setFrameRate(23.976f)
            .setInitializationData(csd)
            .build()
        assertTrue(isConvertibleProfile7(p7))

        val advertised = advertiseAsProfile8(p7)
        assertEquals("dvhe.08.06", advertised.codecs)
        assertEquals(23.976f, advertised.frameRate)
        assertEquals(limitedPq, advertised.colorInfo)
        assertEquals(csd, advertised.initializationData)

        val fullRangeP7 = p7.buildUpon().setColorInfo(fullPq).build()
        assertFalse(isConvertibleProfile7(fullRangeP7))
        assertSame(fullRangeP7, advertiseAsProfile8(fullRangeP7))

        val encryptedP7 = p7.buildUpon().setDrmInitData(DrmInitData(emptyList())).build()
        assertFalse(isConvertibleProfile7(encryptedP7))
        assertSame(encryptedP7, advertiseAsProfile8(encryptedP7))

        val p8 = p7.buildUpon().setCodecs("dvhe.08.06").build()
        assertFalse(isConvertibleProfile7(p8))
        assertSame(p8, advertiseAsProfile8(p8))
    }

    @Test
    fun trackOutputWrapperRecordsSourceAndTargetCodecs() {
        val fakeConverter = FakeConverter()
        val session = DolbyVisionConversionSession(DolbyVisionProfile7Mode.MEL_TO_8_1, fakeConverter) {}
        var seen: Format? = null
        val delegate = object : TrackOutput by DiscardingTrackOutput() {
            override fun format(format: Format) {
                seen = format
            }
        }
        val wrapper = Profile8AdvertisingTrackOutput(delegate, session)
        val input = Format.Builder()
            .setSampleMimeType(MimeTypes.VIDEO_DOLBY_VISION)
            .setCodecs("dvhe.07.06")
            .build()

        wrapper.format(input)

        assertEquals("dvhe.08.06", seen?.codecs)
        val snapshot = session.snapshot()
        assertNotNull(snapshot)
        assertEquals("dvhe.07.06", snapshot!!.sourceCodecs)
        assertEquals("dvhe.08.06", snapshot.targetCodecs)
    }

    @Test
    fun sessionTracksMelConversionAndAbortsOnFelInMelOnlyMode() {
        var abortReason: String? = null
        val fake = FakeConverter()
        val session = DolbyVisionConversionSession(DolbyVisionProfile7Mode.MEL_TO_8_1, fake) { abortReason = it }
        session.recordTrackRewrite("dvhe.07.06", "dvhe.08.06")
        val buffer = ByteBuffer.allocateDirect(64)
        val stats = IntArray(DolbyVisionRpuNative.STATS_LENGTH)

        // Frame 1: MEL converted cleanly with EL stripped.
        fake.nextEl = DolbyVisionRpuNative.EL_MEL
        fake.nextResult = 40
        fake.nextConverted = 1
        fake.nextStripped = 1
        assertEquals(40, session.filterAccessUnit(buffer, 0, 50, stats))
        assertNull(abortReason)
        val melFacts = session.snapshot()!!
        assertEquals(DolbyVisionEnhancementLayer.MEL, melFacts.enhancementLayer)
        assertEquals(1L, melFacts.convertedAccessUnits)
        assertEquals(1L, melFacts.strippedEnhancementUnits)

        // Frame 2: FEL rejected in MEL-only mode -> triggers transformation-scoped abort once.
        fake.nextEl = DolbyVisionRpuNative.EL_FEL
        fake.nextResult = DolbyVisionRpuNative.ERR_FEL_REJECTED
        fake.nextConverted = 0
        fake.nextStripped = 0
        assertEquals(50, session.filterAccessUnit(buffer, 0, 50, stats))
        assertEquals("FEL detected in MEL-only mode", abortReason)
        assertEquals(DolbyVisionEnhancementLayer.FEL, session.snapshot()!!.enhancementLayer)
        assertEquals(1L, session.snapshot()!!.refusedAccessUnits)
    }

    private class FakeConverter : DolbyVisionAccessUnitConverter {
        override val available = true
        var nextEl = DolbyVisionRpuNative.EL_UNKNOWN
        var nextResult = 0
        var nextConverted = 0
        var nextStripped = 0

        override fun convertAccessUnit(
            buffer: ByteBuffer,
            offset: Int,
            size: Int,
            capacity: Int,
            allowFel: Boolean,
            statsOut: IntArray,
        ): Int {
            statsOut[0] = 7
            statsOut[1] = nextEl
            statsOut[2] = nextConverted
            statsOut[3] = nextStripped
            statsOut[4] = if (nextResult < 0) 1 else 0
            return nextResult
        }
    }
}
