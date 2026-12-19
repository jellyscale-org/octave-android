package dev.octave.tv.sample

// A title in Films or Shows, whether a server's or the debug build's invented sample.
sealed interface SampleTitle {
    // The server's id for the title; a sample title's is its name.
    val id: String

    val title: String

    // The poster's name in the app's `sample-art` assets; none for a type card.
    val poster: String?

    // The wide picture's name in the app's `sample-art` assets, drawn in the plate; the server serves none in its
    // lists yet.
    val wide: String?

    // What the title is about, shown in the plate; none where the server doesn't say.
    val note: String?

    // Played to the end: a show is played once every episode is.
    val watched: Boolean

    // Where the viewer is in the film, or in the show's episode under way.
    val place: SampleProgress?

    // Started and not played to the end.
    val inProgress: Boolean

    // How long it still runs if started now: from the viewer's place, else the film or the show's next episode. None
    // where the server doesn't say.
    val minutesToGo: Int?

    data class Film(
        override val title: String,
        val year: Int?,
        val minutes: Int?,
        override val poster: String? = null,
        override val watched: Boolean = false,
        override val place: SampleProgress? = null,
        override val id: String = title,
        override val wide: String? = null,
        override val note: String? = null,
        // What tells it from another film of the same name and year, "The Final Cut"; shown in search results.
        val label: String? = null,
    ) : SampleTitle {
        override val inProgress get() = place != null && !watched
        override val minutesToGo get() = place?.minutesLeft ?: minutes
    }

    data class Show(
        override val title: String,
        val seasons: Int?,
        // The running time of the episode that plays next.
        val episodeMinutes: Int?,
        override val poster: String? = null,
        val newEpisode: Boolean = false,
        override val watched: Boolean = false,
        override val place: SampleProgress? = null,
        // Some episodes played, none under way.
        val partWay: Boolean = false,
        override val id: String = title,
        // Its first year, shown where its season count isn't known.
        val year: Int? = null,
        override val wide: String? = null,
        override val note: String? = null,
    ) : SampleTitle {
        override val inProgress get() = (place != null || partWay) && !watched
        override val minutesToGo get() = place?.minutesLeft ?: episodeMinutes
    }
}
