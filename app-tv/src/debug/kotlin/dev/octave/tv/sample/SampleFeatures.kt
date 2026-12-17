package dev.octave.tv.sample

// Sample features, which the pinned contract doesn't serve yet. Only the debug build has this file; every other build
// has one that holds none, so a release build never shows them.
internal object SampleFeatures {
    // Quality: the lighter pictures a playback can take, which jellyscale's contract doesn't offer yet.
    fun qualities(title: String): SampleQualities? = qualities[title]
}

private val qualities = mapOf(
    "Nine Winters North" to SampleQualities("4K HDR", listOf(1080, 720)),
    "Saltmarsh Radio" to SampleQualities("1080p", listOf(720)),
)
