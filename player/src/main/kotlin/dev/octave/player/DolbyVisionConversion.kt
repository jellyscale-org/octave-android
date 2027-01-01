package dev.octave.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/** How Dolby Vision Profile 7 streams are handled when the display supports Dolby Vision. */
enum class DolbyVisionProfile7Mode {
    /** Leave Profile 7 untouched so Media3 uses native Profile 7 or HDR10 HEVC fallback. */
    OFF,

    /** Convert verified Profile 7 MEL to Profile 8.1 on the fly; refuse FEL and unknown EL and fall back to HDR10. */
    MEL_TO_8_1,

    /** Convert any Profile 7 (MEL or FEL) to Profile 8.1 on the fly, dropping the enhancement layer. */
    ALL_TO_8_1,

    /** Pass Profile 7 straight to a Dolby Vision decoder unconverted; fail instead of falling back to HEVC. */
    NATIVE,
}

/** Whether [mode] runs client-side Profile 7 -> 8.1 conversion. */
internal fun usesDolbyVisionConversion(mode: DolbyVisionProfile7Mode): Boolean =
    mode == DolbyVisionProfile7Mode.MEL_TO_8_1 || mode == DolbyVisionProfile7Mode.ALL_TO_8_1

/** Whether [mode] requires a Dolby Vision decoder with no conversion and no HEVC fallback. */
internal fun usesNativeDolbyVisionOnly(mode: DolbyVisionProfile7Mode): Boolean =
    mode == DolbyVisionProfile7Mode.NATIVE

/** Explicit outcome reported in native, unconverted Dolby Vision mode. */
sealed interface NativeDolbyVisionStatus {
    /** No Dolby Vision decoder was opened or attempted. */
    data class NoDecoderTried(val reason: String) : NativeDolbyVisionStatus

    /** A Dolby Vision decoder is being opened with the unconverted stream. */
    data class Opening(val decoder: String, val inputFormat: String?) : NativeDolbyVisionStatus

    /** A Dolby Vision decoder opened and rendered frames with the given profile/format. */
    data class Playing(val decoder: String, val inputFormat: String?, val profile: Int?) : NativeDolbyVisionStatus

    /** A Dolby Vision decoder was opened and refused or failed the film. */
    data class DecoderRefused(val decoder: String, val error: String, val inputFormat: String?) : NativeDolbyVisionStatus
}

/** Plain-words text describing [status] for the lab facts overlay and `OctavePlayer` log. */
fun nativeDolbyVisionStatusText(status: NativeDolbyVisionStatus): String = when (status) {
    is NativeDolbyVisionStatus.NoDecoderTried ->
        "no decoder was tried (${status.reason})"
    is NativeDolbyVisionStatus.Opening ->
        "opening ${status.decoder} (${status.inputFormat ?: "format unknown"})"
    is NativeDolbyVisionStatus.Playing ->
        "playing on ${status.decoder} (profile ${status.profile ?: "unknown"}; ${status.inputFormat ?: "format unknown"})"
    is NativeDolbyVisionStatus.DecoderRefused ->
        "decoder opened and refused the film: ${status.decoder} (${status.error})"
}

/**
 * Selects decoders for a video track. In native Dolby Vision mode, a Dolby Vision track bypasses
 * Media3's profile/level filtering and HEVC fallback so even a decoder that omits Profile 7 from
 * its advertised profile list (while still accepting Dolby Vision) is handed the unconverted stream.
 * Every other mode and every non-Dolby Vision track returns [defaultSelection] unchanged.
 */
@OptIn(UnstableApi::class)
internal fun selectVideoDecoders(
    context: Context,
    requireDolbyVisionOnly: Boolean,
    mediaCodecSelector: MediaCodecSelector,
    format: Format,
    requiresSecureDecoder: Boolean,
    tunneling: Boolean,
    defaultSelection: () -> List<MediaCodecInfo>,
): List<MediaCodecInfo> {
    if (!requireDolbyVisionOnly || format.sampleMimeType != MimeTypes.VIDEO_DOLBY_VISION) {
        return defaultSelection()
    }
    val dvDecoders = mediaCodecSelector.getDecoderInfos(
        MimeTypes.VIDEO_DOLBY_VISION,
        requiresSecureDecoder,
        tunneling,
    ).filter { it.mimeType == MimeTypes.VIDEO_DOLBY_VISION }
    return MediaCodecUtil.getDecoderInfosSortedByFormatSupport(context, dvDecoders, format)
}

