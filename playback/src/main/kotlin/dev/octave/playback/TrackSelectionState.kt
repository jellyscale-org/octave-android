package dev.octave.playback

import dev.octave.contract.Playback
import dev.octave.contract.TrackDelivery
import dev.octave.session.ServerAddress

// Holds the viewer's audio/subtitle picks, failed signs, language hints, and what the last Play asked for.
internal class TrackSelectionState(
    languages: ViewerLanguages?,
    private val server: ServerAddress,
    initialSubtitleTrackId: String?,
    initialSubtitlesOff: Boolean,
) {
    val hints = LanguageHints(languages)

    // Signs tracks that failed or were refused in this viewing, so they are not tried or reported again.
    private val leftOutSubtitles = mutableSetOf<String>()

    // The viewer's audio track, for this viewing only: every Play from it asks for it, restarts included. Until there is
    // one, Play asks by the profile's languages.
    var pick: String? = null

    // The player couldn't switch to a picked sound inside the file, which a Play asking for it would only send again:
    // every Play of this viewing from then takes a stream only, which carries the sound.
    var streamOnly = false

    // The viewer's subtitle track, for this viewing only, as the audio pick is: every Play from it asks for it, and Off
    // drops it. The player entry brings one back after Android rebuilt the app.
    var subtitlePick: String? = initialSubtitleTrackId

    // Subtitles are off, as the viewer turned them or a pick that didn't play left them: the profile's languages bring
    // none back.
    var subtitlesOff: Boolean = initialSubtitlesOff

    // The subtitle showing by the server's wishes over the playback playing, and any signs it should say didn't play.
    var automaticSubtitleShown: String? = null
    var signsNotShown: PlaybackState.SignsNotShown? = null

    // What the last Play asked for, for the playback it brought.
    var asked = AskedTracks()

    // Whether that Play said this device draws timed pictures.
    var drawsPictures = false

    fun pickSubtitles(trackId: String) {
        subtitlePick = trackId
        subtitlesOff = false
    }

    fun dropSubtitles() {
        subtitlePick = null
        subtitlesOff = true
    }

    fun resetForOutOfDate() {
        pick = null
        streamOnly = false
        subtitlePick = null
    }

    fun isLeftOut(trackId: String): Boolean = trackId in leftOutSubtitles

    fun leaveOutSigns(trackId: String) {
        leftOutSubtitles += trackId
        if (automaticSubtitleShown == trackId) automaticSubtitleShown = null
    }

    fun goWithoutSigns(trackId: String, unavailable: Boolean) {
        leftOutSubtitles += trackId
        signsNotShown = PlaybackState.SignsNotShown(trackId, unavailable)
    }

    // The switchable audio delivery entry for [soundId] on [playback], if any.
    fun audioDelivery(playback: Playback, soundId: String): TrackDelivery? =
        playback.audio.firstOrNull { it.trackId == soundId && it.delivery != "unavailable" }

    // How [playback] delivers [trackId] without a new Play.
    fun delivered(playback: Playback, trackId: String): PickedSubtitle? {
        val link = linkOf(playback, server) ?: return null
        return pickedSubtitleOf(playback, server, link, trackId)
    }

    fun onDeliveryChanged(
        oldVersionId: String,
        newVersionId: String,
        oldAudioTrackId: String?,
        newAudioTrackId: String?,
        newSubtitleTrackId: String?,
    ) {
        // A subtitle track belongs to its version: the one kept is not in another.
        if (newVersionId != oldVersionId) subtitlePick = null
        if (pick != null && pick == oldAudioTrackId) pick = newAudioTrackId
        if (subtitlePick == null && !subtitlesOff) {
            automaticSubtitleShown = newSubtitleTrackId?.takeUnless(::isLeftOut)
        }
    }
}
