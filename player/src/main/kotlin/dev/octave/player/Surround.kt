package dev.octave.player

import android.content.Context
import android.media.MediaCodecInfo.CodecProfileLevel
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.ffmpeg.FfmpegLibrary
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener
import java.util.concurrent.ConcurrentHashMap

/**
 * The sound output. Sound passed through to a sound system cannot change speed, so while [decodeOnly]
 * it takes no sound as it is and the player decodes it. The formats in [notSentAsIs] it does not take as they are: the
 * player decodes them to PCM. Where the viewer chose ([onlyReported]), nor does it take a stream that Media3 would send
 * as its DTS core because [reported] says the output lacks its own format. Every other format goes by Media3's own
 * reading of the output, as Automatic does: [reported] reads the output afresh, so it can answer otherwise, and reading
 * it asks the platform several times over on the thread that feeds the sound. It remembers which formats the output
 * itself would take as they are, and says when the output changes, as when a receiver is switched on or off.
 */
@OptIn(UnstableApi::class)
internal class SurroundSink(
    sink: AudioSink,
    private val reported: () -> ReportedSound,
    private val onOutputChanged: () -> Unit,
) : ForwardingAudioSink(sink) {
    @Volatile
    var decodeOnly = false

    /** The formats not passed through, whatever the output says. Any thread. */
    @Volatile
    var notSentAsIs: Set<SoundFormat> = DECODED_UNLESS_CHOSEN

    /** Whether only the formats the output reports pass through. Any thread. */
    @Volatile
    var onlyReported = false

    private val direct = ConcurrentHashMap<String, Boolean>()
    private val main = Handler(Looper.getMainLooper())

    /** Whether the output takes [format] as it is; null until playback has asked. Any thread. */
    fun passesThrough(format: String): Boolean? = direct[format]

    override fun getFormatSupport(format: Format): Int {
        val support = super.getFormatSupport(format)
        val mime = format.sampleMimeType
        if (mime == null || mime == MimeTypes.AUDIO_RAW) return support
        val reading = if (onlyReported && mime in SENT_AS_DTS_CORE) reported() else null
        val passes = mime !in refusedMimeTypes(notSentAsIs, reading)
        direct[mime] = passes && support == AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY
        if (decodeOnly || !passes) return AudioSink.SINK_FORMAT_UNSUPPORTED
        return support
    }

    override fun supportsFormat(format: Format) = getFormatSupport(format) != AudioSink.SINK_FORMAT_UNSUPPORTED

    override fun setListener(listener: AudioSink.Listener) = super.setListener(Heard(listener))

    private inner class Heard(private val renderer: AudioSink.Listener) : AudioSink.Listener {
        override fun onAudioCapabilitiesChanged() {
            direct.clear()
            renderer.onAudioCapabilitiesChanged()
            main.post(onOutputChanged)
        }

        override fun onPositionDiscontinuity() = renderer.onPositionDiscontinuity()

        override fun onPositionAdvancing(playoutStartSystemTimeMs: Long) = renderer.onPositionAdvancing(playoutStartSystemTimeMs)

        override fun onUnderrun(bufferSize: Int, bufferSizeMs: Long, elapsedSinceLastFeedMs: Long) =
            renderer.onUnderrun(bufferSize, bufferSizeMs, elapsedSinceLastFeedMs)

        override fun onSkipSilenceEnabledChanged(skipSilenceEnabled: Boolean) = renderer.onSkipSilenceEnabledChanged(skipSilenceEnabled)

        override fun onOffloadBufferEmptying() = renderer.onOffloadBufferEmptying()

        override fun onOffloadBufferFull() = renderer.onOffloadBufferFull()

        override fun onAudioSinkError(audioSinkError: Exception) = renderer.onAudioSinkError(audioSinkError)

        override fun onAudioTrackInitialized(audioTrackConfig: AudioSink.AudioTrackConfig) = renderer.onAudioTrackInitialized(audioTrackConfig)

        override fun onAudioTrackReleased(audioTrackConfig: AudioSink.AudioTrackConfig) = renderer.onAudioTrackReleased(audioTrackConfig)

        override fun onSilenceSkipped() = renderer.onSilenceSkipped()

        override fun onAudioSessionIdChanged(audioSessionId: Int) = renderer.onAudioSessionIdChanged(audioSessionId)
    }
}

