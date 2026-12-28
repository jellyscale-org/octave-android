package dev.octave.player

import android.media.MediaCodecInfo
import android.media.MediaFormat
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import org.robolectric.shadows.MediaCodecInfoBuilder
import org.robolectric.shadows.ShadowMediaCodec
import org.robolectric.shadows.ShadowMediaCodecList

private const val AAC_DECODER = "test.aac"
private const val H264_DECODER = "test.h264"
private const val DECODED_BYTES = 2048

/** An H.264 decoder that takes frames of up to [inputBytes] and shows nothing. */
internal fun addPictureDecoder(inputBytes: Int = 64 * 1024) {
    val format = MediaFormat.createVideoFormat(MimeTypes.VIDEO_H264, 64, 64)
    val capabilities = MediaCodecInfoBuilder.CodecCapabilitiesBuilder.newBuilder()
        .setMediaFormat(format)
        .setColorFormats(intArrayOf(MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible))
        .build()
    ShadowMediaCodecList.addCodec(
        MediaCodecInfoBuilder.newBuilder().setName(H264_DECODER).setCapabilities(capabilities).build(),
    )
    val blank = ShadowMediaCodec.CodecConfig(inputBytes, 64 * 64 * 3 / 2) { input, _ -> input.position(input.limit()) }
    ShadowMediaCodec.addDecoder(H264_DECODER, blank)
}

/** An AAC decoder that turns every frame into silence. */
internal fun addAacDecoder() {
    val format = MediaFormat.createAudioFormat("audio/mp4a-latm", 32_000, 1)
    val capabilities = MediaCodecInfoBuilder.CodecCapabilitiesBuilder.newBuilder().setMediaFormat(format).build()
    ShadowMediaCodecList.addCodec(
        MediaCodecInfoBuilder.newBuilder().setName(AAC_DECODER).setCapabilities(capabilities).build(),
    )
    val silence = ShadowMediaCodec.CodecConfig(64 * 1024, 64 * 1024) { input, output ->
        input.position(input.limit())
        output.put(ByteArray(DECODED_BYTES))
    }
    ShadowMediaCodec.addDecoder(AAC_DECODER, silence)
    MediaCodecUtil.clearDecoderInfoCache()
}

internal fun removeDecoders() {
    ShadowMediaCodec.clearCodecs()
    ShadowMediaCodecList.reset()
    MediaCodecUtil.clearDecoderInfoCache()
}
