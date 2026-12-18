package dev.octave.tv

import dev.octave.contract.Track
import dev.octave.player.DECODED_UNLESS_CHOSEN
import dev.octave.player.SoundFormat
import dev.octave.tv.player.TvSound
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// What a TV does with a DTS-HD track and a DTS track, by what its sound output reports and what the viewer chose.
class TvSoundTest {
    private val dtsHd = track("DTS-HD MA")
    private val dts = track("DTS")

    // Both are "dts" by ffprobe's codec name, so the profile tells them apart.
    @Test
    fun aDtsHdTrackIsDecodedHereWhereTheTvReportsOnlyDtsOnceTheViewerChooses() {
        val tv = TvSound(setOf("dts"), setOf("dts"), reported = setOf(SoundFormat.DTS)).decodingFor(emptySet(), chosen = true)

        assertFalse(tv.passesThrough(dtsHd))
        assertTrue(tv.needsOctavesDecoder(dtsHd))
        assertTrue(tv.passesThrough(dts))
    }

    @Test
    fun aDtsHdTrackPassesThroughWhereTheTvReportsItAndTheViewerLeavesItOn() {
        val reported = setOf(SoundFormat.DTS, SoundFormat.DTS_HD_MA)
        val tv = TvSound(setOf("dts"), setOf("dts"), reported = reported).decodingFor(emptySet(), chosen = true)

        assertTrue(tv.passesThrough(dtsHd))
        assertTrue(tv.passesThrough(dts))
    }

    @Test
    fun aDtsHdTrackIsDecodedHereWhereTheViewerTurnedItOffThoughTheTvReportsIt() {
        val reported = setOf(SoundFormat.DTS, SoundFormat.DTS_HD_MA)
        val tv = TvSound(setOf("dts"), setOf("dts"), reported = reported).decodingFor(setOf(SoundFormat.DTS_HD_MA), chosen = true)

        assertFalse(tv.passesThrough(dtsHd))
        assertTrue(tv.passesThrough(dts))
    }

    @Test
    fun underAutomaticADtsHdTrackIsDecodedHereAndADtsTrackPassesThrough() {
        val reported = setOf(SoundFormat.DTS, SoundFormat.DTS_HD_MA)
        val tv = TvSound(setOf("dts"), setOf("dts"), reported = reported).decodingFor(DECODED_UNLESS_CHOSEN, chosen = false)

        assertFalse(tv.passesThrough(dtsHd))
        assertTrue(tv.passesThrough(dts))
    }

    private fun track(profile: String) = Track(
        audioDescription = false,
        beside = false,
        channels = 8,
        codec = "dts",
        commentary = false,
        default = false,
        forced = false,
        hearingImpaired = false,
        id = profile,
        image = false,
        kind = "audio",
        language = "eng",
        profile = profile,
        text = false,
        title = null,
    )
}
