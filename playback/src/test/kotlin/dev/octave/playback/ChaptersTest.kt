package dev.octave.playback

import dev.octave.contract.Chapter
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private const val PICTURE = "/api/stream/v1/pictures/5eb97db7-0e14-4f7e-a883-38f7173f875f/chapter/Hs2Kd9fLq"
private const val DELIVERY_CONTRACT = "/api/{version}/playbacks/{playbackId}/delivery"

// Where the chapters the title's details list are in the playback, and which one plays.
class ChaptersTest {
    // A film started as the contract's example of this name is, with these changes.
    private fun viewing(example: String, vararg changes: Pair<String, JsonElement>) = SlowViewing().apply {
        val playback = JsonObject(Published.playbacks().getValue(example) + changes)
        server.startAnswer = { _, _ -> ServerAnswer.Answer(201, playback.toString()) }
        session.start()
    }

    private fun StartedPlayback.starts(vararg startsMs: Int): List<Long> =
        placed(startsMs.map { Chapter(name = null, startMs = it) }).map { it.startMs }

    // A file whose clock starts at 1 s: its first chapter is the film's beginning, and the others are where the player,
    // which counts some files' clocks from their own start, has them.
    @Test
    fun chaptersOfAFileWhoseClockStartsLateAreWhereThePlayerHasThem() {
        for ((mimeType, second) in mapOf("video/mp2t" to 60_000L, "video/x-matroska" to 61_000L, "video/mp4" to 61_000L)) {
            val viewing = viewing("file", "fileStartMs" to JsonPrimitive(1_000), "mimeType" to JsonPrimitive(mimeType))
            assertEquals(mimeType, listOf(0L, second), viewing.playing.starts(1_000, 61_000))
        }
    }

    // A converted stream counts from where it was started, also once the server has moved it to another version.
    @Test
    fun chaptersOfAConvertedStreamAreCountedFromItsStart() {
        val viewing = viewing("hls", "streamStartMs" to JsonPrimitive(5_000))
        assertEquals(listOf(0L, 55_000L), viewing.playing.starts(0, 60_000))

        viewing.server.reportAnswer = { ServerAnswer.Answer(204, "", deliveryRevision = "1") }
        viewing.server.deliveryAnswer = {
            ServerAnswer.Answer(200, Published.example(DELIVERY_CONTRACT, "get", "200"))
                .with(mapOf("revision" to JsonPrimitive(1)))
        }
        viewing.tick(10)
        val moved = viewing.playing.delivering(viewing.states.filterIsInstance<PlaybackState.DeliveryChanged>().single())
        assertEquals(listOf(0L, 55_000L), moved.starts(0, 60_000))
    }

    // A picture not made yet, one that can't be made and a state this release doesn't know all leave a chapter without.
    @Test
    fun onlyAReadyPictureIsAPicture() {
        val states = listOf("ready", "waiting", "none", "dreaming", null)
        val chapters = states.mapIndexed { at, state -> Chapter(name = " ", picture = PICTURE, pictureState = state, startMs = at) }

        val placed = viewing("file").playing.placed(chapters)
        assertEquals(listOf(PICTURE, null, null, null, null), placed.map { it.picture })
        assertNull(placed.first().name)
    }

    @Test
    fun theChapterPlayingIsTheLastOneBegunWhateverOrderTheyAreListedIn() {
        val chapters = viewing("file").playing.placed(listOf(60_000, 2_000, 30_000).map { Chapter(name = null, startMs = it) })

        assertNull(chapterPlaying(chapters, positionMs = 1_999))
        assertEquals(0, chapterPlaying(chapters, positionMs = 2_000))
        assertEquals(1, chapterPlaying(chapters, positionMs = 59_999))
        assertEquals(2, chapterPlaying(chapters, positionMs = 5_000_000))
        assertNull(chapterPlaying(emptyList(), positionMs = 2_000))
    }
}
