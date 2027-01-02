package dev.octave.playback

import dev.octave.contract.TrackPicks
import dev.octave.contract.TrackPicksRequest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private const val ENGLISH_SOUND = "sound.eng"
private const val FRENCH_SOUND = "sound.fra"
private const val COMMENTARY = "sound.commentary"
private const val ENGLISH = "subtitles.eng"

private val NOTHING_KEPT = TrackPicks(audioTrackId = null, subtitleTrackId = null, subtitlesOff = false)

class KeptTracksTest {
    private var onServer = NOTHING_KEPT
    private val server = FakeServer(FakeClock()).apply {
        keptAnswer = { answered(onServer) }
        // As jellyscale does for a film: a commentary leaves the sound it held.
        putAnswer = { body ->
            val sent = Json.decodeFromString(TrackPicksRequest.serializer(), body)
            val sound = if (sent.audioTrackId == COMMENTARY) onServer.audioTrackId else sent.audioTrackId
            onServer = TrackPicks(sound, sent.subtitleTrackId, sent.subtitlesOff == true)
            answered(onServer)
        }
    }
    private val kept = KeptTracks(server, "the film")

    private fun answered(picks: TrackPicks) =
        ServerAnswer.Answer(200, Json.encodeToString(TrackPicks.serializer(), picks))

    private val saves get() = server.calls.filter { it.method == "PUT" }

    @Test
    fun aPickKeepsTheRestOfTheChoice() {
        onServer = TrackPicks(ENGLISH_SOUND, subtitleTrackId = null, subtitlesOff = true)

        assertTrue(kept.keep(TrackPick.Sound(FRENCH_SOUND)))
        assertEquals(TrackPicks(FRENCH_SOUND, subtitleTrackId = null, subtitlesOff = true), onServer)
        assertTrue(kept.keep(TrackPick.Subtitles(ENGLISH)))
        assertEquals(TrackPicks(FRENCH_SOUND, ENGLISH, subtitlesOff = false), onServer)
        assertTrue(kept.keep(TrackPick.Sound(ENGLISH_SOUND)))
        assertEquals(TrackPicks(ENGLISH_SOUND, ENGLISH, subtitlesOff = false), onServer)
        assertTrue(kept.keep(TrackPick.SubtitlesOff))
        assertEquals(TrackPicks(ENGLISH_SOUND, subtitleTrackId = null, subtitlesOff = true), onServer)
        assertEquals(setOf("/api/v1/titles/the%20film/track-picks"), server.calls.map { it.path }.toSet())
    }

    @Test
    fun nothingIsSavedWhereWhatIsKeptCannotBeRead() {
        server.keptAnswer = { ServerAnswer.NoAnswer }

        assertFalse(kept.keep(TrackPick.Sound(FRENCH_SOUND)))
        assertTrue(saves.isEmpty())
    }

    @Test
    fun aSaveTheServerRefusesIsNotKept() {
        server.putAnswer = { ServerAnswer.Answer(503, "{}") }

        assertFalse(kept.keep(TrackPick.SubtitlesOff))
    }

    @Test
    fun aFilmsCommentaryIsNotKept() {
        onServer = NOTHING_KEPT.copy(audioTrackId = FRENCH_SOUND)

        assertFalse(kept.keep(TrackPick.Sound(COMMENTARY)))
        assertEquals(FRENCH_SOUND, onServer.audioTrackId)
    }

    @Test
    fun aSoundThatCannotPlayGivesWayToTheOneKeptBefore() {
        onServer = TrackPicks(ENGLISH_SOUND, ENGLISH, subtitlesOff = false)
        kept.keep(TrackPick.Sound(FRENCH_SOUND))

        kept.takeBackSound()

        assertEquals(TrackPicks(ENGLISH_SOUND, ENGLISH, subtitlesOff = false), onServer)
    }

    // The pick is what was kept already, so its failure here changes nothing for the profile's other devices.
    @Test
    fun aSoundKeptBeforeThisPlayStaysKeptWhenItCannotPlay() {
        onServer = NOTHING_KEPT.copy(audioTrackId = FRENCH_SOUND)
        kept.keep(TrackPick.Sound(FRENCH_SOUND))

        kept.takeBackSound()

        assertEquals(FRENCH_SOUND, onServer.audioTrackId)
    }
}
