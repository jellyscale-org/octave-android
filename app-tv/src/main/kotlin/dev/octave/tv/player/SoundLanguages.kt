package dev.octave.tv.player

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util

// Whether two values differ where both sides state one.
internal fun <Value> differ(one: Value?, other: Value?) = one != null && other != null && one != other

// Two tags differ only where both name a language, and another one: at the start, or within it, as Croatian and
// Serbian do in "hbs-hrv" and "hbs-srp".
internal fun differingLanguages(one: String, other: String): Boolean {
    val (language, within) = languageOf(one)
    val (otherLanguage, otherWithin) = languageOf(other)
    return differ(language, otherLanguage) || differ(within, otherWithin)
}

// A tag in the form the player's Format writes it, where "eng" is "en" and "hrv" is "hbs-hrv": its language, none if
// undetermined, and the three-letter one within it, if any. A region or script says nothing.
@OptIn(UnstableApi::class)
private fun languageOf(tag: String): Pair<String?, String?> {
    val parts = Util.normalizeLanguageCode(tag).split('-')
    val language = parts.first().takeIf { it.isNotEmpty() && it != "und" }
    val within = parts.getOrNull(1)?.takeIf { it.length == 3 && it.all(Char::isLetter) }
    return language to within
}
