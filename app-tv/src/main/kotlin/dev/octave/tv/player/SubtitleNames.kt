package dev.octave.tv.player

import dev.octave.contract.Track
import dev.octave.player.SubtitleTrack
import dev.octave.tv.languageNamed
import dev.octave.tv.localeOf
import java.util.Locale

// What a subtitle track is called, the same wherever it is named: the language, then the region or written form where
// tracks in that language differ, then what the track is for. A track's title is never shown; it is only read for the
// words below. The server's language code and flags come first.

// The words a name is made of, in the viewer's language.
internal interface SubtitleWords {
    val unknownLanguage: String
    val cantonese: String
    val mandarin: String
    val simplified: String
    val traditional: String
    val hongKong: String

    fun subtitlesForced(language: String): String
    fun subtitlesForDeaf(language: String): String
    fun subtitlesForcedAndDeaf(language: String): String
    fun subtitlesCommentary(language: String): String
    fun alsoCommentary(name: String): String
    fun languageVariant(language: String, variant: String): String
    fun textCopy(name: String): String
    fun numbered(name: String, number: Int): String
}

// What a name is read from.
private data class Naming(
    val language: String?,
    val title: String?,
    val forced: Boolean,
    val forDeaf: Boolean,
    val commentary: Boolean,
    val textCopy: Boolean = false,
)

// A server's subtitle tracks in the order the viewer reads them, true duplicates as one: of tracks alike in everything
// but their id, the first, or the one `preferred` names (the one showing or asked for) in the first one's place.
internal fun listedSubtitles(tracks: List<Track>, viewer: Locale, unknownLanguage: String, preferred: Set<String>): List<Track> =
    sortedSubtitles(
        tracks = tracks,
        viewer = viewer,
        unknownLanguage = unknownLanguage,
        language = { it.language },
        forced = { it.forced },
        forDeaf = { it.hearingImpaired },
        tieBreak = { !it.text },
    )
        .groupBy(::sameRow)
        .values
        .map { alike -> alike.firstOrNull { it.id in preferred } ?: alike.first() }

// A copy of a duplicate picture track is a duplicate too, whichever of the two it was read from.
private fun sameRow(track: Track) = track.copy(id = "", derivedFrom = track.derivedFrom?.let { "" })

// Each server track's name by its id. A hidden duplicate has the name of the row it is listed as.
internal fun serverSubtitleNames(tracks: List<Track>, viewer: Locale, words: SubtitleWords): Map<String, String> {
    val listed = listedSubtitles(tracks, viewer, words.unknownLanguage, preferred = emptySet())
    val naming = listed.map {
        Naming(
            language = it.language,
            title = it.title,
            forced = it.forced || it.signsAndSongs == true,
            forDeaf = it.hearingImpaired,
            commentary = it.commentary,
            textCopy = it.derivedFrom != null,
        )
    }
    val names = listed.map(::sameRow).zip(namesOf(naming, viewer, words)).toMap()
    return tracks.associate { it.id to names.getValue(sameRow(it)) }
}

// The same for the tracks the player itself lists, for a film with none from a server.
internal fun playerSubtitleNames(tracks: List<SubtitleTrack>, viewer: Locale, words: SubtitleWords): Map<String, String> {
    val listed = sortedSubtitles(
        tracks = tracks,
        viewer = viewer,
        unknownLanguage = words.unknownLanguage,
        language = { it.language },
        forced = { it.forced },
        forDeaf = { it.forDeaf },
    )
    val naming = listed.map { Naming(it.language, it.name, it.forced, it.forDeaf, it.commentary) }
    return listed.map { it.id }.zip(namesOf(naming, viewer, words)).toMap()
}

// Names in list order; those that would read alike are numbered from the second.
private fun namesOf(tracks: List<Naming>, viewer: Locale, words: SubtitleWords): List<String> {
    val variants = tracks.map { variantOf(it) }
    val differing = variants.groupBy { it.language }.filterValues { it.distinct().size > 1 }.keys
    val names = tracks.zip(variants) { track, variant ->
        val language = variant.language?.let { languageNamed(it, null, viewer) } ?: words.unknownLanguage
        val shown = if (variant.language in differing) variant.words(viewer, words) else variant.alwaysShown(words)
        val named = if (shown.isEmpty()) language else words.languageVariant(language, shown.joinToString(", "))
        val purposed = withPurposes(named, track, words)
        if (track.textCopy) words.textCopy(purposed) else purposed
    }
    return names.mapIndexed { index, name ->
        val alike = names.subList(0, index).count { it == name }
        if (alike == 0) name else words.numbered(name, alike + 1)
    }
}

