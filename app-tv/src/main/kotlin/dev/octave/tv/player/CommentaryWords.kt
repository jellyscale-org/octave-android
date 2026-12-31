package dev.octave.tv.player

import dev.octave.contract.Track
import dev.octave.tv.languageNamed
import dev.octave.tv.shownPlainly
import java.util.Locale

// A row's display and spoken label in Subtitles and audio.
// Non-commentary tracks carry `beneath = null`; commentaries carry the speaker title on line 1 (`displayTitle` adds a
// break opportunity after slashes between names) and the track label without purpose on line 2 (`beneath`).
internal data class AudioRowLabel(
    val title: String,
    val beneath: String? = null,
    val displayTitle: String = title,
) {
    val spoken: String get() = listOfNotNull(title, beneath).joinToString(" ")
    val inline: String get() = listOfNotNull(title, beneath).joinToString(", ")
}

// Strings needed to build commentary labels without Compose, so the rules can run in plain JVM unit tests.
internal data class CommentaryStrings(
    val only: String,
    val numbered: (Int) -> String,
    val prefixed: (String) -> String,
    val duplicate: (String, Int) -> String,
    val unknownLanguage: String,
    val mono: String,
    val stereo: String,
    val channels: (Int) -> String,
    val ac3: String,
    val eac3: String,
    val truehd: String,
    val dts: String,
    val dtsHdMa: String,
    val aac: String,
    val atmos: (String) -> String,
    val audioDescription: String,
    val hardOfHearing: String,
)

private const val MAX_RAW_LENGTH = 4096
private const val MAX_TITLE_LENGTH = 500
private val WHITESPACE = Regex("\\s+")
private val COMMENTARY_WORD = Regex("\\bcommentary\\b", RegexOption.IGNORE_CASE)
private val DIGITS = Regex("^#?\\d+$")
private val CHANNEL_LAYOUT = Regex("^\\d+\\.\\d+$")
private val COMPACT_CHANNELS = Regex("^\\d+ch$")
private val SAMPLE_RATE = Regex("^\\d+(?:\\.\\d+)?\\s*k?hz$")
private val BIT_RATE = Regex("^\\d+(?:\\.\\d+)?\\s*(?:kbps|kb/s|mbps|mb/s|bps|k)$")
private val DIALOGUE_LEVEL = Regex("^(?:dialnorm\\s*[:=]?\\s*)?[+-]?\\d+(?:\\.\\d+)?\\s*(?:db|lufs)$")
private val BCP47_TAG = Regex("^[a-z]{2,3}-[a-z0-9]{2,4}$")
private val EDGE_PUNCT = Regex("^[\\s()\\[\\]{},;:·|@\\-–—]+|[\\s()\\[\\]{},;:·|@\\-–—]+$")
private val PART_SPLIT = Regex("[\\s,;:·|@]+")
private val SLASH_NO_SPACE = Regex("/(?![\\s\\u200B])")
private val WORD_SPLIT = Regex("[^\\p{L}\\p{N}]+")
private val EX_WORD = Regex("\\bex\\b", RegexOption.IGNORE_CASE)

private val GENERIC_WORDS = setOf(
    "commentary", "commentaries", "audio", "track", "tracks",
)

private val MULTI_WORD_DETAILS = listOf(
    "dolby digital plus",
    "dolby digital ex",
    "dolby digital",
    "dolby truehd",
    "dolby atmos",
    "dts-hd ma",
    "dts-hd hra",
    "dual mono",
    "dial norm",
)

private val SINGLE_WORD_DETAILS = setOf(
    "dolby", "digital", "plus", "truehd", "atmos",
    "dd", "dd+", "ddp", "ac3", "ac-3", "eac3", "e-ac-3",
    "dts", "dts-hd", "dts-es", "dts:x", "dtsx",
    "aac", "he-aac", "lc-aac", "flac", "opus", "alac", "mp3", "vorbis", "pcm", "lpcm",
    "mono", "stereo", "surround", "dual",
    "ch", "chan", "chans", "channel", "channels",
    "dialnorm", "lossless", "hi-res", "96/24",
)

