package dev.octave.tv.player

import dev.octave.catalog.Catalog
import dev.octave.catalog.CatalogResult
import dev.octave.catalog.TitleDetails
import dev.octave.playback.KeptTracks
import dev.octave.playback.TrackPick
import dev.octave.session.SignedInServer
import dev.octave.tv.PlaybackRuntime
import dev.octave.tv.library.SignedInCall

// Keeps the sound and subtitles the viewer picks with the profile, for the next play of the film or of the show. One
// that can't be kept is dropped without a word: the film plays on as picked.
internal class ChoiceKeeper(private val signedIn: SignedInServer?, private val request: PlayRequest) {
    // Only the saving thread reads or sets it.
    private var kept: KeptTracks? = null

    fun keep(pick: TrackPick) = PlaybackRuntime.saves.execute { tracks()?.keep(pick) }

    // The sound last kept can't play on this TV, so the one kept before it is kept again.
    fun takeBackSound() = PlaybackRuntime.saves.execute { kept?.takeBackSound() }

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
