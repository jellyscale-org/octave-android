package dev.octave.tv.player

import dev.octave.contract.HowPicture
import dev.octave.player.DynamicRange
import org.junit.Assert.assertEquals
import org.junit.Test

private val PROFILE_7 = TEST_FOUR_K.copy(
    hdr = "dolby-vision",
    shown = "dolby-vision",
    sourceProfile = "7.6",
    deliveredProfile = "7.6",
    enhancementLayer = "fel",
)

private const val MAY_NOT_USE = "sent as it is, this TV may not use the enhancement layer"

class TechnicalDetailsDolbyVisionTest {
    private fun input(picture: HowPicture, shows: DynamicRange) = HowItPlaysInput(
        how = TEST_AS_IT_IS.copy(picture = picture),
        delivery = "file",
        soundTrack = TEST_ATMOS,
        playerPicture = testPictureFacts(shows),
    )

    private fun video(picture: HowPicture, shows: DynamicRange) =
        technicalDetails(input(picture, shows), TEST_WORDS).rows.first { it.part == "Video" }

    private fun summary(picture: HowPicture) =
        howItPlays(input(picture, DynamicRange.DOLBY_VISION), TEST_WORDS.how).summary

    @Test
    fun untouchedProfile7NeverClaimsTheWholeOfItIsShown() {
        val row = video(PROFILE_7, DynamicRange.DOLBY_VISION)

        assertEquals("Dolby Vision Profile 7", row.original.secondary)
        assertEquals("Dolby Vision Profile 7 · $MAY_NOT_USE", row.delivered.secondary)
        assertEquals(null, row.delivered.emphasized)
        assertEquals("Playing as it is: nothing converted.", summary(PROFILE_7))
        assertEquals("Playing as it is: nothing converted.", summary(PROFILE_7.copy(enhancementLayer = "unknown")))
        assertEquals(
            "Playing as it is: nothing converted, nothing lost.",
            summary(PROFILE_7.copy(enhancementLayer = "mel")),
        )
    }

    @Test
    fun whatThePlayerShowsWinsOverADolbyVisionPlan() {
        val row = video(PROFILE_7, DynamicRange.HDR10)

        assertEquals("HDR10 · base layer only", row.delivered.secondary)
        assertEquals("HDR10", row.delivered.emphasized)
        assertEquals(false, row.differs)
    }

    // The server removed the Dolby Vision layers, so its `hdr` names only what is left.
    @Test
    fun aStrippedProfile7FilmIsStillNamedAsDolbyVision() {
        val stripped = PROFILE_7.copy(hdr = "hdr10", shown = "hdr10", deliveredProfile = "hdr10")

        val row = video(stripped, DynamicRange.HDR10)
        val range = howItPlays(input(stripped, DynamicRange.HDR10), TEST_WORDS.how).rows.first { it.part == "Range" }

        assertEquals("Dolby Vision Profile 7", row.original.secondary)
        assertEquals("HDR10 · base layer only", row.delivered.secondary)
        assertEquals("Dolby Vision", range.film)
        assertEquals("HDR10", range.here)
    }

    @Test
    fun anHdr10ReEncodeIsNotCalledTheBaseLayer() {
        val reEncoded = PROFILE_7.copy(sent = "re-encoded", shown = "hdr10", deliveredProfile = "hdr10")

        assertEquals("HDR10 · re-encoded", video(reEncoded, DynamicRange.HDR10).delivered.secondary)
    }

    @Test
    fun aProfile7FilmTheServerConvertedSaysProfile8Point1() {
        val converted = PROFILE_7.copy(deliveredProfile = "8.1")

        val row = video(converted, DynamicRange.DOLBY_VISION)

        assertEquals("Dolby Vision Profile 8.1", row.delivered.secondary)
        assertEquals("Dolby Vision Profile 8.1", row.delivered.emphasized)
    }

    @Test
    fun otherProfilesAreNamedTheSameWayAndAnUnnamedOneIsLeftOut() {
        val names = mapOf("5.0" to "Profile 5", "8.1" to "Profile 8.1", "8.4" to "Profile 8.4")
        for ((sent, name) in names) {
            val row = video(PROFILE_7.copy(sourceProfile = sent, deliveredProfile = sent), DynamicRange.DOLBY_VISION)
            assertEquals("Dolby Vision $name", row.original.secondary)
            assertEquals("Dolby Vision $name · Sent as it is", row.delivered.secondary)
        }

        val unnamed = video(PROFILE_7.copy(sourceProfile = null, deliveredProfile = null), DynamicRange.DOLBY_VISION)
        assertEquals("Dolby Vision", unnamed.original.secondary)
        assertEquals("Dolby Vision · Sent as it is", unnamed.delivered.secondary)
    }
}
