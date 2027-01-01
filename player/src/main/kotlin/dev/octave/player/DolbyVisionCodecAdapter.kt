package dev.octave.player

import android.media.MediaCodec
import androidx.annotation.OptIn
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.mediacodec.ForwardingMediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter

/**
 * Wraps the selected Dolby Vision video decoder with [DolbyVisionConversionAdapter] strictly when
 * client-side Profile 7 -> 8.1 conversion actively rewrote that track's codec string for this load.
 * Unrelated tracks (native Profile 8/5, HEVC fallback, and audio) pass through untouched.
 */
@OptIn(UnstableApi::class)
internal class DolbyVisionCodecAdapterFactory(
    private val delegate: MediaCodecAdapter.Factory,
    private val currentSession: () -> DolbyVisionConversionSession?,
    private val onVideoDecoderAttempted: (String, () -> String?) -> Unit = { _, _ -> },
) : MediaCodecAdapter.Factory {
    override fun createAdapter(configuration: MediaCodecAdapter.Configuration): MediaCodecAdapter {
        if (MimeTypes.isVideo(configuration.codecInfo.mimeType)) {
            onVideoDecoderAttempted(configuration.codecInfo.name) {
                describeDecoderInputFormat(configuration.mediaFormat)
            }
        }
        val session = currentSession()
        val isRewrittenDv = session != null &&
            session.active &&
            configuration.codecInfo.mimeType == MimeTypes.VIDEO_DOLBY_VISION &&
            session.matchesRewrittenFormat(configuration.format.codecs)
        // Count the attempt to start the picture decoder before createAdapter runs so init failures still fall back.
        if (isRewrittenDv) session.markDecoderAttached()
        val adapter = delegate.createAdapter(configuration)
        if (!isRewrittenDv) return adapter
        return DolbyVisionConversionAdapter(adapter, session)
    }
}

@OptIn(UnstableApi::class)
internal class DolbyVisionConversionAdapter(
    delegate: MediaCodecAdapter,
    private val session: DolbyVisionConversionSession,
) : ForwardingMediaCodecAdapter(delegate) {
    private val statsScratch = IntArray(DolbyVisionRpuNative.STATS_LENGTH)

    override fun queueInputBuffer(
        index: Int,
        offset: Int,
        size: Int,
        presentationTimeUs: Long,
        flags: Int,
    ) {
        if (size <= 0 || (flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
            super.queueInputBuffer(index, offset, size, presentationTimeUs, flags)
            return
        }
        val buffer = getInputBuffer(index)
        if (buffer == null) {
            // Never queue uninspected bytes into a Profile 8.1 decoder when the input buffer cannot be accessed.
            super.queueInputBuffer(index, offset, 0, presentationTimeUs, 0)
            return
        }
        val filtered = session.filterAccessUnit(buffer, offset, size, statsScratch)
        if (filtered < 0) {
            // Release the input slot with 0 bytes so rejected/failed Profile 7 bytes are never submitted unchanged.
            super.queueInputBuffer(index, offset, 0, presentationTimeUs, 0)
            return
        }
        super.queueInputBuffer(index, offset, filtered, presentationTimeUs, flags)
    }
}
