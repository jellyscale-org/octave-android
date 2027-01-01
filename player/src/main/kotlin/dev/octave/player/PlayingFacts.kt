package dev.octave.player

import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.DecoderCounters
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink

/** Hears which decoders and sound output play, from the player's own events, and reads the facts. Main thread. */
@OptIn(UnstableApi::class)
internal class PlayingFacts(
    private val decoders: Decoders,
    private val screen: Screen,
    private val currentConversion: () -> DolbyVisionConversionFacts?,
    private val onChange: () -> Unit,
    private val onSoundStarts: () -> Unit,
    private val onSoundPlays: () -> Unit,
) : AnalyticsListener {
    private var videoDecoder: String? = null
    private var decoderInputFormat: String? = null
    private var decoderOutputColorInfo: String? = null
    private var droppedFrames: Long = 0
    private var videoCounters: DecoderCounters? = null
    private var audioDecoder: String? = null
    private var output: SoundOutput? = null
    private var audioTrackEncoding: String? = null

    /** Forgets the previous media's facts. */
    fun reset() {
        videoDecoder = null
        decoderInputFormat = null
        decoderOutputColorInfo = null
        droppedFrames = 0
        videoCounters = null
        audioDecoder = null
        output = null
        audioTrackEncoding = null
    }

    fun onVideoDecoderConfigured(decoderName: String, inputFormatSummary: String?) {
        videoDecoder = decoderName
        decoderInputFormat = inputFormatSummary
        onChange()
    }

    fun onVideoOutputFormatChanged(outputColorSummary: String?) {
        decoderOutputColorInfo = outputColorSummary
        onChange()
    }

    fun picture(player: ExoPlayer): PictureFacts? {
        val format = player.videoFormat ?: return null
        val size = player.videoSize
        val frameRate = format.frameRate.takeIf { it > 0f }
        val refreshRate = screen.refreshRate()
        val conversion = currentConversion()
        // Report the untouched source codec/profile even when Profile 7 was advertised as 8.1 for conversion.
        val sourceCodecs = conversion?.sourceCodecs ?: format.codecs
        return PictureFacts(
            format = format.sampleMimeType,
            decoder = videoDecoder,
            hardwareDecoder = decoders.isHardware(videoDecoder),
            width = size.width.takeIf { it > 0 },
            height = size.height.takeIf { it > 0 },
            pixelAspectRatio = size.pixelWidthHeightRatio.takeIf { size.width > 0 && it > 0f },
            frameRate = frameRate,
            dolbyVisionProfile = dolbyVisionProfile(sourceCodecs),
            range = videoDecoder?.let { shownRange(format, decoders.isDolbyVision(it), screen.ranges()) },
            displayRefreshRate = refreshRate,
            frameRateMatched = matchesFrameRate(frameRate, refreshRate),
            codecs = sourceCodecs,
            colorInfo = format.colorInfo?.let(::describeColorInfo),
            decoderMimeType = decoders.mimeType(videoDecoder),
            dolbyVisionConversion = conversion,
            decoderInputFormat = decoderInputFormat,
            decoderOutputColorInfo = decoderOutputColorInfo,
            droppedFrames = maxOf(droppedFrames, videoCounters?.droppedBufferCount?.toLong() ?: 0L),
        )
    }

    fun sound(player: ExoPlayer): SoundFacts? {
        val format = player.audioFormat ?: return null
        return SoundFacts(
            format = format.sampleMimeType,
            channels = knownChannels(format),
            atmos = atmosIn(format.sampleMimeType),
            decoder = audioDecoder,
            output = output,
            encoding = audioTrackEncoding,
        )
    }

    override fun onVideoEnabled(eventTime: AnalyticsListener.EventTime, decoderCounters: DecoderCounters) {
        videoCounters = decoderCounters
    }

    override fun onVideoDisabled(eventTime: AnalyticsListener.EventTime, decoderCounters: DecoderCounters) {
        videoCounters = null
    }

    override fun onDroppedVideoFrames(eventTime: AnalyticsListener.EventTime, droppedFrames: Int, elapsedMs: Long) {
        this.droppedFrames += droppedFrames.toLong()
        onChange()
    }

    override fun onVideoDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
        videoDecoder = decoderName
        onChange()
    }

    override fun onVideoDecoderReleased(eventTime: AnalyticsListener.EventTime, decoderName: String) {
        if (decoderName == videoDecoder) videoDecoder = null
        onChange()
    }

    override fun onAudioDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
        audioDecoder = decoderName
        onChange()
    }

    override fun onAudioDecoderReleased(eventTime: AnalyticsListener.EventTime, decoderName: String) {
        if (decoderName == audioDecoder) audioDecoder = null
        onChange()
    }

    // Raw sound out means it was decoded here; anything else went to a sound system as it is.
    override fun onAudioTrackInitialized(eventTime: AnalyticsListener.EventTime, audioTrackConfig: AudioSink.AudioTrackConfig) {
        output = if (Util.isEncodingLinearPcm(audioTrackConfig.encoding)) SoundOutput.DECODED else SoundOutput.PASSED_THROUGH
        audioTrackEncoding = encodingName(audioTrackConfig.encoding)
        onChange()
    }

    override fun onAudioPositionAdvancing(eventTime: AnalyticsListener.EventTime, playoutStartSystemTimeMs: Long) = onSoundPlays()

    override fun onVideoInputFormatChanged(eventTime: AnalyticsListener.EventTime, format: Format, decoderReuseEvaluation: DecoderReuseEvaluation?) = onChange()

    // Media3 reports the format only once its decoder, if any, has started.
    override fun onAudioInputFormatChanged(eventTime: AnalyticsListener.EventTime, format: Format, decoderReuseEvaluation: DecoderReuseEvaluation?) {
        onChange()
        onSoundStarts()
    }
}