// The base language with what tells one of its tracks from another: Cantonese or Mandarin, the script, the region.
private data class Variant(
    val language: String?,
    val spoken: Spoken?,
    val spokenFromCode: Boolean,
    val script: String,
    val region: String,
) {
    // Cantonese is always named, and so is whatever a language code of its own names.
    fun alwaysShown(words: SubtitleWords): List<String> {
        if (spoken == null) return emptyList()
        if (spoken == Spoken.Mandarin && !spokenFromCode) return emptyList()
        return listOf(spoken.word(words))
    }

    fun words(viewer: Locale, words: SubtitleWords): List<String> = listOfNotNull(
        spoken?.word(words),
        scriptName(viewer, words),
        regionName(viewer, words),
    )

    private fun scriptName(viewer: Locale, words: SubtitleWords): String? = when (script) {
        "" -> null
        "Hans" -> words.simplified
        "Hant" -> words.traditional
        else -> Locale.Builder().setScript(script).build().getDisplayScript(viewer)
    }

    private fun regionName(viewer: Locale, words: SubtitleWords): String? = when (region) {
        "" -> null
        // The platform's own name for it is longer.
        "HK" -> words.hongKong
        else -> Locale.Builder().setRegion(region).build().getDisplayCountry(viewer)
    }
}

private enum class Spoken(val word: (SubtitleWords) -> String) {
    Cantonese({ it.cantonese }),
    Mandarin({ it.mandarin }),
}

private val SPOKEN_CODES = mapOf("yue" to Spoken.Cantonese, "cmn" to Spoken.Mandarin)

private fun spokenCode(tag: String): Spoken? = SPOKEN_CODES[tag.substringBefore('-').lowercase(Locale.ROOT)]

// Cantonese and Mandarin are Chinese, so they are named and listed as it.
internal fun chineseTag(tag: String): String = if (spokenCode(tag) == null) tag else "zh" + tag.drop(3)

private fun variantOf(track: Naming): Variant {
    val fromCode = track.language?.let(::spokenCode)
    val tag = track.language?.let { localeOf(chineseTag(it)) }
    val language = tag?.language?.takeIf { it.isNotEmpty() && it != "und" }
    val title = track.title.orEmpty()
    val chinese = language == "zh"
    return Variant(
        language = language,
        spoken = fromCode ?: if (chinese) clueIn(title, SPOKEN_CLUES) else null,
        spokenFromCode = fromCode != null,
        script = tag?.script.orEmpty().ifEmpty { if (chinese) clueIn(title, SCRIPT_CLUES).orEmpty() else "" },
        region = tag?.country.orEmpty().ifEmpty { titleRegion(title, language).orEmpty() },
    )
}

// A list's words as whole words, ignoring case.
private fun word(words: String) = Regex("(?<![\\p{L}\\p{N}])(?:$words)(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE)

private fun <T> clueIn(title: String, clues: List<Pair<Regex, T>>): T? =
    clues.firstOrNull { it.first.containsMatchIn(title) }?.second

private val SPOKEN_CLUES = listOf(word("cantonese") to Spoken.Cantonese, word("mandarin") to Spoken.Mandarin)
private val SCRIPT_CLUES = listOf(word("simplified") to "Hans", word("traditional") to "Hant")
private val CHINESE_REGION_CLUES = listOf(word("hong[ -]?kong") to "HK", word("taiwan") to "TW")
private val REGION_CLUES = listOf(
    word("latin[ -]?american?|latino|latam") to "419",
    word("castilian|castellano|spain") to "ES",
    word("brazilian|brazil") to "BR",
    word("portugal") to "PT",
    word("canadian|canada") to "CA",
    word("parisian|france") to "FR",
    word("united states") to "US",
    word("united kingdom") to "GB",
)
private val EUROPEAN = word("european")
private val EUROPEAN_REGIONS = mapOf("es" to "ES", "pt" to "PT")

private fun titleRegion(title: String, language: String?): String? {
    val chinese = if (language == "zh") clueIn(title, CHINESE_REGION_CLUES) else null
    if (chinese != null) return chinese
    return clueIn(title, REGION_CLUES) ?: EUROPEAN_REGIONS[language]?.takeIf { EUROPEAN.containsMatchIn(title) }
}

private val DEAF_WORDS = word("sdh|cc|hi")
private val SIGNS_WORDS = word("forced|signs|songs")
private val COMMENTARY_WORDS = word("commentary")

// A title such as "Non-Forced", "Dialogue & Signs" or "Full + Signs" names a track with all the dialogue.
private val ALL_DIALOGUE_WORDS = word("full|dialogue|dialog|non[ -]?forced|not forced")

private fun withPurposes(name: String, track: Naming, words: SubtitleWords): String {
    val title = track.title.orEmpty()
    val signs = track.forced || (SIGNS_WORDS.containsMatchIn(title) && !ALL_DIALOGUE_WORDS.containsMatchIn(title))
    val deaf = track.forDeaf || DEAF_WORDS.containsMatchIn(title)
    val commentary = track.commentary || COMMENTARY_WORDS.containsMatchIn(title)
    val purposed = when {
        signs && deaf -> words.subtitlesForcedAndDeaf(name)
        signs -> words.subtitlesForced(name)
        deaf -> words.subtitlesForDeaf(name)
        commentary -> return words.subtitlesCommentary(name)
        else -> return name
    }
    return if (commentary) words.alsoCommentary(purposed) else purposed
}
