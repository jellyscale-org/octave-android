package dev.octave.tv.search

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import android.icu.text.MessageFormat
import dev.octave.tv.sample.SampleTitle
import dev.octave.tv.sharedWords
import dev.octave.design.R as SharedR

// What a result says under its title, since results mix films and shows: its kind, its year, and a film's label,
// "Film · 1982 · The Final Cut". Only what the server reports.
@Composable
internal fun searchMeta(title: SampleTitle): String {
    val pair = stringResource(SharedR.string.format_fact_pair)
    val locale = LocalConfiguration.current.locales[0]
    return resultFacts(title).reduce { first, rest ->
        MessageFormat(pair, locale).format(mapOf("first" to first, "rest" to rest))
    }
}

// What a screen reader says for a result: its whole name, then the same facts.
@Composable
internal fun searchSpoken(title: SampleTitle): String {
    val name = if (title.poster == null) {
        sharedWords(SharedR.string.a11y_type_card, "title" to title.title)
    } else {
        title.title
    }
    return (listOf(name) + resultFacts(title)).joinToString(", ")
}

@Composable
private fun resultFacts(title: SampleTitle): List<String> = when (title) {
    is SampleTitle.Film -> listOfNotNull(stringResource(SharedR.string.kind_film), title.year?.toString(), title.label)
    is SampleTitle.Show -> listOfNotNull(stringResource(SharedR.string.kind_show), title.year?.toString())
}
