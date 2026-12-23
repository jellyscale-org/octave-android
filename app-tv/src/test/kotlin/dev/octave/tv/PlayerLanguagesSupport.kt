package dev.octave.tv

import dev.octave.tv.accounts.MAYA

// The profile keeps these: an audio language, and one for its subtitles, which always show unless `subtitleMode` says.
internal fun PlaybackJellyscale.keep(audio: String? = null, subtitles: String? = null, subtitleMode: String = "always") {
    val audioPart = audio?.let { """"audioMode":"preferred","preferredAudioLanguage":"$it"""" } ?: """"audioMode":"original""""
    val subtitlePart =
        subtitles?.let { """"subtitleMode":"$subtitleMode","preferredSubtitleLanguage":"$it"""" } ?: """"subtitleMode":"off""""
    languages[MAYA] = "{$audioPart,$subtitlePart}"
}
