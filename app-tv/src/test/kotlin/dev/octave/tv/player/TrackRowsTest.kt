package dev.octave.tv.player

import dev.octave.player.PlayerState
import dev.octave.player.SubtitleTrack
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

// The order of the subtitles list, as the viewer reads it: Off first, then the tracks by name.
internal class TrackRowsTest {
    private val english = Locale.forLanguageTag("en")

    // A track named in the file, in no language. "apple" before "Banana" takes a sort that ignores case.
    @Test
    fun namesReadAlphabeticallyIgnoringCase() {
        val rows = listed(state(track("1", name = "apple"), track("2", name = "Banana"), track("3", name = "cherry")), english)

        assertEquals(listOf("1", "2", "3"), trackIds(rows))
    }

    // Names read as Czech reads them: Č and Ř among C and R, not after every letter the screen has.
    @Test
    fun namesReadInTheViewersOwnOrderNotByCodePoint() {
        val czech = Locale.forLanguageTag("cs")
        val rows = listed(state(track("1", name = "Zulu"), track("2", name = "Čeština"), track("3", name = "Řečtina")), czech)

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

    // A track with neither a language nor a name reads Unknown, and sorts where that word does: after Abbey, before
    // Zebra.
    @Test
    fun aTrackWithNothingToNameItSortsByTheUnknownWord() {
        val rows = listed(state(track("unnamed"), track("abbey", name = "Abbey"), track("zebra", name = "Zebra")), english)

        assertEquals(listOf("abbey", "unnamed", "zebra"), trackIds(rows))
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
