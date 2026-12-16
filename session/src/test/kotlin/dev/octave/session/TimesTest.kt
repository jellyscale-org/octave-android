package dev.octave.session

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TimesTest {
    @Test
    fun aCodesEndIsReadInAnyOfTheFormsTheContractAllows() {
        val noon = 1_796_472_000_000L

        assertEquals(noon, epochMillisOf("2026-12-05T12:00:00Z"))
        assertEquals(noon, epochMillisOf("2026-12-05T12:00:00.250z"))
        assertEquals(noon, epochMillisOf("2026-12-05T13:30:00+01:30"))
        assertEquals(noon, epochMillisOf("2026-12-05T07:00:00-05:00"))
    }

    @Test
    fun anythingElseIsNotADate() {
        listOf(
            "",
            "2026-12-05",
            "2026-12-05T12:00:00",
            "2026-13-05T12:00:00Z",
            "2026-02-30T12:00:00Z",
            "2026-12-05T12:00:00+24:00",
            "2026-12-05T12:00:00+01:60",
            "tomorrow",
        ).forEach { written -> assertNull(written, epochMillisOf(written)) }
    }
}