/**
 * Finds decoders and remembers what it found. Hides Dolby Vision decoders from a screen that does not
 * report Dolby Vision, which could show wrong colors. Media3 1.12 falls back to HEVC HDR10 for
 * backward-compatible profiles (limited-range PQ profile 7 and profile 8) and cleanly refuses
 * non-backward-compatible profiles such as profile 5 and full-range profile 7.
 */
@OptIn(UnstableApi::class)
internal class Decoders(private val context: Context, private val screen: Screen) : MediaCodecSelector {
    private val found = ConcurrentHashMap<String, MediaCodecInfo>()

    override fun getDecoderInfos(mimeType: String, requiresSecureDecoder: Boolean, requiresTunnelingDecoder: Boolean): List<MediaCodecInfo> {
        if (mimeType == MimeTypes.VIDEO_DOLBY_VISION && DynamicRange.DOLBY_VISION !in screen.ranges()) return emptyList()
        val decoders = MediaCodecUtil.getDecoderInfos(mimeType, requiresSecureDecoder, requiresTunnelingDecoder)
        decoders.forEach { found[it.name] = it }
        return decoders
    }

    /** Null before Android 10, where Media3 only guesses from the name, or for a decoder not found here. */
    fun isHardware(name: String?): Boolean? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val decoder = name?.let(found::get) ?: return null
        return decoder.hardwareAccelerated && !decoder.softwareOnly
    }

    fun mimeType(name: String?): String? = name?.let(found::get)?.mimeType

    fun isDolbyVision(name: String?): Boolean = mimeType(name) == MimeTypes.VIDEO_DOLBY_VISION

    fun displaySupportsDolbyVision(): Boolean = DynamicRange.DOLBY_VISION in screen.ranges()

    /** Whether this device, or the decoder bundled with the player, can decode [format]. Any thread. */
    fun canDecode(format: Format): Boolean = softMatch(format).isNotEmpty() || format.sampleMimeType?.let(FfmpegLibrary::supportsFormat) == true

    /**
     * Whether this device can convert Profile 7 MEL to Profile 8.1, delegating to the same
     * [canConvertProfile7To81] rule used when building the server device statement.
     */
    fun canConvertProfile7To81(): Boolean {
        val all = try {
            getDecoderInfos(MimeTypes.VIDEO_DOLBY_VISION, false, false)
        } catch (_: MediaCodecUtil.DecoderQueryException) {
            emptyList()
        }
        val hardware = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            all.filter { it.hardwareAccelerated && !it.softwareOnly }
        } else {
            emptyList()
        }
        val chosen = hardware.ifEmpty { all }
        val profiles = chosen.flatMap { decoder ->
            decoder.profileLevels.mapNotNull { level ->
                when (level.profile) {
                    CodecProfileLevel.DolbyVisionProfileDvheDtb -> 7
                    CodecProfileLevel.DolbyVisionProfileDvheSt -> 8
                    else -> null
                }
            }
        }
        return canConvertProfile7To81(screen.ranges(), profiles)
    }

    private fun softMatch(format: Format): List<MediaCodecInfo> = try {
        MediaCodecUtil.getDecoderInfosSoftMatch(this, format, false, false)
    } catch (_: MediaCodecUtil.DecoderQueryException) {
        emptyList()
    }
}