private val FORMAT_TOKENS = Regex(
    "(?:\\d+(?:\\.\\d+)?\\s*(?:k?hz|kbps|kb/s|mbps|mb/s|bps))|(?:[+-]?\\d+(?:\\.\\d+)?\\s*(?:db|lufs))",
)

// Builds display and spoken labels for every commentary track in `tracks`, in file order.
// Unnamed tracks are numbered by their 1-based position among all commentaries (named included), or just "Commentary"
// when the version has only one. Duplicates sharing both lines get " (2)", " (3)", and so on.
internal fun commentaryLabels(
    tracks: List<Track>,
    viewer: Locale,
    strings: CommentaryStrings,
): Map<String, AudioRowLabel> {
    val commentaries = tracks.filter { it.commentary }
    if (commentaries.isEmpty()) return emptyMap()
    val total = commentaries.size
    val languageWords = languageTokens(viewer)
    val base = commentaries.mapIndexed { index, track ->
        val cleaned = cleanCommentaryTitle(track.title, languageWords)
        val title = when {
            cleaned == null && total == 1 -> strings.only
            cleaned == null -> strings.numbered(index + 1)
            COMMENTARY_WORD.containsMatchIn(cleaned) -> cleaned
            else -> strings.prefixed(cleaned)
        }
        val beneath = commentaryBeneath(track, viewer, strings)
        track.id to AudioRowLabel(title, beneath, withSlashBreaks(title))
    }
    val seen = mutableMapOf<Pair<String, String>, Int>()
    return base.associate { (id, label) ->
        val key = label.title to label.beneath.orEmpty()
        val count = (seen[key] ?: 0) + 1
        seen[key] = count
        if (count == 1) id to label
        else {
            val numbered = strings.duplicate(label.title, count)
            id to label.copy(title = numbered, displayTitle = withSlashBreaks(numbered))
        }
    }
}

// Sanitizes a file's commentary title, drops sound-detail parts between spaced slashes, and returns null if nothing
// identifying who is speaking remains.
internal fun cleanCommentaryTitle(raw: String?, languageWords: Set<String> = languageTokens(Locale.getDefault())): String? {
    val bounded = raw.orEmpty().take(MAX_RAW_LENGTH)
    val plain = shownPlainly(bounded).replace(WHITESPACE, " ").trim()
    if (plain.isEmpty()) return null
    val kept = plain.split(" / ")
        .map { it.trim() }
        .filter { it.isNotEmpty() && !isSoundDetailPart(it, languageWords) }
    if (kept.isEmpty()) return null
    val joined = kept.joinToString(" / ").trim()
    if (isOnlyGenericWords(joined, languageWords)) return null
    return joined.take(MAX_TITLE_LENGTH).trimEnd()
}

private fun isSoundDetailPart(part: String, languageWords: Set<String>): Boolean {
    var rest = part.trim().replace(EDGE_PUNCT, "").lowercase(Locale.ROOT)
    if (rest.isEmpty()) return true
    for (phrase in MULTI_WORD_DETAILS) {
        rest = rest.replace(Regex("\\b${Regex.escape(phrase)}\\b"), " ")
    }
    rest = rest.replace(FORMAT_TOKENS, " ").replace(EDGE_PUNCT, "")
    if (rest.isBlank()) return true
    val tokens = rest.split(PART_SPLIT).filter { it.isNotEmpty() }
    return tokens.all { isSoundDetailToken(it, languageWords) }
}

private fun isSoundDetailToken(token: String, languageWords: Set<String>): Boolean {
    val trimmed = token.replace(EDGE_PUNCT, "")
    if (trimmed.isEmpty()) return true
    return trimmed in SINGLE_WORD_DETAILS ||
        trimmed in languageWords ||
        CHANNEL_LAYOUT.matches(trimmed) ||
        COMPACT_CHANNELS.matches(trimmed) ||
        SAMPLE_RATE.matches(trimmed) ||
        BIT_RATE.matches(trimmed) ||
        DIALOGUE_LEVEL.matches(trimmed) ||
        BCP47_TAG.matches(trimmed)
}

