package dev.octave.tv.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.octave.catalog.Catalog
import dev.octave.catalog.CatalogResult
import dev.octave.catalog.TitleDetails
import dev.octave.contract.KEPT_USED
import dev.octave.contract.KeptChoice
import dev.octave.playback.KeptTracks
import dev.octave.playback.TrackPick
import dev.octave.session.SignedInServer
import dev.octave.tv.PlaybackRuntime
import dev.octave.tv.library.SignedInCall

// Whether the sound, and the subtitles or Off, in use are the ones kept for the film or show: as Play answered, or as
// the save of a pick made since did.
internal class KeptInUse {
    var sound by mutableStateOf(false)
    var subtitles by mutableStateOf(false)
    val any: Boolean get() = sound || subtitles

    // A part Play leaves out was named in the request, so what its own save answered stands.
    fun played(kept: KeptChoice?) {
        kept?.audio?.let { sound = it == KEPT_USED }
        kept?.subtitles?.let { subtitles = it == KEPT_USED }
    }
}

// Keeps the sound and subtitles the viewer picks with the profile, for the next play of the film or of the show. One
// that can't be kept is dropped without a word: the film plays on as picked.
internal class ChoiceKeeper(
    private val signedIn: SignedInServer?,
    private val request: PlayRequest,
    private val inUse: KeptInUse,
) {
    // Only the saving thread reads or sets these. `soundBefore`: whether the sound before the last one picked was kept.
    private var kept: KeptTracks? = null
    private var soundBefore = false

    fun keep(pick: TrackPick) = PlaybackRuntime.saves.execute {
        val isKept = tracks()?.keep(pick) == true
        if (pick is TrackPick.Sound) {
            soundBefore = inUse.sound
            inUse.sound = isKept
        } else {
            inUse.subtitles = isKept
        }
    }

    // The sound last kept can't play on this TV, so the one kept before it is kept again.
    fun takeBackSound() = PlaybackRuntime.saves.execute {
        kept?.takeBackSound()
        inUse.sound = soundBefore
    }

    private fun tracks(): KeptTracks? {
        if (signedIn == null) return null
        return kept ?: keptUnder()?.let { KeptTracks(SignedInPlayback(signedIn), it) }?.also { kept = it }
    }

    // A film's choice is its own; an episode's is its show's, which a card on Home doesn't name.
    private fun keptUnder(): String? {
        val titleId = request.titleId ?: return null
        if (request.kind != KIND_EPISODE) return titleId
        request.showId?.let { return it }
        val title = (Catalog(SignedInCall { signedIn }).getTitle(titleId) as? CatalogResult.Ok)?.value
        return (title as? TitleDetails.Episode)?.details?.showId
    }
}
