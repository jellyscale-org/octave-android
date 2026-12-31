package dev.octave.tv.player

import dev.octave.contract.CannotPlay
import dev.octave.contract.FailedTransformation

// What a confirmed failure of a picture's decoder adds to the list of what this TV cannot play. The film's own picture
// is the version alone, which the contract reads as the picture as it is; a converted picture says it was converted.
internal fun failedPictureEntry(versionId: String, sent: String): CannotPlay? = when (sent) {
    PICTURE_AS_IT_IS -> CannotPlay(trackId = null, versionId = versionId)
    PICTURE_RE_ENCODED -> CannotPlay(picture = PICTURE_RE_ENCODED, trackId = null, versionId = versionId)
    else -> null
}

// Parses a contract transform label such as "7.6->hdr10" into the matching FailedTransformation entry.
internal fun failedTransformationEntry(versionId: String, transform: String?): FailedTransformation? {
    val parts = transform?.split("->", limit = 2) ?: return null
    if (parts.size != 2 || parts[0].isBlank() || parts[1].isBlank()) return null
    return FailedTransformation(versionId = versionId, from = parts[0], to = parts[1])
}
