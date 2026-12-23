package dev.octave.tv.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import dev.octave.contract.AUDIO_ORIGINAL
import dev.octave.contract.AUDIO_PREFERRED
import dev.octave.contract.LanguagePreferences
import dev.octave.contract.SUBTITLES_ALWAYS
import dev.octave.contract.SUBTITLES_OFF
import dev.octave.contract.SUBTITLES_WHEN_NEEDED
import dev.octave.contract.audioLanguage
import dev.octave.contract.wantsSubtitles
import dev.octave.tv.player.LANGUAGES_BY_ISO_3
import dev.octave.tv.player.languageNamed
import java.text.Collator
import java.util.Locale

// The rows under Languages, in the design's order.
internal enum class LanguageRow { Audio, Subtitles, SubtitleLanguage }

// Codes that stand for a group of languages, or that the server gives as another: a Tagalog track is Filipino, "fil".
private val NOT_OFFERED = setOf("bih", "hbs", "mol", "tgl")

private const val ENGLISH = "eng"

// Cantonese, Cebuano, Filipino and Hawaiian: languages films are in that have no two-letter code.
private val OFFERED_AS_WELL = setOf("yue", "ceb", "fil", "haw")

// The rows there is something to choose in: no language while subtitles are off.
internal val LanguagePreferences.rows: List<LanguageRow>
    get() = LanguageRow.entries.filter { it != LanguageRow.SubtitleLanguage || wantsSubtitles }

// The subtitles' language; the viewer's own, `interfaceLanguage`, where the profile keeps none.
internal fun LanguagePreferences.subtitleLanguage(interfaceLanguage: String): String =
    preferredSubtitleLanguage ?: interfaceLanguage

// What a row has now: a mode for Subtitles, a language for the others, none for the film's own audio.
internal fun LanguagePreferences.valueOf(row: LanguageRow, interfaceLanguage: String): String? = when (row) {
    LanguageRow.Audio -> audioLanguage
    LanguageRow.Subtitles -> if (wantsSubtitles) subtitleMode else SUBTITLES_OFF
    LanguageRow.SubtitleLanguage -> subtitleLanguage(interfaceLanguage)
}

// The whole set with one row changed. Subtitles turned on take a language with them; off, they keep it for next time.
internal fun LanguagePreferences.with(row: LanguageRow, value: String?, interfaceLanguage: String): LanguagePreferences =
    when (row) {
        LanguageRow.Audio ->
            copy(audioMode = if (value == null) AUDIO_ORIGINAL else AUDIO_PREFERRED, preferredAudioLanguage = value)
        LanguageRow.Subtitles -> {
            val started = interfaceLanguage.takeIf { value != SUBTITLES_OFF }
            copy(subtitleMode = value.orEmpty(), preferredSubtitleLanguage = preferredSubtitleLanguage ?: started)
        }
        LanguageRow.SubtitleLanguage -> copy(preferredSubtitleLanguage = value)
    }

// What a row's menu offers, in order.
internal fun LanguagePreferences.optionsOf(row: LanguageRow, viewer: Locale): List<String?> = when (row) {
    LanguageRow.Audio -> listOf(null) + languagesFor(viewer, audioLanguage)
    LanguageRow.Subtitles -> listOf(SUBTITLES_OFF, SUBTITLES_WHEN_NEEDED, SUBTITLES_ALWAYS)
    LanguageRow.SubtitleLanguage -> languagesFor(viewer, preferredSubtitleLanguage)
}

// The viewer's own language, as the contract spells it.
internal fun interfaceLanguage(viewer: Locale): String =
    runCatching { viewer.isO3Language }.getOrNull()?.takeIf { it.isNotEmpty() } ?: ENGLISH

// A language in the viewer's own; its code where the device has no name for it.
internal fun languageWords(tag: String, viewer: Locale): String = languageNamed(tag, tag, viewer) ?: tag

// The languages with a two-letter ISO 639-1 code, a good stand-in for the languages films are in, from each one's
// three-letter name to its code. A TV can name hundreds more, too many to walk through with a remote.
internal fun menuLanguages(codes: Map<String, String>): Set<String> =
    codes.filter { (language, code) -> code.length == 2 && language !in NOT_OFFERED }.keys + OFFERED_AS_WELL

// The viewer's own language, then the menu's others, A to Z in the viewer's own alphabet. The one `kept` is among them
// even where the menu wouldn't list it, as one kept with its region.
private fun languagesFor(viewer: Locale, kept: String?): List<String> {
    val own = interfaceLanguage(viewer)
    val listed = menuLanguages(LANGUAGES_BY_ISO_3).filter { languageNamed(it, null, viewer) != null }
    val others = (listed + listOfNotNull(kept)).distinct() - own
    val names = others.associateWith { languageWords(it, viewer) }
    return listOf(own) + others.sortedWith(compareBy(Collator.getInstance(viewer)) { names.getValue(it) })
}

// The menu open at one of the rows: what it offers, and which has focus, starting on the one in use.
internal class LanguageMenu(val row: LanguageRow, val options: List<String?>, val inUse: Int) {
    var index by mutableIntStateOf(inUse)
}
