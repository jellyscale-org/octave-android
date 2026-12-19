package dev.octave.tv.player

import android.media.MediaCodecInfo
import android.media.MediaCodecList

// What a decoder reports beyond the Player library's reading of it.
internal interface CodecLimits {
    // The highest frame rate a decoder takes at a picture of this size; null where it takes no picture that large.
    fun frameRate(decoder: String, format: String, width: Int, height: Int): Double?

    // The most channels any of this device's decoders for the format takes; null when none says.
    fun channels(format: String): Int?
}

// The platform's own answers, read once.
internal object PlatformCodecs : CodecLimits {
    private val decoders: List<MediaCodecInfo> by lazy {
        MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos.filterNot { it.isEncoder }
    }

    override fun frameRate(decoder: String, format: String, width: Int, height: Int): Double? {
        val info = decoders.firstOrNull { it.name == decoder } ?: return null
        val sizes = capabilitiesOf(info, format)?.videoCapabilities ?: return null
        // Asking for a rate at a size the decoder doesn't take throws, so the size is checked first.
        if (!sizes.isSizeSupported(width, height)) return null
        return runCatching { sizes.getSupportedFrameRatesFor(width, height).upper }.getOrNull()
    }

    override fun channels(format: String): Int? = decoders
        .filter { info -> info.supportedTypes.any { it.equals(format, ignoreCase = true) } }
        .mapNotNull { capabilitiesOf(it, format)?.audioCapabilities?.maxInputChannelCount }
        .maxOrNull()

    // A decoder may refuse to describe a type it lists.
    private fun capabilitiesOf(info: MediaCodecInfo, format: String): MediaCodecInfo.CodecCapabilities? =
        runCatching { info.getCapabilitiesForType(format) }.getOrNull()
}
