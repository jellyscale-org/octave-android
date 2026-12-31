package dev.octave.tv.player

import dev.octave.contract.CannotPlay
import dev.octave.contract.FailedTransformation
import dev.octave.player.DolbyVisionProfile7Mode
import dev.octave.player.PlayerState

internal const val TRANSFORM_76_TO_81 = "7.6->8.1"
internal const val TRANSFORM_76_TO_HDR10 = "7.6->hdr10"

// What a confirmed failure of a picture's decoder adds to the list of what this TV cannot play. The film's own picture
// is the version alone, which the contract reads as the picture as it is; a converted picture says it was converted.
internal fun failedPictureEntry(versionId: String, sent: String): CannotPlay? = when (sent) {
    PICTURE_AS_IT_IS -> CannotPlay(trackId = null, versionId = versionId)
    PICTURE_RE_ENCODED -> CannotPlay(picture = PICTURE_RE_ENCODED, trackId = null, versionId = versionId)
    else -> null
}

// Parses a contract transform label such as "7.6->hdr10" into the matching FailedTransformation entry.
internal fun failedTransformationEntry(
    versionId: String,
    transform: String?,
    reason: String? = null,
): FailedTransformation? {
    val parts = transform?.split("->", limit = 2) ?: return null
    if (parts.size != 2 || parts[0].isBlank() || parts[1].isBlank()) return null
    return FailedTransformation(versionId = versionId, from = parts[0], to = parts[1], reason = reason)
}

// Enables Profile 7 MEL -> 8.1 conversion strictly when the Play answer explicitly chose the 7.6->8.1 route.
internal fun dolbyVisionProfile7ModeFor(transform: String?): DolbyVisionProfile7Mode =
    if (transform == TRANSFORM_76_TO_81) DolbyVisionProfile7Mode.MEL_TO_8_1 else DolbyVisionProfile7Mode.OFF

internal fun hasFellBackToHdr10(state: PlayerState): Boolean =
    state.dolbyVisionFallback != null || state.picture?.dolbyVisionConversion?.fellBackToHdr10 == true

// Only a picture actively converting frames (and not after an HDR10 fallback) counts as 7.6->8.1 playing.
internal fun isActivelyConvertingTo81(state: PlayerState): Boolean {
    val conversion = state.picture?.dolbyVisionConversion ?: return false
    return !hasFellBackToHdr10(state) && conversion.convertedAccessUnits > 0
}

// If a 7.6->8.1 play already fell back to HDR10, a subsequent HDR10 picture failure blames 7.6->hdr10.
internal fun effectiveFailureTransform(serverTransform: String?, fellBackToHdr10: Boolean): String? {
    if (serverTransform == TRANSFORM_76_TO_81 && fellBackToHdr10) return TRANSFORM_76_TO_HDR10
    return serverTransform
}

// Maps the player's internal fallback reason string to a concise contract reason code.
internal fun failedTransformationReason(fallbackReason: String?): String = when {
    fallbackReason == null -> "transform-failed"
    fallbackReason.startsWith("FEL detected") -> "fel-detected"
    fallbackReason.startsWith("Unknown enhancement layer") -> "unknown-enhancement-layer"
    fallbackReason.startsWith("Dolby Vision decoder failed") -> "decoder-failed"
    else -> "transform-failed"
}
