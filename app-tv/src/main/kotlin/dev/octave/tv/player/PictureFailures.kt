package dev.octave.tv.player

import dev.octave.contract.CannotPlay
import dev.octave.session.SignIns
import dev.octave.tv.library.SignedInCall

private const val PICTURE_FIELD = "device.cannotPlay.picture"

// What a confirmed failure of a picture's decoder adds to the list of what this TV cannot play. The film's own picture
// is the version alone, which the contract reads as the picture as it is. A converted picture is named only where
// identity lists the picture field; elsewhere a bare entry would say the film's own picture failed, so none is made.
// Asks the server: call it off the main thread.
internal fun failedPictureEntry(signIns: SignIns, versionId: String, sent: String): CannotPlay? {
    if (sent == PICTURE_AS_IT_IS) return CannotPlay(trackId = null, versionId = versionId)
    if (sent != PICTURE_RE_ENCODED) return null
    val picks = startPlaybackPicks(SignedInCall(signIns)) ?: return null
    if (PICTURE_FIELD !in picks) return null
    return CannotPlay(picture = PICTURE_RE_ENCODED, trackId = null, versionId = versionId)
}
