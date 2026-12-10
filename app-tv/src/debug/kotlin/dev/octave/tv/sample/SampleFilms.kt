package dev.octave.tv.sample

import dev.octave.tv.player.TestFilm

// Every sample film plays the one invented test film (README, Test film). Only the debug build has this file and the
// film; every other build has one that holds none, so a release build carries no film and plays nothing.
internal object SampleFilms {
    fun film(title: String): TestFilm? = TEST_FILM
}

private val TEST_FILM = TestFilm("test-films/test-film.mkv", lengthMs = 90_000)