/** Whether the native Dolby Vision RPU conversion library loaded on this device. */
fun profile7To81ConverterAvailable(): Boolean = DolbyVisionRpuNative.available

/**
 * Single answer for whether this device can convert Dolby Vision Profile 7 MEL to Profile 8.1:
 * the display reports Dolby Vision, the preferred Dolby Vision decoder(s) list Profile 8 without
 * listing Profile 7, and the native RPU conversion library loads.
 */
fun canConvertProfile7To81(
    displayRanges: Collection<DynamicRange>,
    dolbyVisionProfiles: Collection<Int>,
    converterAvailable: Boolean = DolbyVisionRpuNative.available,
): Boolean =
    converterAvailable &&
        DynamicRange.DOLBY_VISION in displayRanges &&
        8 in dolbyVisionProfiles &&
        7 !in dolbyVisionProfiles

/** Enhancement layer classification parsed live from the Dolby Vision RPU. */
enum class DolbyVisionEnhancementLayer { UNKNOWN, MEL, FEL }

/** Live diagnostics for client-side Dolby Vision Profile 7 to 8.1 conversion. */
data class DolbyVisionConversionFacts(
    val sourceCodecs: String,
    val targetCodecs: String,
    val enhancementLayer: DolbyVisionEnhancementLayer = DolbyVisionEnhancementLayer.UNKNOWN,
    val convertedAccessUnits: Long = 0,
    val strippedEnhancementUnits: Long = 0,
    val refusedAccessUnits: Long = 0,
    val fellBackToHdr10: Boolean = false,
    val fallbackReason: String? = null,
)

/** Seam for native Annex B access-unit RPU conversion so JVM tests can run without JNI. */
internal interface DolbyVisionAccessUnitConverter {
    val available: Boolean

    /**
     * Converts the Annex B access unit in `[offset, offset + size)` of [buffer] in place.
     * Writes `[profile, elType, rpuConverted, elStripped, rpuRefused]` into [statsOut].
     * Returns the new access unit size (>= 0), or a negative error code leaving [buffer] untouched.
     */
    fun convertAccessUnit(
        buffer: ByteBuffer,
        offset: Int,
        size: Int,
        capacity: Int,
        allowFel: Boolean,
        melConfirmed: Boolean,
        statsOut: IntArray,
    ): Int
}

internal object DolbyVisionRpuNative : DolbyVisionAccessUnitConverter {
    const val EL_UNKNOWN = 0
    const val EL_MEL = 1
    const val EL_FEL = 2

    const val ERR_INVALID_ARGS = -1
    const val ERR_CONVERT_FAILED = -2
    const val ERR_FEL_REJECTED = -3
    const val ERR_OVERFLOW = -4
    const val ERR_EL_UNKNOWN_REJECTED = -5

    const val STATS_LENGTH = 5

    override val available: Boolean by lazy {
        try {
            System.loadLibrary("octave_dovi")
            true
        } catch (_: UnsatisfiedLinkError) {
            false
        }
    }

    override fun convertAccessUnit(
        buffer: ByteBuffer,
        offset: Int,
        size: Int,
        capacity: Int,
        allowFel: Boolean,
        melConfirmed: Boolean,
        statsOut: IntArray,
    ): Int {
        if (!available) return ERR_INVALID_ARGS
        return nativeConvertAccessUnit(buffer, offset, size, capacity, allowFel, melConfirmed, statsOut)
    }

    @JvmStatic
    private external fun nativeConvertAccessUnit(
        buffer: ByteBuffer,
        offset: Int,
        size: Int,
        capacity: Int,
        allowFel: Boolean,
        melConfirmed: Boolean,
        statsOut: IntArray,
    ): Int
}

private const val PREFIX_DVHE_07 = "dvhe.07"
private const val PREFIX_DVH1_07 = "dvh1.07"

