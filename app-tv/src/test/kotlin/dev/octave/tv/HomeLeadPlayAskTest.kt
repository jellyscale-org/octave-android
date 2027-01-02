package dev.octave.tv

import dev.octave.catalog.ContinueEntry
import dev.octave.contract.Episode
import dev.octave.contract.PictureFormat
import dev.octave.contract.Show
import dev.octave.tv.home.leadPlayAsk
import dev.octave.tv.home.playAsk
import dev.octave.tv.library.Loaded
import dev.octave.tv.library.TitleData
import dev.octave.tv.library.chooseLead
import dev.octave.tv.library.continueCard
import dev.octave.tv.sample.SampleArt
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleEpisodeFacts
import dev.octave.tv.sample.SampleKind
import dev.octave.tv.sample.SampleProgress
import dev.octave.tv.sample.SampleSeason
import dev.octave.tv.sample.SampleShowPage
import dev.octave.tv.sample.SampleTitle
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeLeadPlayAskTest {
    @Test
    fun resumingALeadFilmKeepsItsKnownRange() {
        val sdrLead = SampleCard(
            title = "Quiet Film",
            kind = SampleKind.Film(year = 2021, minutes = 95, inSdr = true),
            note = null,
            progress = SampleProgress(watched = 0.4f, minutesLeft = 57),
            id = "film-1",
        )
        val unknownLead = sdrLead.copy(kind = SampleKind.Film(year = 2021, minutes = 95, inSdr = false))

        assertTrue(leadPlayAsk(sdrLead)!!.listedSdr)
        assertFalse(leadPlayAsk(unknownLead)!!.listedSdr)
    }

    // The two ways an episode plays from Home: Continue watching's, and a recently added show's first.
    @Test
    fun anEpisodePlayedFromHomeKeepsItsListedRange() {
        val sdr = listOf(PictureFormat(hdr = "sdr", size = "1080p"))
        val show = Show(id = "show-1", name = "The Harbour", poster = null, widePicture = null, year = 2012)
        val episode = Episode(
            id = "episode-1",
            lastNumber = null,
            name = null,
            number = 1,
            pictureFormats = sdr,
            ready = true,
            seasonName = null,
            seasonNumber = 1,
            seasonSpecials = false,
            showName = "The Harbour",
        )
        val resumed = continueCard(ContinueEntry.OfEpisode(show, episode, positionMs = 120_000, lengthMs = null))
        val facts = SampleEpisodeFacts(1, "Pilot", 45, id = "episode-1", inSdr = true)
        val page = SampleShowPage(
            show = SampleTitle.Show("The Harbour", seasons = 1, episodeMinutes = null, poster = null, id = "show-1"),
            note = null,
            art = SampleArt(),
            firstYear = 2012,
            lastYear = null,
            seasons = listOf(SampleSeason(number = 1, episodes = listOf(facts))),
        )
        val added = resumed.copy(progress = null, firstEpisode = null)
        val lead = chooseLead(listOf(added)) { Loaded.Ready(TitleData.Show(page)) }!!

        assertTrue(leadPlayAsk(resumed)!!.listedSdr)
        assertTrue(playAsk(resumed).listedSdr)
        assertTrue(leadPlayAsk(lead)!!.listedSdr)
    }
}
