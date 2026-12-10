package dev.octave.tv.sample

import androidx.annotation.StringRes
import dev.octave.contract.Action

// What Home's cards and rows hold, whether a server's titles or the debug build's invented sample.
data class SampleEpisode(val season: Int, val number: Int, val title: String? = null)

data class SampleProgress(val watched: Float, val minutesLeft: Int)

sealed interface SampleKind {
    data class Film(val year: Int?, val minutes: Int? = null) : SampleKind
    // A show's year, where its season count isn't known.
    data class Show(val seasons: Int?, val year: Int? = null) : SampleKind
    data class Episode(val episode: SampleEpisode) : SampleKind
}

// The invented pictures a title has, by their names in the app's `sample-art` assets: a 16:9 one, a poster, both or
// neither.
data class SampleArt(val wide: String? = null, val poster: String? = null)

data class SampleCard(
    val title: String,
    val kind: SampleKind,
    val note: String?,
    val progress: SampleProgress? = null,
    val art: SampleArt = SampleArt(),
    // The server's id for the title; a sample title's is its name.
    val id: String = title,
    // The server's id for the episode that plays, where the card is a show's: a show's own id plays nothing.
    val episodeId: String? = null,
)

// Why the server couldn't give a row, and what the viewer may do about it.
data class RowProblem(val reason: String, val action: Action)

data class SampleRow(
    @StringRes val heading: Int,
    // Wide cards for Continue watching; posters elsewhere.
    val wide: Boolean,
    val cards: List<SampleCard>,
    // Its order or reason, where it has one.
    @StringRes val order: Int? = null,
    // Set where the server couldn't give the row: it then has no cards.
    val problem: RowProblem? = null,
)
