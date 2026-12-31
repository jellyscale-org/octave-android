package dev.octave.tv.library

import dev.octave.contract.FilmDetails
import dev.octave.contract.ShowDetails
import dev.octave.tv.sample.SampleFacts
import dev.octave.tv.sample.SamplePerson
import dev.octave.tv.shownPlainly

// The most cast names a page shows, as many as the contract says the server gives.
private const val MOST_CAST = 10

private val spaces = Regex("\\s+")

// TMDB's words as plain text, never read as markup: line breaks and tabs become spaces, invisible marks such as bidi
// overrides are left out, and runs of spaces are one. None where nothing is left.
internal fun plainFact(words: String?): String? {
    if (words == null) return null
    return shownPlainly(words.replace(spaces, " ")).replace(spaces, " ").takeIf { it.isNotEmpty() }
}

// A film's TMDB facts, each only where it says something. None where it gives none, or where the address they come
// from isn't known, since the page names it under them.
internal fun filmFacts(details: FilmDetails, from: String?): SampleFacts? {
    if (from == null) return null
    val director = plainFact(details.director)
    val cast = details.cast.orEmpty().mapNotNull(::plainFact).take(MOST_CAST)
    val facts = SampleFacts(
        from,
        genres = details.genres.orEmpty().mapNotNull(::plainFact).distinct(),
        director = director,
        studio = plainFact(details.studio),
        people = listOfNotNull(director?.let { SamplePerson(it, directs = true) }) + cast.map { SamplePerson(it) },
    )
    return facts.takeIf { it.saysAnything() || plainFact(details.description) != null }
}

// A show's TMDB facts, each only where it says something, without a TMDB score. Creator takes the director's place.
internal fun showFacts(details: ShowDetails, from: String?): SampleFacts? {
    if (from == null) return null
    val creator = plainFact(details.creator)
    val cast = details.cast.orEmpty().mapNotNull(::plainFact).take(MOST_CAST)
    val facts = SampleFacts(
        from,
        genres = details.genres.orEmpty().mapNotNull(::plainFact).distinct(),
        creator = creator,
        studio = plainFact(details.studio),
        people = listOfNotNull(creator?.let { SamplePerson(it, creates = true) }) + cast.map { SamplePerson(it) },
    )
    val hasShownEpisodeFacts = details.seasons.any { season -> season.episodes.any { !it.still.isNullOrBlank() } }
    return facts.takeIf { it.saysAnything() || plainFact(details.description) != null || hasShownEpisodeFacts }
}

// The description, which shows only with the address it comes from.
internal fun filmDescription(details: FilmDetails, from: String?): String? = from?.let { plainFact(details.description) }

internal fun showDescription(details: ShowDetails, from: String?): String? = from?.let { plainFact(details.description) }

private fun SampleFacts.saysAnything(): Boolean =
    genres.isNotEmpty() || director != null || creator != null || studio != null || people.isNotEmpty()
