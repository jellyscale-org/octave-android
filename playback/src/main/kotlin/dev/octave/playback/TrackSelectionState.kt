package dev.octave.playback

import dev.octave.contract.Playback
import dev.octave.contract.Track
import dev.octave.session.ServerAddress

// Holds the viewer's audio/subtitle picks, signs state, language hints, and what the last Play asked for.
internal class TrackSelectionState(
    languages: ViewerLanguages?,
    server: ServerAddress,
    initialSubtitleTrackId: String?,
    initialSubtitlesOff: Boolean,
) {
    val hints = LanguageHints(languages)
    val signs = Signs(languages, server) { drawsPictures }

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

    // The signs showing by themselves over the playback playing, and the ones it should say the server didn't play.
    var signsShown: String? = null
    var signsNotShown: PlaybackState.SignsNotShown? = null

    // The playback whose sound the player left for one it can't name: which signs fit it isn't known.
    var soundUnknownIn: String? = null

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

    fun goWithoutSigns(trackId: String, unavailable: Boolean) {
        signs.leaveOut(trackId)
        signsNotShown = PlaybackState.SignsNotShown(trackId, unavailable)
    }

    // The signs a Play can name before it is answered: it names a version heard from before, so its sound and tracks are
    // known. Under a limit another version may play, whose signs aren't these.
    fun signsToCarry(tracks: AskedTracks, limits: LimitAndVersionState): String? {
        val last = signs.lastHeard ?: return null
        // Until an answer says what plays, only a picked track tells the sound.
        if (tracks.audioTrackId == null && soundUnknownIn != null) return null
        val names = if (tracks.audioTrackId != null) limits.playedVersionId ?: limits.versionId else limits.versionId
        if (names != last.versionId || limits.activeLimit() != null) return null
        return signs.toName(last, tracks)
    }

    // What shows by itself over the playback playing, where that changes with no new Play.
    fun tellSigns(playback: Playback, waiting: Waiting?, tell: (PlaybackState) -> Unit) {
        if (waiting != null || subtitlePick != null || subtitlesOff) return
        // Subtitles the profile's languages asked for stay.
        if (playback.selectedSubtitleTrackId != null && signsShown == null) return
        if (signsOverPlaying(playback)?.id == signsShown) return
        val shows = signsUnnamed(playback)
        if (shows == null && signsShown == null) return
        signsShown = shows?.trackId
        tell(PlaybackState.SignsChanged(shows))
    }

    // The signs over `playback` that show with no Play naming them.
    // shortcut: text signs that only a Play brings wait for the next one after the sound changes inside a file; ask for
    // one then if files are seen without their signs' text.
    fun signsUnnamed(playback: Playback): PickedSubtitle? {
        if (subtitlePick != null || subtitlesOff) return null
        val track = signsOverPlaying(playback) ?: return null
        return signs.delivered(playback, track.id).takeUnless { it is PickedSubtitle.Text }
    }

    // None over a sound the player can't name.
    private fun signsOverPlaying(playback: Playback): Track? {
        if (playback.id == soundUnknownIn) return null
        return signs.over(playback, pick ?: playback.selectedAudioTrackId)
    }

    fun onDeliveryChanged(
        oldVersionId: String,
        newVersionId: String,
        oldAudioTrackId: String?,
        newAudioTrackId: String?,
    ) {
        // A subtitle track belongs to its version: the one kept is not in another.
        if (newVersionId != oldVersionId) subtitlePick = null
        if (pick != null && pick == oldAudioTrackId) pick = newAudioTrackId
    }
}
