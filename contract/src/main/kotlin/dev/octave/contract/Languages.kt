package dev.octave.contract

// What the modes of [LanguagePreferences] can say, as the contract spells them.
const val AUDIO_ORIGINAL = "original"
const val AUDIO_PREFERRED = "preferred"
const val SUBTITLES_OFF = "off"
const val SUBTITLES_WHEN_NEEDED = "when-needed"
const val SUBTITLES_ALWAYS = "always"

/** The audio language to ask for; null for the film's own, and for a mode Octave doesn't know. */
val LanguagePreferences.audioLanguage: String?
    get() = preferredAudioLanguage.takeIf { audioMode == AUDIO_PREFERRED }

/** Whether subtitles are ever wanted; a mode Octave doesn't know wants none. */
val LanguagePreferences.wantsSubtitles: Boolean
    get() = subtitleMode == SUBTITLES_WHEN_NEEDED || subtitleMode == SUBTITLES_ALWAYS

/** A language without its script or region: "por" for "por-BR". */
fun baseLanguage(tag: String): String = tag.substringBefore('-').lowercase()
