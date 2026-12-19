package dev.octave.tv.search

// The most the field holds, in characters, as the server takes it.
internal const val QUERY_LIMIT = 100

// What the server is asked for: no control characters, which it refuses, no spaces at either end, and no more than
// it takes.
internal fun cleanQuery(raw: String): String {
    val plain = raw.map { if (it.isISOControl()) ' ' else it }.joinToString("").trim()
    return plain.takeCharacters(QUERY_LIMIT).trim()
}

// A query with no letter or digit finds nothing, as the server says, so it is never sent.
internal fun findsNothing(query: String): Boolean = query.codePoints().noneMatch(Character::isLetterOrDigit)

// The first `count` characters, never splitting one that takes two code units.
internal fun String.takeCharacters(count: Int): String {
    if (codePointCount(0, length) <= count) return this
    return substring(0, offsetByCodePoints(0, count))
}
