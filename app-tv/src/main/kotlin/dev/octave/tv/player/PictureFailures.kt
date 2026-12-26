package dev.octave.tv.player

import dev.octave.contract.CannotPlay

// What a confirmed failure of a picture's decoder adds to the list of what this TV cannot play. The film's own picture
// is the version alone, which the contract reads as the picture as it is; a converted picture says it was converted.
internal fun failedPictureEntry(versionId: String, sent: String): CannotPlay? = when (sent) {
    PICTURE_AS_IT_IS -> CannotPlay(trackId = null, versionId = versionId)
    PICTURE_RE_ENCODED -> CannotPlay(picture = PICTURE_RE_ENCODED, trackId = null, versionId = versionId)
    else -> null
}
