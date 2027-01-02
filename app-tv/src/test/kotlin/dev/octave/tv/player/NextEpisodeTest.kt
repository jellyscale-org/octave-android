package dev.octave.tv.player

import dev.octave.contract.Episode
import dev.octave.contract.PictureFormat
import dev.octave.contract.Season
import dev.octave.contract.ShowDetails
import dev.octave.player.PlayerPhase
import dev.octave.tv.KeyGate
import dev.octave.tv.sample.SampleArt
import dev.octave.tv.sample.SampleEpisodeFacts
import dev.octave.tv.sample.SampleSeason
import dev.octave.tv.sample.SampleShowPage
import dev.octave.tv.sample.SampleTitle
import dev.octave.tv.title.PageRow
import dev.octave.tv.title.ShowPageState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NextEpisodeTest {
    private fun episode(
        id: String,
        number: Int,
        name: String? = "Episode $number",
        ready: Boolean = true,
        seasonNumber: Int = 1,
        specials: Boolean = false,
    ) = Episode(
        id = id,
        lastNumber = null,
        name = name,
        number = number,
        ready = ready,
        seasonName = if (specials) "Specials" else "Season $seasonNumber",
        seasonNumber = seasonNumber,
        seasonSpecials = specials,
        showName = "Saltmarsh Radio",
    )

    private fun season(id: String, number: Int, episodes: List<Episode>, specials: Boolean = false) = Season(
        episodes = episodes,
        id = id,
        name = if (specials) "Specials" else "Season $number",
        number = number,
        specials = specials,
    )

    private fun show(vararg seasons: Season) = ShowDetails(
        id = "show-1",
        kind = "show",
        name = "Saltmarsh Radio",
        poster = null,
        seasons = seasons.toList(),
        widePicture = null,
        year = 2024,
    )

    private val sampleNext = NextEpisode(
        id = "s2e5",
        showId = "show-1",
        showName = "Saltmarsh Radio",
        seasonNumber = 2,
        seasonSpecials = false,
        episodeNumber = 5,
        title = "The Long Wave",
    )

    @Test
    fun nextInSameSeason() {
        val show = show(season("s1", 1, listOf(episode("e1", 1), episode("e2", 2, "Low Tide"))))
        val next = nextEpisodeAfter(show, "e1")
        assertEquals("e2", next?.id)
        assertEquals(1, next?.seasonNumber)
        assertEquals(2, next?.episodeNumber)
        assertEquals("Low Tide", next?.title)
    }

    @Test
    fun theNextEpisodePlaysWithItsListedRange() {
        val listed = episode("e2", 2).copy(pictureFormats = listOf(PictureFormat(hdr = "sdr", size = "1080p")))
        val show = show(season("s1", 1, listOf(episode("e1", 1), listed)))

        assertTrue(nextEpisodeAfter(show, "e1")!!.toPlayAsk(SampleArt(), 0).listedSdr)
    }

    @Test
    fun crossesRegularSeasonsAndNeverOffersSpecials() {
        val show = show(
            season("s1", 1, listOf(episode("s1e1", 1, seasonNumber = 1))),
            season("sp", 0, listOf(episode("sp1", 1, "Bonus", seasonNumber = 0, specials = true)), specials = true),
            season("s2", 2, listOf(episode("s2e1", 1, "First Light", seasonNumber = 2))),
        )
        val next = nextEpisodeAfter(show, "s1e1")
        assertEquals("s2e1", next?.id)
        assertEquals(2, next?.seasonNumber)
        assertEquals(false, next?.seasonSpecials)
    }

    @Test
    fun noOfferWhenOnlySpecialsFollowLastRegularEpisode() {
        val show = show(
            season("s1", 1, listOf(episode("s1e1", 1))),
            season("sp", 0, listOf(episode("sp1", 1, seasonNumber = 0, specials = true)), specials = true),
        )
        assertNull(nextEpisodeAfter(show, "s1e1"))
    }

    @Test
    fun neverSkipsUnreadyEpisodeInSameSeason() {
        val show = show(
            season("s1", 1, listOf(episode("e1", 1), episode("e2", 2, ready = false), episode("e3", 3))),
        )
        assertNull(nextEpisodeAfter(show, "e1"))
    }

    @Test
    fun neverSkipsUnreadyFirstEpisodeOfNextSeason() {
        val show = show(
            season("s1", 1, listOf(episode("s1e1", 1))),
            season("s2", 2, listOf(episode("s2e1", 1, ready = false, seasonNumber = 2), episode("s2e2", 2, seasonNumber = 2))),
        )
        assertNull(nextEpisodeAfter(show, "s1e1"))
    }

    @Test
    fun neverSkipsEmptyNextSeason() {
        val show = show(
            season("s1", 1, listOf(episode("s1e1", 1))),
            season("s2", 2, emptyList()),
            season("s3", 3, listOf(episode("s3e1", 1, seasonNumber = 3))),
        )
        assertNull(nextEpisodeAfter(show, "s1e1"))
    }

    @Test
    fun lastEpisodeAndUnknownEpisodeOfferNothing() {
        val show = show(season("s1", 1, listOf(episode("e1", 1))))
        assertNull(nextEpisodeAfter(show, "e1"))
        assertNull(nextEpisodeAfter(show, "missing"))
    }

    @Test
    fun specialOffersNextReadySpecialInSameSeason() {
        val show = show(
            season(
                "sp",
                0,
                listOf(
                    episode("sp1", 1, seasonNumber = 0, specials = true),
                    episode("sp2", 2, seasonNumber = 0, specials = true),
                ),
                specials = true,
            ),
            season("s1", 1, listOf(episode("s1e1", 1))),
        )
        assertEquals("sp2", nextEpisodeAfter(show, "sp1")?.id)
        assertNull(nextEpisodeAfter(show, "sp2"))
    }

    @Test
    fun countdownHoldsAtTenThenCountsLastTenSeconds() {
        assertEquals(10, countdownSeconds(20_000L))
        assertEquals(10, countdownSeconds(15_000L))
        assertEquals(10, countdownSeconds(10_001L))
        assertEquals(10, countdownSeconds(10_000L))
        assertEquals(10, countdownSeconds(9_001L))
        assertEquals(9, countdownSeconds(9_000L))
        assertEquals(1, countdownSeconds(1_000L))
        assertEquals(1, countdownSeconds(1L))
        assertEquals(1, countdownSeconds(0L))
    }

    @Test
    fun offerOpensAtTwentySecondsAndKeepsInitialAnnouncement() {
        var now = 1_000L
        val state = NextEpisodeState(episodesWithoutPress = 0, nowMs = { now })
        state.nextEpisode = sampleNext

        assertNull(state.updateTiming(69_999L, 90_000L, PlayerPhase.READY, Shown.Nothing, failed = false))
        assertEquals(NextOffer.Hidden, state.offer)

        state.updateTiming(70_000L, 90_000L, PlayerPhase.READY, Shown.Nothing, failed = false)
        val first = state.offer as NextOffer.Counting
        assertEquals(10, first.secondsLeft)
        assertEquals(10, first.announcedSeconds)
        assertEquals(1_000L, first.openedAtMs)
        assertEquals(OfferButton.Primary, first.focused)

        now = 12_000L
        state.updateTiming(81_000L, 90_000L, PlayerPhase.READY, Shown.Nothing, failed = false)
        val ticked = state.offer as NextOffer.Counting
        assertEquals(9, ticked.secondsLeft)
        assertEquals(10, ticked.announcedSeconds)
        assertEquals(1_000L, ticked.openedAtMs)
    }

    @Test
    fun selectIsGuardedForHalfSecond() {
        var now = 1_000L
        val state = NextEpisodeState(nowMs = { now })
        state.nextEpisode = sampleNext
        state.updateTiming(70_000L, 90_000L, PlayerPhase.READY, Shown.Nothing, failed = false)

        now = 1_499L
        assertNull(state.choosePrimary())
        assertNull(state.chooseSecondary())
        assertTrue(state.isCounting)

        now = 1_500L
        assertEquals(NextAction.PlayNextNow, state.choosePrimary())
    }

    @Test
    fun waitsForBarOrPanelThenOpensWithSecondsLeft() {
        val state = NextEpisodeState(nowMs = { 5_000L })
        state.nextEpisode = sampleNext

        state.updateTiming(83_000L, 90_000L, PlayerPhase.READY, Shown.Band, failed = false)
        assertEquals(NextOffer.Hidden, state.offer)

        state.updateTiming(83_000L, 90_000L, PlayerPhase.READY, Shown.Tracks, failed = false)
        assertEquals(NextOffer.Hidden, state.offer)

        state.updateTiming(83_000L, 90_000L, PlayerPhase.READY, Shown.Nothing, failed = false)
        val opened = state.offer as NextOffer.Counting
        assertEquals(7, opened.secondsLeft)
        assertEquals(7, opened.announcedSeconds)
    }

    @Test
    fun dismissPreventsReopeningAndAutoPlay() {
        val state = NextEpisodeState(nowMs = { 0L })
        state.nextEpisode = sampleNext
        state.updateTiming(75_000L, 90_000L, PlayerPhase.READY, Shown.Nothing, failed = false)
        state.dismiss()

        assertEquals(NextOffer.Dismissed, state.offer)
        assertNull(state.updateTiming(85_000L, 90_000L, PlayerPhase.READY, Shown.Nothing, failed = false))
        assertEquals(NextOffer.Dismissed, state.offer)
        assertNull(state.updateTiming(90_000L, 90_000L, PlayerPhase.ENDED, Shown.Nothing, failed = false))
    }

    @Test
    fun thirdUnattendedEpisodeShowsStillWatchingAndAnyPressResets() {
        val third = NextEpisodeState(episodesWithoutPress = 2, nowMs = { 0L })
        third.nextEpisode = sampleNext

        third.updateTiming(80_000L, 90_000L, PlayerPhase.READY, Shown.Nothing, failed = false)
        assertEquals(NextOffer.Hidden, third.offer)

        assertNull(third.updateTiming(90_000L, 90_000L, PlayerPhase.ENDED, Shown.Nothing, failed = false))
        assertTrue(third.offer is NextOffer.StillWatching)
        assertEquals(NextAction.BackToShow, third.chooseSecondary())

        val pressed = NextEpisodeState(episodesWithoutPress = 2, nowMs = { 0L })
        pressed.nextEpisode = sampleNext
        pressed.onKeyPressed()
        pressed.updateTiming(80_000L, 90_000L, PlayerPhase.READY, Shown.Nothing, failed = false)
        assertTrue(pressed.offer is NextOffer.Counting)
        assertEquals(NextAction.PlayNextNow, pressed.updateTiming(90_000L, 90_000L, PlayerPhase.ENDED, Shown.Nothing, failed = false))
    }

    @Test
    fun focusEpisodeMovesShowPageToThatSeasonAndEpisodesRow() {
        val page = SampleShowPage(
            show = SampleTitle.Show("Saltmarsh Radio", seasons = 2, episodeMinutes = 45, id = "show-1"),
            note = null,
            art = SampleArt(),
            firstYear = 2024,
            lastYear = null,
            seasons = listOf(
                SampleSeason(1, listOf(SampleEpisodeFacts(1, "One", 45, id = "s1e1"))),
                SampleSeason(2, listOf(SampleEpisodeFacts(1, "Two", 45, id = "s2e1"))),
            ),
        )
        val state = ShowPageState(page, KeyGate(), play = {})
        assertEquals(0, state.season)

        state.focusEpisode("s2e1")
        assertEquals(1, state.season)
        assertEquals(PageRow.Episodes, state.rows.at)
    }
}