/** Whether [format] is an unencrypted, limited-range PQ (HDR10-compatible) Dolby Vision Profile 7 track. */
@OptIn(UnstableApi::class)
internal fun isConvertibleProfile7(format: Format): Boolean {
    if (format.sampleMimeType != MimeTypes.VIDEO_DOLBY_VISION) return false
    if (format.drmInitData != null) return false
    val colorInfo = format.colorInfo
    if (colorInfo != null) {
        if (colorInfo.colorRange == C.COLOR_RANGE_FULL) return false
        if (colorInfo.colorTransfer != Format.NO_VALUE && colorInfo.colorTransfer != C.COLOR_TRANSFER_ST2084) {
            return false
        }
    }
    return toProfile8Codecs(format.codecs) != null
}

/** Converts `dvhe.07.06` -> `dvhe.08.06` or `dvh1.07.09` -> `dvh1.08.09`; null for any other string. */
internal fun toProfile8Codecs(codecs: String?): String? {
    if (codecs == null) return null
    if (!codecs.startsWith(PREFIX_DVHE_07) && !codecs.startsWith(PREFIX_DVH1_07)) return null
    if (codecs.length > 7 && codecs[7] != '.') return null
    return codecs.substring(0, 5) + "08" + codecs.substring(7)
}

/** Rewrites [format]'s codec string to Profile 8 while keeping all other metadata intact. */
@OptIn(UnstableApi::class)
internal fun advertiseAsProfile8(format: Format): Format {
    if (!isConvertibleProfile7(format)) return format
    val target = toProfile8Codecs(format.codecs) ?: return format
    return format.buildUpon().setCodecs(target).build()
}

/**
 * Whether a playback failure should trigger transformation-scoped fallback from Profile 7 -> 8.1
 * conversion back to Media3's HEVC HDR10 base-layer path. Only picture-decoder failures (including
 * a decoder that fails to start) or an unavailable video track decoder on a rewritten session
 * qualify; unrelated network, source, audio, or subtitle failures never trigger conversion fallback.
 */
internal fun shouldTriggerConversionFallback(
    session: DolbyVisionConversionSession?,
    failure: PlayerFailure,
    videoTrackUnavailable: Boolean = false,
): Boolean {
    if (session == null || !session.wasRewritten) return false
    return failure == PlayerFailure.PICTURE_DECODER_FAILED ||
        (failure == PlayerFailure.DECODER_UNAVAILABLE && videoTrackUnavailable)
}

/** Snapshot of playback state preserved across a transformation-scoped HDR10 fallback reload. */
internal data class ConversionFallbackReload(
    val media: Media,
    val playWhenReady: Boolean,
    val subtitlePictures: SubtitlePictures?,
    val subtitleText: SubtitleText?,
)

internal fun buildConversionFallbackReload(
    media: Media,
    positionMs: Long,
    playWhenReady: Boolean,
    audioId: String?,
    subtitles: SubtitleChoice,
    chapters: List<Chapter>,
    subtitlePictures: SubtitlePictures?,
    subtitleText: SubtitleText?,
): ConversionFallbackReload = ConversionFallbackReload(
    media = Media(
        link = media.link,
        startPositionMs = positionMs.coerceAtLeast(0L),
        audioId = audioId,
        subtitles = subtitles,
        chapters = chapters,
        matchFrameRate = media.matchFrameRate,
        notSentAsIs = media.notSentAsIs,
        onlyReported = media.onlyReported,
        dolbyVisionProfile7Mode = DolbyVisionProfile7Mode.OFF,
    ),
    playWhenReady = playWhenReady,
    subtitlePictures = subtitlePictures,
    subtitleText = subtitleText,
)

/**
 * Per-load state shared between the extractor (which rewrites `Format.codecs`) and the codec adapter
 * (which rewrites Annex B RPU NALs and drops EL NALs before MediaCodec queues each frame).
 */
