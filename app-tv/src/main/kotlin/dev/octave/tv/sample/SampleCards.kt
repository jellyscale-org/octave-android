package dev.octave.tv.sample

import androidx.annotation.StringRes

// What Home's cards and rows hold, whether a server's titles or the debug build's invented sample.
data class SampleEpisode(val season: Int, val number: Int, val title: String? = null)

// The viewer's place in a title: how much of it is watched, from 0 to 1, and the minutes left. Both are none where the
// server doesn't give the length, and then nothing draws the place, though Resume still starts there. A title not yet
// `started` has no place to draw or resume: Play starts it, with all its minutes left.
data class SampleProgress(val watched: Float?, val minutesLeft: Int?, val started: Boolean = true)

// What Play on a show's card plays: its first episode ready to play, or the one Continue watching names, by its
// season's and its own number, none where the server numbers it not, with its running time where reported, the
// server's id, none for a sample episode, and its name where it has one. `inSdr` is as on a film.
data class SampleFirstEpisode(
    val season: Int,
    val number: Int?,
    val minutes: Int?,
    val id: String?,
    val name: String? = null,
    val inSdr: Boolean = false,
)

sealed interface SampleKind {
    // `inSdr`: whichever version plays is listed in SDR; false too where nothing lists its range.
    data class Film(val year: Int?, val minutes: Int? = null, val inSdr: Boolean = false) : SampleKind
    // A show's year, where its season count isn't known.
    data class Show(val seasons: Int?, val year: Int? = null) : SampleKind
    data class Episode(val episode: SampleEpisode) : SampleKind
}

// The invented pictures a title has, by their names in the app's `sample-art` assets: a 16:9 one, a poster, both or
// neither. `lettered`: the 16:9 one carries the title's own lettering.
data class SampleArt(val wide: String? = null, val poster: String? = null, val lettered: Boolean = false)

data class SampleCard(
    val title: String,
    val kind: SampleKind,
    val note: String?,
    val progress: SampleProgress? = null,
    val art: SampleArt = SampleArt(),
    // The server's id for the title; a sample title's is its name.
    val id: String = title,
    // The episode that plays, where the card is a show's and it is known: a show's own id plays nothing.
    val firstEpisode: SampleFirstEpisode? = null,
)

data class SampleRow(
    @StringRes val heading: Int,
    // Wide cards for Continue watching; posters elsewhere.
    val wide: Boolean,
    val cards: List<SampleCard>,
    // Set on genre rows, filling `heading` as the row's label and keeping each row's key unique.
    val genre: String? = null,
) {
    val key: String get() = genre?.let { "genre:$it" } ?: heading.toString()
}