private fun isOnlyGenericWords(title: String, languageWords: Set<String>): Boolean {
    val words = title.lowercase(Locale.ROOT).split(WORD_SPLIT).filter { it.isNotEmpty() }
    if (words.isEmpty()) return true
    return words.all { word ->
        word in GENERIC_WORDS ||
            word in SINGLE_WORD_DETAILS ||
            word in languageWords ||
            DIGITS.matches(word)
    }
}

private fun commentaryBeneath(track: Track, viewer: Locale, strings: CommentaryStrings): String {
    val language = languageNamed(track.language, null, viewer) ?: strings.unknownLanguage
    val channels = commentaryChannels(track.channels, strings)
    val head = if (channels != null) "$language $channels" else language
    val format = commentaryFormat(track, strings)
    val parts = buildList {
        add(head)
        if (format != null) add(format)
        if (track.audioDescription) add(strings.audioDescription)
        if (track.hearingImpaired) add(strings.hardOfHearing)
    }
    return parts.joinToString(", ")
}

private fun commentaryChannels(count: Int?, strings: CommentaryStrings): String? = when (count) {
    null, 0 -> null
    1 -> strings.mono
    2 -> strings.stereo
    6 -> "5.1"
    7 -> "6.1"
    8 -> "7.1"
    else -> if (count > 0) strings.channels(count) else null
}

private fun commentaryFormat(track: Track, strings: CommentaryStrings): String? {
    val profile = track.profile.orEmpty()
    val base = when {
        track.codec == "truehd" -> strings.truehd
        track.codec == "eac3" -> strings.eac3
        track.codec == "ac3" -> if (EX_WORD.containsMatchIn(profile)) "${strings.ac3} EX" else strings.ac3
        track.codec == "dts" -> when {
            profile.contains("DTS:X", ignoreCase = true) -> "DTS:X"
            profile.equals("DTS-HD MA", ignoreCase = true) -> strings.dtsHdMa
            profile.equals("DTS-HD HRA", ignoreCase = true) -> "DTS-HD HRA"
            else -> strings.dts
        }
        track.codec == "aac" -> strings.aac
        track.codec == "flac" -> "FLAC"
        track.codec == "opus" -> "Opus"
        track.codec == "alac" -> "ALAC"
        track.codec == "mp3" -> "MP3"
        track.codec == "vorbis" -> "Vorbis"
        track.codec.startsWith("pcm_") -> "PCM"
        else -> null
    } ?: return null
    return if (track.atmos == true && (track.codec == "truehd" || track.codec == "eac3")) {
        strings.atmos(base)
    } else {
        base
    }
}

private fun withSlashBreaks(title: String): String = title.replace(SLASH_NO_SPACE, "/\u200B")

// Full language names (in English and the viewer's locale) and 3-letter ISO codes.
// Two-letter codes are omitted so short English words like "by", "in", "it", "no", "or" are never dropped.
private fun languageTokens(viewer: Locale): Set<String> = buildSet {
    for (code in Locale.getISOLanguages()) {
        val locale = Locale.forLanguageTag(code)
        runCatching { locale.isO3Language }.getOrNull()
            ?.takeIf { it.length == 3 }
            ?.let { add(it.lowercase(Locale.ROOT)) }
        locale.getDisplayLanguage(Locale.ENGLISH)
            .takeIf { it.length >= 3 }
            ?.let { add(it.lowercase(Locale.ROOT)) }
        locale.getDisplayLanguage(viewer)
            .takeIf { it.length >= 3 }
            ?.let { add(it.lowercase(Locale.ROOT)) }
    }
    // Common non-standard ISO 639-2 bibliographic codes used by MKV/ffprobe.
    addAll(listOf("fre", "ger", "chi", "cze", "dut", "gre", "ice", "mac", "may", "per", "rum", "slo", "tib", "wel"))
}
