package dev.octave.tv.sample

// Every build but debug: no Sample feature, so a release build never shows one (components.md, Sample mark).
internal object SampleFeatures {
    @Suppress("UNUSED_PARAMETER", "FunctionOnlyReturningConstant")
    fun film(title: String): SampleFilmExtras? = null

    @Suppress("UNUSED_PARAMETER", "FunctionOnlyReturningConstant")
    fun qualities(title: String): SampleQualities? = null
}