internal class DolbyVisionConversionSession(
    val mode: DolbyVisionProfile7Mode,
    private val converter: DolbyVisionAccessUnitConverter = DolbyVisionRpuNative,
    private val onStatsChanged: () -> Unit = {},
    private val onAbort: (String) -> Unit,
) {
    val active: Boolean get() = usesDolbyVisionConversion(mode) && converter.available
    val allowFel: Boolean get() = mode == DolbyVisionProfile7Mode.ALL_TO_8_1

    @Volatile
    var sourceCodecs: String? = null
        private set

    @Volatile
    var targetCodecs: String? = null
        private set

    val wasRewritten: Boolean get() = sourceCodecs != null && targetCodecs != null

    private val decoderAttached = AtomicBoolean(false)
    val wasDecoderAttached: Boolean get() = decoderAttached.get()

    private val elType = AtomicInteger(DolbyVisionRpuNative.EL_UNKNOWN)
    private val convertedUnits = AtomicLong(0)
    private val strippedElUnits = AtomicLong(0)
    private val refusedUnits = AtomicLong(0)
    private val aborted = AtomicBoolean(false)

    val isAborted: Boolean get() = aborted.get()

    @Volatile
    private var fellBack = false

    @Volatile
    private var fallbackReason: String? = null

    fun recordTrackRewrite(source: String, target: String) {
        sourceCodecs = source
        targetCodecs = target
        onStatsChanged()
    }

    fun matchesRewrittenFormat(codecs: String?): Boolean =
        wasRewritten && codecs != null && codecs == targetCodecs

    fun markDecoderAttached() {
        decoderAttached.set(true)
    }

    fun markFallback(reason: String) {
        fellBack = true
        fallbackReason = reason
    }

    /**
     * Converts `[offset, offset + size)` of [buffer] in place.
     *
     * Returns the converted byte length (`>= 0`) when safe to submit to the Profile 8.1 decoder, or
     * a negative error code when rejected, failed, or already aborted. Callers MUST NOT submit the
     * unchanged Profile 7 bytes when a negative value is returned.
     */
    fun filterAccessUnit(buffer: ByteBuffer, offset: Int, size: Int, statsScratch: IntArray): Int {
        if (!active || !wasRewritten) return size
        if (aborted.get()) return DolbyVisionRpuNative.ERR_CONVERT_FAILED
        statsScratch.fill(0)
        val melConfirmed = elType.get() == DolbyVisionRpuNative.EL_MEL
        val result = converter.convertAccessUnit(
            buffer = buffer,
            offset = offset,
            size = size,
            capacity = buffer.capacity(),
            allowFel = allowFel,
            melConfirmed = melConfirmed,
            statsOut = statsScratch,
        )
        var notify = false
        val detectedEl = statsScratch[1]
        if (detectedEl != DolbyVisionRpuNative.EL_UNKNOWN && elType.getAndSet(detectedEl) != detectedEl) {
            notify = true
        }
        if (result >= 0) {
            if (statsScratch[2] > 0 && convertedUnits.getAndAdd(statsScratch[2].toLong()) == 0L) {
                notify = true
            }
            if (statsScratch[3] > 0) strippedElUnits.addAndGet(statsScratch[3].toLong())
            if (statsScratch[4] > 0) refusedUnits.addAndGet(statsScratch[4].toLong())
            if (notify) onStatsChanged()
            return result
        }
        refusedUnits.incrementAndGet()
        val reason = abortReasonFor(result)
        if (aborted.compareAndSet(false, true)) {
            onAbort(reason)
        } else if (notify) {
            onStatsChanged()
        }
        return result
    }

    fun snapshot(): DolbyVisionConversionFacts? {
        val source = sourceCodecs ?: return null
        val target = targetCodecs ?: return null
        val layer = when (elType.get()) {
            DolbyVisionRpuNative.EL_MEL -> DolbyVisionEnhancementLayer.MEL
            DolbyVisionRpuNative.EL_FEL -> DolbyVisionEnhancementLayer.FEL
            else -> DolbyVisionEnhancementLayer.UNKNOWN
        }
        return DolbyVisionConversionFacts(
            sourceCodecs = source,
            targetCodecs = target,
            enhancementLayer = layer,
            convertedAccessUnits = convertedUnits.get(),
            strippedEnhancementUnits = strippedElUnits.get(),
            refusedAccessUnits = refusedUnits.get(),
            fellBackToHdr10 = fellBack,
            fallbackReason = fallbackReason,
        )
    }

    private fun abortReasonFor(code: Int): String = when (code) {
        DolbyVisionRpuNative.ERR_FEL_REJECTED -> "FEL detected in MEL-only mode"
        DolbyVisionRpuNative.ERR_EL_UNKNOWN_REJECTED -> "Unknown enhancement layer in MEL-only mode"
        DolbyVisionRpuNative.ERR_OVERFLOW -> "Converted RPU exceeded input buffer capacity"
        DolbyVisionRpuNative.ERR_CONVERT_FAILED -> "Profile 7 RPU conversion failed"
        else -> "Invalid Dolby Vision access unit buffer"
    }
}
