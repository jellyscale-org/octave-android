package dev.octave.tv.grid

import android.icu.text.Collator
import androidx.annotation.StringRes
import dev.octave.tv.sample.SampleTitle
import java.text.Normalizer
import java.util.Locale
import dev.octave.design.R as SharedR

// The orders Sort offers, in its order.
internal enum class Sort(@StringRes val words: Int, val byTitle: Boolean) {
    TitleAscending(SharedR.string.sort_title_ascending, byTitle = true),
    TitleDescending(SharedR.string.sort_title_descending, byTitle = true),
    NewestAdded(SharedR.string.sort_newest_added, byTitle = false),
    OldestAdded(SharedR.string.sort_oldest_added, byTitle = false),
}

// The quick filters that turn on and off. All and Finish by are not toggles.
internal enum class Toggle { NotWatched, InProgress }

// `#` for anything that does not start with A to Z, then the alphabet.
internal val LETTERS: List<Char> = listOf('#') + ('A'..'Z')

private val leadingArticle = Regex("^(the|a|an)\\s+", RegexOption.IGNORE_CASE)

// Leading articles are ignored, as the server's title sort does: The Paper Orchard files under P.
internal fun sortTitle(title: String): String = title.replaceFirst(leadingArticle, "")

internal fun letterOf(title: String): Char {
    // An accented first letter files under its plain letter.
    val decomposed = Normalizer.normalize(sortTitle(title).take(1), Normalizer.Form.NFD)
    val first = decomposed.firstOrNull()?.uppercaseChar() ?: return '#'
    if (first in 'A'..'Z') return first
    return '#'
}

// What a grid shows: the titles that pass every filter in use, in the order chosen. `titles` is newest added first.
internal fun browse(
    titles: List<SampleTitle>,
    sort: Sort,
    toggles: Set<Toggle>,
    locale: Locale,
    passesFinishBy: (SampleTitle) -> Boolean,
): List<SampleTitle> {
    val shown = titles.filter { title -> passesFinishBy(title) && toggles.all { it.passes(title) } }
    return when (sort) {
        Sort.TitleAscending -> shown.sortedWith(byTitle(locale))
        Sort.TitleDescending -> shown.sortedWith(byTitle(locale)).asReversed()
        Sort.NewestAdded -> shown
        Sort.OldestAdded -> shown.asReversed()
    }
}

// Titles compared as people read them, in the device's language.
private fun byTitle(locale: Locale): Comparator<SampleTitle> {
    val collator = Collator.getInstance(locale)
    return Comparator { first, second -> collator.compare(sortTitle(first.title), sortTitle(second.title)) }
}

// A title in progress has not been watched yet, so Not watched yet keeps it.
private fun Toggle.passes(title: SampleTitle): Boolean = when (this) {
    Toggle.NotWatched -> !title.watched
    Toggle.InProgress -> title.inProgress
}

// Where each letter's titles start in the list as shown: the first title under it. Letters with none are absent.
internal fun letterStarts(shown: List<SampleTitle>): Map<Char, Int> {
    val starts = mutableMapOf<Char, Int>()
    shown.forEachIndexed { index, title -> starts.putIfAbsent(letterOf(title.title), index) }
    return starts
}