@OptIn(UnstableApi::class)
internal class SurroundRenderers(
    context: Context,
    decoders: Decoders,
    private val onOutputChanged: () -> Unit,
    private val currentConversion: () -> DolbyVisionConversionSession? = { null },
    private val requireDolbyVisionOnly: () -> Boolean = { false },
    private val onVideoDecoderAttempted: (String, () -> String?) -> Unit = { _, _ -> },
    private val onVideoDecoderConfigured: (String, String?) -> Unit = { _, _ -> },
    private val onVideoOutputFormatChanged: (String?) -> Unit = {},
) : DefaultRenderersFactory(context) {
    var sink: SurroundSink? = null
        private set

    init {
        setMediaCodecSelector(decoders)
        // The bundled FFmpeg decoder, after the device's own, for sound the device cannot decode.
        setExtensionRendererMode(EXTENSION_RENDERER_MODE_ON)
    }

    override fun getCodecAdapterFactory(): MediaCodecAdapter.Factory =
        DolbyVisionCodecAdapterFactory(super.getCodecAdapterFactory(), currentConversion, onVideoDecoderAttempted)

    override fun buildVideoRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        eventHandler: Handler,
        eventListener: VideoRendererEventListener,
        allowedVideoJoiningTimeMs: Long,
        out: ArrayList<Renderer>,
    ) {
        val builder = MediaCodecVideoRenderer.Builder(context)
            .setCodecAdapterFactory(codecAdapterFactory)
            .setMediaCodecSelector(mediaCodecSelector)
            .setAllowedJoiningTimeMs(allowedVideoJoiningTimeMs)
            .setEnableDecoderFallback(enableDecoderFallback)
            .setEventHandler(eventHandler)
            .setEventListener(eventListener)
            .setMaxDroppedFramesToNotify(MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY)
        out.add(
            DiagnosticVideoRenderer(
                context = context,
                builder = builder,
                requireDolbyVisionOnly = requireDolbyVisionOnly,
                onDecoderConfigured = onVideoDecoderConfigured,
                onOutputFormatChanged = onVideoOutputFormatChanged,
            ),
        )
    }

    override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioOutputPlaybackParams: Boolean): AudioSink? {
        val built = super.buildAudioSink(context, enableFloatOutput, enableAudioOutputPlaybackParams) ?: return null
        return SurroundSink(built, { reportedSound(context) }, onOutputChanged).also { sink = it }
    }
}

@OptIn(UnstableApi::class)
private class DiagnosticVideoRenderer(
    private val context: Context,
    builder: MediaCodecVideoRenderer.Builder,
    private val requireDolbyVisionOnly: () -> Boolean,
    private val onDecoderConfigured: (String, String?) -> Unit,
    private val onOutputFormatChanged: (String?) -> Unit,
) : MediaCodecVideoRenderer(builder) {
    private var tunnelingEnabled = false

    override fun onEnabled(joining: Boolean, mayRenderStartOfStream: Boolean) {
        tunnelingEnabled = configuration.tunneling
        super.onEnabled(joining, mayRenderStartOfStream)
    }

    override fun getDecoderInfos(
        mediaCodecSelector: MediaCodecSelector,
        format: Format,
        requiresSecureDecoder: Boolean,
    ): List<MediaCodecInfo> = selectVideoDecoders(
        context = context,
        requireDolbyVisionOnly = requireDolbyVisionOnly(),
        mediaCodecSelector = mediaCodecSelector,
        format = format,
        requiresSecureDecoder = requiresSecureDecoder,
        tunneling = tunnelingEnabled,
        defaultSelection = { super.getDecoderInfos(mediaCodecSelector, format, requiresSecureDecoder) },
    )

    override fun onCodecInitialized(
        name: String,
        configuration: MediaCodecAdapter.Configuration,
        initializedTimestampMs: Long,
        initializationDurationMs: Long,
    ) {
        onDecoderConfigured(name, describeDecoderInputFormat(configuration.mediaFormat))
        super.onCodecInitialized(name, configuration, initializedTimestampMs, initializationDurationMs)
    }

    override fun onOutputFormatChanged(format: Format, mediaFormat: android.media.MediaFormat?) {
        super.onOutputFormatChanged(format, mediaFormat)
        onOutputFormatChanged(mediaFormat?.let(::describeDecoderOutputColor))
    }
}
