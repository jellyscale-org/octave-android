package dev.octave.tv.player

import org.junit.Assert.assertEquals
import org.junit.Test

// The thumb, the playing place's tick and the seek bubble stay inside the track. A track narrower than they are, as in
// a layout pass with no width yet, puts them at its start rather than failing.
class LeftInsideTest {
    @Test
    fun aMarkIsCenteredOnItsPlaceAndKeptInsideTheTrack() {
        val lefts = listOf(100f, 5f, 995f).map { leftInside(it, 20f, 1_000f) }

        assertEquals(listOf(90f, 0f, 980f), lefts)
    }

    @Test
    fun aTrackNarrowerThanTheMarkStartsItAtTheTrackStart() {
        val lefts = listOf(leftInside(5f, 20f, 10f), leftInside(0f, 20f, 0f))

        assertEquals(listOf(0f, 0f), lefts)
    }
}
