package dev.octave.catalog

import dev.octave.contract.EpisodeDetails
import dev.octave.contract.FilmDetails
import dev.octave.contract.SeasonDetails
import dev.octave.contract.ShowDetails
import dev.octave.contract.decodeEpisodeDetails
import dev.octave.contract.decodeFilmDetails
import dev.octave.contract.decodeSeasonDetails
import dev.octave.contract.decodeShowDetails
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/**
 * One title's details, shaped by the kind the server answered.
 *
 * The id is the one the server answered: a title joined into another answers under that one's id.
 */
sealed interface TitleDetails {
    val id: String

    data class Film(val details: FilmDetails) : TitleDetails {
        override val id: String get() = details.id
    }

    data class Show(val details: ShowDetails) : TitleDetails {
        override val id: String get() = details.id
    }

    data class Season(val details: SeasonDetails) : TitleDetails {
        override val id: String get() = details.id
    }

    data class Episode(val details: EpisodeDetails) : TitleDetails {
        override val id: String get() = details.id
    }
}

/** Reads a title's details: the answer's own kind says which shape it has. */
internal fun decodeTitleDetails(body: String): TitleDetails {
    val kind = titleKind(body) ?: throw IllegalArgumentException("the answer names no kind of title")
    return when (kind) {
        "film" -> TitleDetails.Film(decodeFilmDetails(body))
        "show" -> TitleDetails.Show(decodeShowDetails(body))
        "season" -> TitleDetails.Season(decodeSeasonDetails(body))
        "episode" -> TitleDetails.Episode(decodeEpisodeDetails(body))
        else -> throw IllegalArgumentException("the answer names an unknown kind of title")
    }
}

// The contract matches field names in any capitals, so the kind may be spelled in any capitals too.
private fun titleKind(body: String): String? {
    val answer = Json.parseToJsonElement(body).jsonObject
    val kinds = answer.filterKeys { it.equals("kind", ignoreCase = true) }
    if (kinds.size != 1) return null
    val kind = kinds.values.first()
    if (kind !is JsonPrimitive || !kind.isString) return null
    return kind.content
}
