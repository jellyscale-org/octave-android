package dev.octave.playback

import dev.octave.contract.LanguagePreferences
import dev.octave.contract.SUBTITLES_ALWAYS
import dev.octave.contract.SUBTITLES_WHEN_NEEDED
import dev.octave.contract.audioLanguage
import dev.octave.contract.wantsSubtitles

/**
 * What the viewer's profile says of languages. The call blocks on the server while a film waits to start, so it gives
 * up soon and answers null.
 */
interface ViewerLanguages {
    /** The languages the profile keeps. */
    fun preferences(): LanguagePreferences?
}

// The tracks and subtitle wishes one Play asks for: of each kind a track, or else wishes leaving the choice to the
// server.
internal data class AskedTracks(
    val audioTrackId: String? = null,
    val audioLanguage: String? = null,
    val subtitleTrackId: String? = null,
    val subtitleLanguage: String? = null,
    val subtitleMode: String? = null,
    val showSigns: Boolean = false,
    val subtitlesOff: Boolean = false,
)

// The one place that orders what a Play asks for, for audio and subtitles alike: the viewer's own pick, then the
// profile's languages and signs wish, then nothing, which leaves the choice to the server.
internal class LanguageHints(private val languages: ViewerLanguages?) {
    private var kept: LanguagePreferences? = null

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

    fun tracksFor(audioPick: String?, subtitlePick: String?, subtitlesOff: Boolean): AskedTracks {
        val noSubtitleWish = subtitlePick != null || subtitlesOff || subtitlesLeft
        val language = kept?.preferredSubtitleLanguage?.takeIf { !noSubtitleWish && kept?.wantsSubtitles == true }
        val mode = kept?.subtitleMode?.takeIf {
            language != null && (it == SUBTITLES_ALWAYS || it == SUBTITLES_WHEN_NEEDED)
        }
        return AskedTracks(
            audioTrackId = audioPick,
            audioLanguage = kept?.audioLanguage.takeIf { audioPick == null && !audioLeft },
            subtitleTrackId = subtitlePick,
            subtitleLanguage = language,
            subtitleMode = mode,
            showSigns = !noSubtitleWish,
            // Said outright, as a Play that only leaves the subtitle out gets what the server kept.
            subtitlesOff = subtitlesOff && subtitlePick == null,
        )
    }
}
