package dev.octave.tv.sample

import dev.octave.tv.player.TestFilm

// No test film outside the debug build (README, Test film).
internal object SampleFilms {
    @Suppress("UNUSED_PARAMETER", "FunctionOnlyReturningConstant")
    fun film(title: String): TestFilm? = null
}
