package dev.octave.tv.title

import dev.octave.tv.sample.EpisodeAt
import dev.octave.tv.sample.SampleEpisodeFacts
import dev.octave.tv.sample.SampleFirstEpisode
import dev.octave.tv.sample.SampleShowPage

// Where on the show's page the episode Continue watching resumes is: found by its id, else by its season's number and
// its own. None where the page doesn't list it, or it has neither id nor number to find it by.
internal fun SampleShowPage.resumeEpisode(resume: SampleFirstEpisode): EpisodeAt? {
    resume.id?.let { id -> episodeWith { it.id == id }?.let { return it } }
    val number = resume.number ?: return null
    val season = seasons.indexOfFirst { it.number == resume.season }
    if (season < 0) return null
    val episode = seasons[season].episodes.indexOfFirst { it.number == number }
    if (episode < 0) return null
    return EpisodeAt(season, episode)
}

private fun SampleShowPage.episodeWith(test: (SampleEpisodeFacts) -> Boolean): EpisodeAt? {
    seasons.forEachIndexed { season, it ->
        val episode = it.episodes.indexOfFirst(test)
        if (episode >= 0) return EpisodeAt(season, episode)
    }
    return null
}
