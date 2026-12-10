package dev.octave.tv.sample

// Sample features: a film's genres, age rating and people, which the pinned contract doesn't serve yet. Only the
// debug build has this file; every other build has one that holds none, so a release build never shows them
// (components.md, Sample mark). Every person is invented, and their headshots are generated (README).
internal object SampleFeatures {
    fun film(title: String): SampleFilmExtras? = films[title]

    // Quality: the lighter pictures a playback can take, which jellyscale's contract doesn't offer yet.
    fun qualities(title: String): SampleQualities? = qualities[title]
}

private val qualities = mapOf(
    "Nine Winters North" to SampleQualities("4K HDR", listOf(1080, 720)),
    "Saltmarsh Radio" to SampleQualities("1080p", listOf(720)),
)

private val films = mapOf(
    "Nine Winters North" to SampleFilmExtras(
        genres = listOf("drama", "adventure"),
        ageRating = "12",
        people = listOf(
            SamplePerson("Ingrid Hale", listOf("Maren Voss"), "h-1.webp"),
            SamplePerson("Tomas Reyes", listOf("The pilot"), "h-2.webp"),
            SamplePerson("Ama Owusu", listOf("Kari")),
            SamplePerson("Lars Brekke", listOf("Her father"), "h-4.webp"),
            SamplePerson("Sofia Marchetti", listOf("Radio operator"), "h-5.webp"),
            SamplePerson("Jonah Nkemelu", listOf("Erik")),
            SamplePerson("Petra Lind", listOf("Director"), "h-3.webp"),
            SamplePerson("Ola Strand", listOf("Writer"), "h-6.webp"),
        ),
    ),
)
