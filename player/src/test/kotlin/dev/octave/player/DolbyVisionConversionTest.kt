package dev.octave.player

import android.media.MediaCodec
import android.media.MediaFormat
import android.os.Bundle
import android.os.Handler
import android.os.PersistableBundle
import android.view.Surface
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ColorInfo
import androidx.media3.common.DrmInitData
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.CryptoInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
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

        val hlgP7 = p7.buildUpon().setColorInfo(
            ColorInfo.Builder()
                .setColorSpace(C.COLOR_SPACE_BT2020)
                .setColorTransfer(C.COLOR_TRANSFER_HLG)
                .setColorRange(C.COLOR_RANGE_LIMITED)
                .build(),
        ).build()
        assertFalse(isConvertibleProfile7(hlgP7))
        assertSame(hlgP7, advertiseAsProfile8(hlgP7))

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
        assertTrue(session.wasRewritten)
        assertTrue(session.matchesRewrittenFormat("dvhe.08.06"))
        assertFalse(session.matchesRewrittenFormat("dvhe.08.09"))
        val snapshot = session.snapshot()
        assertNotNull(snapshot)
        assertEquals("dvhe.07.06", snapshot!!.sourceCodecs)
        assertEquals("dvhe.08.06", snapshot.targetCodecs)
    }

    @Test
    fun rejectedFailedOrOverflowedAccessUnitsNeverSubmitUnchangedBytesAndAbortOnce() {
        for (errorCase in listOf(
            Triple(DolbyVisionRpuNative.ERR_FEL_REJECTED, DolbyVisionRpuNative.EL_FEL, "FEL detected in MEL-only mode"),
            Triple(DolbyVisionRpuNative.ERR_EL_UNKNOWN_REJECTED, DolbyVisionRpuNative.EL_UNKNOWN, "Unknown enhancement layer in MEL-only mode"),
            Triple(DolbyVisionRpuNative.ERR_CONVERT_FAILED, DolbyVisionRpuNative.EL_UNKNOWN, "Profile 7 RPU conversion failed"),
            Triple(DolbyVisionRpuNative.ERR_OVERFLOW, DolbyVisionRpuNative.EL_MEL, "Converted RPU exceeded input buffer capacity"),
        )) {
            val (errorCode, detectedEl, expectedReason) = errorCase
            val aborts = mutableListOf<String>()
            val fake = FakeConverter()
            val session = DolbyVisionConversionSession(DolbyVisionProfile7Mode.MEL_TO_8_1, fake) { aborts += it }
            session.recordTrackRewrite("dvhe.07.06", "dvhe.08.06")
            val recording = RecordingCodecAdapter()
            val adapter = DolbyVisionConversionAdapter(recording, session)

            // Frame 1: MEL converts cleanly -> submits shortened converted size and confirms MEL for subsequent frames.
            fake.nextEl = DolbyVisionRpuNative.EL_MEL
            fake.nextResult = 40
            fake.nextConverted = 1
            fake.nextStripped = 1
            adapter.queueInputBuffer(0, 0, 50, 1_000L, MediaCodec.BUFFER_FLAG_KEY_FRAME)
            assertEquals(listOf(QueuedCall(40, MediaCodec.BUFFER_FLAG_KEY_FRAME)), recording.calls)
            assertEquals(listOf(false), fake.seenMelConfirmed)
            assertTrue(aborts.isEmpty())

            // Frame 2: sees melConfirmed == true from Frame 1; fails/rejects -> must queue 0 bytes (flags 0), never 50.
            fake.nextEl = detectedEl
            fake.nextResult = errorCode
            fake.nextConverted = 0
            fake.nextStripped = 0
            adapter.queueInputBuffer(0, 0, 50, 2_000L, MediaCodec.BUFFER_FLAG_KEY_FRAME)
            assertEquals(QueuedCall(0, 0), recording.calls.last())
            assertEquals(listOf(false, true), fake.seenMelConfirmed)
            assertEquals(listOf(expectedReason), aborts)
            assertTrue(session.isAborted)

            // Frame 3 after abort: still queues 0 bytes without calling native converter or firing a second abort.
            val callsBefore = fake.invocations
            adapter.queueInputBuffer(0, 0, 50, 3_000L, 0)
            assertEquals(QueuedCall(0, 0), recording.calls.last())
            assertEquals(callsBefore, fake.invocations)
            assertEquals(1, aborts.size)
        }
    }

    @Test
    fun codecAdapterFactoryScopesStrictlyToSelectedRewrittenTrack() {
        val fake = FakeConverter()
        val session = DolbyVisionConversionSession(DolbyVisionProfile7Mode.MEL_TO_8_1, fake) {}
        val baseAdapter = RecordingCodecAdapter()
        val factory = DolbyVisionCodecAdapterFactory(
            delegate = MediaCodecAdapter.Factory { baseAdapter },
            currentSession = { session },
        )

        val dvCodec = MediaCodecInfo.newInstance(
            "OMX.Nvidia.DOVI.decode",
            MimeTypes.VIDEO_DOLBY_VISION,
            MimeTypes.VIDEO_DOLBY_VISION,
            null,
            true,
            false,
            true,
            false,
            false,
        )
        val hevcCodec = MediaCodecInfo.newInstance(
            "OMX.Nvidia.h265.decode",
            MimeTypes.VIDEO_H265,
            MimeTypes.VIDEO_H265,
            null,
            true,
            false,
            true,
            false,
            false,
        )

        fun config(codec: MediaCodecInfo, mime: String, codecs: String): MediaCodecAdapter.Configuration =
            MediaCodecAdapter.Configuration.createForVideoDecoding(
                codec,
                MediaFormat(),
                Format.Builder().setSampleMimeType(mime).setCodecs(codecs).build(),
                null,
                null,
            )

        // Before any Profile 7 track was rewritten: never wraps.
        assertSame(baseAdapter, factory.createAdapter(config(dvCodec, MimeTypes.VIDEO_DOLBY_VISION, "dvhe.08.06")))
        assertFalse(session.wasDecoderAttached)

        // After rewriting dvhe.07.06 -> dvhe.08.06: still does not wrap HEVC or a different DV profile/level.
        session.recordTrackRewrite("dvhe.07.06", "dvhe.08.06")
        assertSame(baseAdapter, factory.createAdapter(config(hevcCodec, MimeTypes.VIDEO_H265, "dvhe.08.06")))
        assertSame(baseAdapter, factory.createAdapter(config(dvCodec, MimeTypes.VIDEO_DOLBY_VISION, "dvhe.05.06")))
        assertSame(baseAdapter, factory.createAdapter(config(dvCodec, MimeTypes.VIDEO_DOLBY_VISION, "dvhe.08.09")))
        assertFalse(session.wasDecoderAttached)

        // Exact selected rewritten Profile 8 track wraps and marks decoder attached.
        val wrapped = factory.createAdapter(config(dvCodec, MimeTypes.VIDEO_DOLBY_VISION, "dvhe.08.06"))
        assertTrue(wrapped is DolbyVisionConversionAdapter)
        assertTrue(session.wasDecoderAttached)
    }

    @Test
    fun codecAdapterFactoryMarksDecoderAttachedEvenWhenDelegateFailsToCreateAdapter() {
        val fake = FakeConverter()
        val session = DolbyVisionConversionSession(DolbyVisionProfile7Mode.MEL_TO_8_1, fake) {}
        session.recordTrackRewrite("dvhe.07.06", "dvhe.08.06")
        val factory = DolbyVisionCodecAdapterFactory(
            delegate = MediaCodecAdapter.Factory { throw IllegalStateException("init failed") },
            currentSession = { session },
        )
        val dvCodec = MediaCodecInfo.newInstance(
            "OMX.Nvidia.DOVI.decode",
            MimeTypes.VIDEO_DOLBY_VISION,
            MimeTypes.VIDEO_DOLBY_VISION,
            null,
            true,
            false,
            true,
            false,
            false,
        )
        val configuration = MediaCodecAdapter.Configuration.createForVideoDecoding(
            dvCodec,
            MediaFormat(),
            Format.Builder().setSampleMimeType(MimeTypes.VIDEO_DOLBY_VISION).setCodecs("dvhe.08.06").build(),
            null,
            null,
        )

        var threw = false
        try {
            factory.createAdapter(configuration)
        } catch (_: IllegalStateException) {
            threw = true
        }
        assertTrue(threw)
        assertTrue(session.wasDecoderAttached)
    }

    @Test
    fun conversionFallbackTriggersOnlyForPictureDecoderFailuresOnRewrittenSession() {
        val fake = FakeConverter()
        val session = DolbyVisionConversionSession(DolbyVisionProfile7Mode.MEL_TO_8_1, fake) {}

        // Not rewritten yet.
        assertFalse(shouldTriggerConversionFallback(null, PlayerFailure.PICTURE_DECODER_FAILED))
        assertFalse(shouldTriggerConversionFallback(session, PlayerFailure.PICTURE_DECODER_FAILED))

        // Rewritten, even before a decoder finished starting: picture decoder failure triggers fallback,
        // while an audio/unspecified unavailable decoder does not.
        session.recordTrackRewrite("dvhe.07.06", "dvhe.08.06")
        assertTrue(shouldTriggerConversionFallback(session, PlayerFailure.PICTURE_DECODER_FAILED))
        assertTrue(shouldTriggerConversionFallback(session, PlayerFailure.DECODER_UNAVAILABLE, videoTrackUnavailable = true))
        assertFalse(shouldTriggerConversionFallback(session, PlayerFailure.DECODER_UNAVAILABLE, videoTrackUnavailable = false))

        // After decoder starts: only picture-decoder / unavailable-video errors trigger fallback.
        session.markDecoderAttached()
        assertTrue(shouldTriggerConversionFallback(session, PlayerFailure.PICTURE_DECODER_FAILED))
        assertTrue(shouldTriggerConversionFallback(session, PlayerFailure.DECODER_UNAVAILABLE, videoTrackUnavailable = true))
        assertFalse(shouldTriggerConversionFallback(session, PlayerFailure.DECODER_UNAVAILABLE, videoTrackUnavailable = false))
        assertFalse(shouldTriggerConversionFallback(session, PlayerFailure.NETWORK))
        assertFalse(shouldTriggerConversionFallback(session, PlayerFailure.SOURCE))
        assertFalse(shouldTriggerConversionFallback(session, PlayerFailure.MALFORMED_MEDIA))
        assertFalse(shouldTriggerConversionFallback(session, PlayerFailure.AUDIO_OUTPUT_FAILED))
        assertFalse(shouldTriggerConversionFallback(session, PlayerFailure.DECODER_FAILED))
        assertFalse(shouldTriggerConversionFallback(session, PlayerFailure.UNSUPPORTED))
        assertFalse(shouldTriggerConversionFallback(session, PlayerFailure.UNKNOWN))
    }

    @Test
    fun fallbackReloadPreservesPositionPausedStateAudioAndExternalSubtitles() {
        val chapters = listOf(Chapter(0L, "Start"), Chapter(60_000L, "Next"))
        val pictures = SubtitlePictures(canvasWidth = 1920, canvasHeight = 1080, cues = emptyList())
        val text = SubtitleText(moments = emptyList(), shiftMs = 0L)
        val original = Media(
            link = "file:///test.mkv",
            startPositionMs = 0L,
            audioId = "audio-1",
            subtitles = SubtitleChoice.Automatic,
            chapters = chapters,
            matchFrameRate = true,
            notSentAsIs = setOf(SoundFormat.DTS),
            onlyReported = true,
            dolbyVisionProfile7Mode = DolbyVisionProfile7Mode.MEL_TO_8_1,
        )

        val reload = buildConversionFallbackReload(
            media = original,
            positionMs = 42_500L,
            playWhenReady = false,
            audioId = "audio-2",
            subtitles = SubtitleChoice.Pictures,
            chapters = chapters,
            subtitlePictures = pictures,
            subtitleText = text,
        )

        assertEquals(42_500L, reload.media.startPositionMs)
        assertEquals(DolbyVisionProfile7Mode.OFF, reload.media.dolbyVisionProfile7Mode)
        assertEquals("audio-2", reload.media.audioId)
        assertEquals(SubtitleChoice.Pictures, reload.media.subtitles)
        assertEquals(chapters, reload.media.chapters)
        assertTrue(reload.media.matchFrameRate)
        assertEquals(setOf(SoundFormat.DTS), reload.media.notSentAsIs)
        assertTrue(reload.media.onlyReported)
        assertFalse(reload.playWhenReady)
        assertSame(pictures, reload.subtitlePictures)
        assertSame(text, reload.subtitleText)
    }

    @Test
    fun selectsConversionOrNativeOnlyByMode() {
        assertFalse(usesDolbyVisionConversion(DolbyVisionProfile7Mode.OFF))
        assertTrue(usesDolbyVisionConversion(DolbyVisionProfile7Mode.MEL_TO_8_1))
        assertTrue(usesDolbyVisionConversion(DolbyVisionProfile7Mode.ALL_TO_8_1))
        assertFalse(usesDolbyVisionConversion(DolbyVisionProfile7Mode.NATIVE))

        assertFalse(usesNativeDolbyVisionOnly(DolbyVisionProfile7Mode.OFF))
        assertFalse(usesNativeDolbyVisionOnly(DolbyVisionProfile7Mode.MEL_TO_8_1))
        assertFalse(usesNativeDolbyVisionOnly(DolbyVisionProfile7Mode.ALL_TO_8_1))
        assertTrue(usesNativeDolbyVisionOnly(DolbyVisionProfile7Mode.NATIVE))

        val fake = FakeConverter()
        assertFalse(DolbyVisionConversionSession(DolbyVisionProfile7Mode.OFF, fake) {}.active)
        assertTrue(DolbyVisionConversionSession(DolbyVisionProfile7Mode.MEL_TO_8_1, fake) {}.active)
        assertTrue(DolbyVisionConversionSession(DolbyVisionProfile7Mode.ALL_TO_8_1, fake) {}.active)
        assertFalse(DolbyVisionConversionSession(DolbyVisionProfile7Mode.NATIVE, fake) {}.active)
    }

    @Test
    fun describesNativeDolbyVisionStatusesInPlainWords() {
        assertEquals(
            "no decoder was tried (this display does not report Dolby Vision support)",
            nativeDolbyVisionStatusText(
                NativeDolbyVisionStatus.NoDecoderTried("this display does not report Dolby Vision support"),
            ),
        )
        assertEquals(
            "decoder opened and refused the film: OMX.Nvidia.DOVI.decode (ERROR_CODE_DECODER_INIT_FAILED: CodecException)",
            nativeDolbyVisionStatusText(
                NativeDolbyVisionStatus.DecoderRefused(
                    decoder = "OMX.Nvidia.DOVI.decode",
                    error = "ERROR_CODE_DECODER_INIT_FAILED: CodecException",
                    inputFormat = "video/dolby-vision | profile=0x80 (7 - DvheDtb)",
                ),
            ),
        )
        assertEquals(
            "playing on OMX.Nvidia.DOVI.decode (profile 7; video/dolby-vision | profile=0x80 (7 - DvheDtb))",
            nativeDolbyVisionStatusText(
                NativeDolbyVisionStatus.Playing(
                    decoder = "OMX.Nvidia.DOVI.decode",
                    inputFormat = "video/dolby-vision | profile=0x80 (7 - DvheDtb)",
                    profile = 7,
                ),
            ),
        )
    }

    private data class QueuedCall(val size: Int, val flags: Int)

    private class RecordingCodecAdapter : MediaCodecAdapter {
        private val buffer = ByteBuffer.allocateDirect(64)
        val calls = mutableListOf<QueuedCall>()

        override fun dequeueInputBufferIndex(): Int = 0
        override fun dequeueOutputBufferIndex(bufferInfo: MediaCodec.BufferInfo): Int = -1
        override fun getOutputFormat(): MediaFormat = MediaFormat()
        override fun getInputBuffer(index: Int): ByteBuffer = buffer
        override fun getOutputBuffer(index: Int): ByteBuffer? = null
        override fun queueInputBuffer(index: Int, offset: Int, size: Int, presentationTimeUs: Long, flags: Int) {
            calls += QueuedCall(size, flags)
        }
        override fun queueSecureInputBuffer(index: Int, offset: Int, info: CryptoInfo, presentationTimeUs: Long, flags: Int) = Unit
        override fun releaseOutputBuffer(index: Int, render: Boolean) = Unit
        override fun releaseOutputBuffer(index: Int, renderTimeStampNs: Long) = Unit
        override fun flush() = Unit
        override fun release() = Unit
        override fun setOnFrameRenderedListener(listener: MediaCodecAdapter.OnFrameRenderedListener, handler: Handler) = Unit
        override fun setOutputSurface(surface: Surface) = Unit
        override fun detachOutputSurface() = Unit
        override fun setParameters(params: Bundle) = Unit
        override fun setVideoScalingMode(scalingMode: Int) = Unit
        override fun getMetrics(): PersistableBundle = PersistableBundle()
        override fun needsReconfiguration(): Boolean = false
        override fun subscribeToVendorParameters(names: MutableList<String>) = Unit
        override fun unsubscribeFromVendorParameters(names: MutableList<String>) = Unit
    }

    private class FakeConverter : DolbyVisionAccessUnitConverter {
        override val available = true
        var nextEl = DolbyVisionRpuNative.EL_UNKNOWN
        var nextResult = 0
        var nextConverted = 0
        var nextStripped = 0
        var invocations = 0
        val seenMelConfirmed = mutableListOf<Boolean>()

        override fun convertAccessUnit(
            buffer: ByteBuffer,
            offset: Int,
            size: Int,
            capacity: Int,
            allowFel: Boolean,
            melConfirmed: Boolean,
            statsOut: IntArray,
        ): Int {
            invocations++
            seenMelConfirmed += melConfirmed
            statsOut[0] = 7
            statsOut[1] = nextEl
            statsOut[2] = nextConverted
            statsOut[3] = nextStripped
            statsOut[4] = if (nextResult < 0) 1 else 0
            return nextResult
        }
    }
}
