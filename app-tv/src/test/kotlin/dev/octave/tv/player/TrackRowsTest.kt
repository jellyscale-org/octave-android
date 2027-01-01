package dev.octave.tv.player

import dev.octave.player.PlayerState
import dev.octave.player.SubtitleTrack
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

// The order of the subtitles list, as the viewer reads it: Off first, then the tracks by name.
internal class TrackRowsTest {
    private val english = Locale.forLanguageTag("en")

    // Names read as Czech reads them: Č (čeština) and Ř (řečtina) among C and R, not after every letter there is.
    @Test
    fun namesReadInTheViewersOwnOrderNotByCodePoint() {
        val czech = Locale.forLanguageTag("cs")
        val rows = listed(state(track("1", "zu"), track("2", "cs"), track("3", "el")), czech)

        assertEquals(listOf("2", "3", "1"), trackIds(rows))
    }

    // Two tracks in one language: the plain one, then the one for the deaf, then the one for signs.
    @Test
    fun theDeafTrackComesBeforeTheForcedOne() {
        val rows = listed(
            state(
                track("forced", language = "en", forced = true),
                track("deaf", language = "en", forDeaf = true),
                track("plain", language = "en"),
            ),
            english,
        )

        assertEquals(listOf("plain", "deaf", "forced"), trackIds(rows))
    }

    // A track with no language reads Unknown, whatever its title, and sorts where that word does: after English,
    // before Zulu.
    @Test
    fun aTrackWithNoLanguageSortsByTheUnknownWord() {
        val rows = listed(state(track("unnamed", name = "Abbey"), track("english", "en"), track("zulu", "zu")), english)

        assertEquals(listOf("english", "unnamed", "zulu"), trackIds(rows))
    }

    // The list as the player shows it, with the word a nameless track reads.
    private fun listed(state: PlayerState, viewer: Locale) = subtitleRows(state, viewer, "Unknown")

    private fun track(
        id: String,
        language: String? = null,
        name: String? = null,
        forced: Boolean = false,
        forDeaf: Boolean = false,
    ) = SubtitleTrack(
        id = id,
        language = language,
        name = name,
        isDefault = false,
        forced = forced,
        forDeaf = forDeaf,
        commentary = false,
        isPictures = false,
        hasOwnStyle = false,
        selected = false,
        supported = true,
    )

    private fun state(vararg tracks: SubtitleTrack) = PlayerState(subtitleTracks = tracks.toList())

    // The tracks' ids, in the order the list shows them; the Off row has none.
    private fun trackIds(rows: List<TrackRow>) = rows.mapNotNull { (it as? TrackRow.Subtitles)?.track?.id }
}
