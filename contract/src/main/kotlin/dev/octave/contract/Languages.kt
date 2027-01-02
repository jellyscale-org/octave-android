package dev.octave.contract

// What the modes of [LanguagePreferences] can say, as the contract spells them.
const val AUDIO_ORIGINAL = "original"
const val AUDIO_PREFERRED = "preferred"
const val SUBTITLES_OFF = "off"
const val SUBTITLES_WHEN_NEEDED = "when-needed"
const val SUBTITLES_ALWAYS = "always"

// What became of a subtitle wish on Play or getPlaybackDelivery. Open set: unknown values mean not shown.
const val WISH_SHOWN = "shown"
const val WISH_NOT_NEEDED = "not-needed"
const val WISH_NO_TRACK = "no-track"
const val WISH_NOT_DELIVERED = "not-delivered"

// What Play says of a kept sound or kept subtitles: applied, Off included, or in the film but not sent. Open set.
const val KEPT_USED = "used"
const val KEPT_NOT_DELIVERED = "not-delivered"

/** The audio language to ask for; null for the film's own, and for a mode Octave doesn't know. */
val LanguagePreferences.audioLanguage: String?
    get() = preferredAudioLanguage.takeIf { audioMode == AUDIO_PREFERRED }

/** Whether subtitles are ever wanted; a mode Octave doesn't know wants none. */
val LanguagePreferences.wantsSubtitles: Boolean
    get() = subtitleMode == SUBTITLES_WHEN_NEEDED || subtitleMode == SUBTITLES_ALWAYS

/** A language without its script or region: "por" for "por-BR". */
fun baseLanguage(tag: String): String = tag.substringBefore('-').lowercase()
