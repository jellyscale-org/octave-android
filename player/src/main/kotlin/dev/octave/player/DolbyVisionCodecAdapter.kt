package dev.octave.player

import android.media.MediaCodec
import androidx.annotation.OptIn
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.mediacodec.ForwardingMediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter

/**
 * Wraps Dolby Vision video decoders with [DolbyVisionConversionAdapter] whenever client-side
 * Profile 7 -> 8.1 conversion is active for the current load. Non-Dolby-Vision decoders (including
 * HEVC HDR10 fallback and audio decoders) pass through untouched with zero per-frame overhead.
 */
@OptIn(UnstableApi::class)
internal class DolbyVisionCodecAdapterFactory(
    private val delegate: MediaCodecAdapter.Factory,
    private val currentSession: () -> DolbyVisionConversionSession?,
) : MediaCodecAdapter.Factory {
    override fun createAdapter(configuration: MediaCodecAdapter.Configuration): MediaCodecAdapter {
        val adapter = delegate.createAdapter(configuration)
        val session = currentSession()
        if (session == null || !session.active) return adapter
        if (configuration.codecInfo.mimeType != MimeTypes.VIDEO_DOLBY_VISION) return adapter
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
        var queuedSize = size
        if (size > 0 && (flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
            getInputBuffer(index)?.let { buffer ->
                queuedSize = session.filterAccessUnit(buffer, offset, size, statsScratch)
            }
        }
        super.queueInputBuffer(index, offset, queuedSize, presentationTimeUs, flags)
    }
}
