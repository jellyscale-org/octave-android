package dev.octave.playback

import dev.octave.contract.LanguagePreferences
import dev.octave.contract.Playback
import dev.octave.contract.SUBTITLES_ALWAYS
import dev.octave.contract.SUBTITLES_WHEN_NEEDED
import dev.octave.contract.Track
import dev.octave.contract.audioLanguage
import dev.octave.contract.baseLanguage

/**
 * What the viewer's profile says of languages, and the languages the title's audio is in. Each call blocks on the
 * server while a film waits to start, so each gives up soon and answers null.
 */
interface ViewerLanguages {
    /** The languages the profile keeps. */
    fun preferences(): LanguagePreferences?

    /** Every track of the title's version, as getTitle lists them. */
    fun tracks(versionId: String): List<Track>?
}

// The tracks one Play asks for: of each kind a track, or else a language as a hint, or neither.
internal data class AskedTracks(
    val audioTrackId: String? = null,
    val audioLanguage: String? = null,
    val subtitleTrackId: String? = null,
    val subtitleLanguage: String? = null,
)

// The one place that orders what a Play asks for, for audio and subtitles alike: the viewer's own pick, then the
// profile's languages, then nothing, which leaves the choice to the server.
internal class LanguageHints(private val languages: ViewerLanguages?) {
    private var kept: LanguagePreferences? = null

    // The audio of the version that played last, and whether what played of it needs subtitles.
    private var audioTracks = emptyList<Track>()
    private var needed = false

    // The player couldn't play the audio asked for by its language, or the viewer switched from it in the file.
    private var audioLeft = false

    // The server refused the subtitles asked for by their language.
    private var subtitlesLeft = false

    /** Asks for the languages, unless they are known already. */
    fun load() {
        kept = kept ?: languages?.preferences()
    }

    fun leaveAudio() {
        audioLeft = true
    }

    fun leaveSubtitles() {
        subtitlesLeft = true
    }

    fun tracksFor(audioPick: String?, subtitlePick: String?, subtitlesOff: Boolean) = AskedTracks(
        audioTrackId = audioPick,
        audioLanguage = kept?.audioLanguage.takeIf { audioPick == null && !audioLeft },
        subtitleTrackId = subtitlePick,
        subtitleLanguage = subtitleLanguage(audioPick).takeIf { subtitlePick == null && !subtitlesOff && !subtitlesLeft },
    )

    /** Hears what plays, which says whether subtitles are needed over it. */
    fun hear(playback: Playback, tracks: List<Track>) {
        if (kept?.subtitleMode != SUBTITLES_WHEN_NEEDED) return
        audioTracks = tracks.filter { it.kind == "audio" }
        val named = playback.selectedAudioTrackId
        needed = neededOver(audioTracks.firstOrNull { if (named == null) it.default else it.id == named })
    }

    private fun subtitleLanguage(audioPick: String?): String? {
        val language = kept?.preferredSubtitleLanguage
        return when (kept?.subtitleMode) {
            SUBTITLES_ALWAYS -> language
            SUBTITLES_WHEN_NEEDED -> language.takeIf { neededFor(audioPick) }
            else -> null
        }
    }

    // As far as it is known before Play answers: over the audio picked, or else over what played last.
    private fun neededFor(audioPick: String?): Boolean {
        val picked = audioTracks.firstOrNull { it.id == audioPick } ?: return needed
        return neededOver(picked)
    }

    // Audio in no known language counts as one the viewer may not follow.
    private fun neededOver(audio: Track?): Boolean {
        val spoken = audio?.language ?: return true
        return baseLanguage(spoken) != kept?.preferredSubtitleLanguage?.let(::baseLanguage)
    }
}
