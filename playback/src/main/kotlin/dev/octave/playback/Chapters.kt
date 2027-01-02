package dev.octave.playback

import dev.octave.contract.Chapter

private const val READY = "ready"

/** A chapter of the version playing. [startMs] is on the player's own clock; a null [name] or [picture]: it has none. */
data class FilmChapter(val startMs: Long, val name: String?, val picture: String?)

/**
 * Where [chapters], as the title's details list them for the version playing, are in this playback, in order of their
 * start. A picture state this release doesn't know counts as no picture.
 */
fun StartedPlayback.placed(chapters: List<Chapter>): List<FilmChapter> =
    chapters.sortedBy { it.startMs }.map { chapter ->
        FilmChapter(
            startMs = playerClock.at(chapter.startMs.toLong()),
            name = chapter.name?.takeIf { it.isNotBlank() },
            picture = chapter.picture.takeIf { chapter.pictureState == READY },
        )
    }

/** The place in [chapters] of the one playing at [positionMs]; null before the first, or without chapters. */
fun chapterPlaying(chapters: List<FilmChapter>, positionMs: Long): Int? =
    chapters.indexOfLast { it.startMs <= positionMs }.takeIf { it >= 0 }
