package dev.octave.tv.library

import dev.octave.tv.R
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleRow
import java.util.Calendar
import java.util.Locale
import kotlin.random.Random

internal const val GENRE_ROWS_MAX = 4
internal const val GENRE_TRIES_MAX = 8
internal const val GENRE_ROW_MIN_TITLES = 6
internal const val GENRE_ROW_MAX_TITLES = 20
internal const val GENRE_SOURCE_LIMIT = 200

// Local calendar day key so genre choices and order refresh daily for the viewer's evening.
internal fun currentLocalDayKey(): Long {
    val calendar = Calendar.getInstance()
    return calendar.get(Calendar.YEAR) * 1_000L + calendar.get(Calendar.DAY_OF_YEAR)
}

// Deterministic FNV-1a 64-bit hash combining the profile key, optional genre, and day.
internal fun dailySeed(key: String, dayKey: Long): Long {
    var hash = -0x340d631b7bdddcdbL
    val input = "$dayKey|$key"
    for (character in input) {
        hash = hash xor character.code.toLong()
        hash *= 0x100000001b3L
    }
    return hash
}

// Deduplicates genres case-insensitively keeping the library's first spelling, then shuffles for this profile and day.
internal fun mergeAndShuffleGenres(
    filmGenres: List<String>,
    showGenres: List<String>,
    profileKey: String,
    dayKey: Long,
): List<String> {
    val seen = HashSet<String>()
    val merged = ArrayList<String>()
    for (raw in filmGenres + showGenres) {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) continue
        if (seen.add(trimmed.lowercase(Locale.ROOT))) {
            merged.add(trimmed)
        }
    }
    return merged.shuffled(Random(dailySeed("genres|$profileKey", dayKey)))
}

// Builds one genre row after removing excluded IDs (Continue watching and earlier genre rows). Ranks each title by a
// daily per-profile hash so watching or starting one title leaves the rest of the row in the same order, with only
// the next ranked title filling the gap. Returns null when fewer than six titles remain without reserving them.
internal fun buildGenreRow(
    genre: String,
    cards: List<SampleCard>,
    excludedIds: Set<String>,
    profileKey: String,
    dayKey: Long,
): SampleRow? {
    val normalizedGenre = genre.lowercase(Locale.ROOT)
    val remaining = cards
        .distinctBy { it.id }
        .filter { it.id !in excludedIds }
    if (remaining.size < GENRE_ROW_MIN_TITLES) return null
    val picked = remaining
        .sortedBy { card -> dailySeed("item|$profileKey|$normalizedGenre|${card.id}", dayKey) }
        .take(GENRE_ROW_MAX_TITLES)
    return SampleRow(R.string.heading_genre_unwatched, wide = false, cards = picked, genre = genre)
}
