package dev.octave.tv

import dev.octave.tv.home.leadPlayAsk
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleKind
import dev.octave.tv.sample.SampleProgress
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
}
