package dev.octave.playback

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// The contract's tracks.
private const val firstSound = "b6c1d9a2-4e8f-4a37-9b25-7c0d1e2f3a45.1"
private const val secondSound = "b6c1d9a2-4e8f-4a37-9b25-7c0d1e2f3a45.2"
private const val subtitle = "b6c1d9a2-4e8f-4a37-9b25-7c0d1e2f3a45.3"

// A second choice made before the first was answered, so sampled from the player the first one's playback replaces.
class PlaybackSecondPickTest {
    // The server answers the first pick with another version, which has neither the second sound nor any subtitle.
    private fun anotherVersionAnswers(server: FakeServer) {
        server.startAnswer = { count, request ->
            val answer = ownLink(count, request) as ServerAnswer.Answer
            if (count != 1) {
                answer
            } else {
                val playback = Json.parseToJsonElement(answer.body).jsonObject
                val changes = mapOf(
                    "versionId" to JsonPrimitive("another-version"),
                    "audio" to JsonArray(playback.getValue("audio").jsonArray.take(1)),
                    "subtitles" to JsonArray(emptyList()),
                )
                ServerAnswer.Answer(201, JsonObject(playback + changes).toString())
            }
        }
    }

    // The first pick, answered; `first` is the player it was made from.
    private fun pickOnce(viewing: SlowViewing): String {
        viewing.session.start()
        val first = viewing.link
        viewing.session.chooseAudio(secondSound, viewing.point(first))
        return first
    }

    @Test
    fun theLastSoundPickedIsAsked() {
        val viewing = SlowViewing()
        val first = pickOnce(viewing)

        viewing.session.chooseAudio(firstSound, viewing.point(first))

        assertEquals(firstSound, viewing.asked("audioTrackId"))
        assertEquals(listOf("p1", "p2"), viewing.server.ended)
    }

    @Test
    fun theSameSoundPickedTwiceAsksOnePlayForIt() {
        val viewing = SlowViewing()
        val first = pickOnce(viewing)

        viewing.session.chooseAudio(secondSound, viewing.point(first))

        assertEquals(2, viewing.server.startRequests.size)
        assertEquals(listOf("p1"), viewing.server.ended)
    }

    @Test
    fun aSecondSoundTheVersionNowPlayingLacksIsDroppedAndSaid() {
        val viewing = SlowViewing()
        anotherVersionAnswers(viewing.server)
        val first = pickOnce(viewing)

        viewing.session.chooseAudio(secondSound, viewing.point(first))

        assertEquals(PlaybackState.AudioRefused(secondSound), viewing.states.last())
        assertEquals(2, viewing.server.startRequests.size)
    }

    @Test
    fun subtitlesPickedBeforeASoundWasAnsweredAreAsked() {
        val viewing = SlowViewing()
        // The new sound comes with no subtitle showing.
        viewing.server.startAnswer = { count, request ->
            val answer = ownLink(count, request)
            if (count == 1) answer.with(mapOf("selectedSubtitleTrackId" to JsonNull)) else answer
        }
        val first = pickOnce(viewing)

        viewing.session.chooseSubtitles(subtitle, viewing.point(first))

        assertEquals(subtitle, viewing.asked("subtitleTrackId"))
        assertEquals(secondSound, viewing.asked("audioTrackId"))
    }

    @Test
    fun aSecondSubtitleTheVersionNowPlayingLacksIsDroppedAndSaid() {
        val viewing = SlowViewing()
        anotherVersionAnswers(viewing.server)
        val first = pickOnce(viewing)

        viewing.session.chooseSubtitles(subtitle, viewing.point(first))

        assertEquals(PlaybackState.SubtitlesRefused(subtitle, unavailable = true), viewing.states.last())
        assertEquals(2, viewing.server.startRequests.size)
    }

    // The server ends a playback showing subtitles, and the one replacing it waits for the app to load them: nothing
    // is current, and the player still shows the ended one.
    private fun restartHoldingSubtitles(): SlowViewing {
        val viewing = SlowViewing(PlaybackTarget("film", subtitleTrackId = subtitle))
        viewing.server.startAnswer = ::withText
        viewing.session.start()
        viewing.tick(9)
        viewing.firstPlaybackAnswers(FakeServer.refusal(reportsContract, "post", "410", "playback-ended"))
        viewing.tick(1)
        assertTrue(viewing.states.last() is PlaybackState.SubtitlesReady)
        viewing.clock.now += 5_000
        return viewing
    }

    private fun askedStartMs(viewing: SlowViewing) =
        viewing.server.startRequests.last().getValue("startMs").jsonPrimitive.int

    @Test
    fun aSoundPickedWhileNewSubtitlesLoadIsAsked() {
        val viewing = restartHoldingSubtitles()

        viewing.session.chooseAudio(secondSound, viewing.point())

        assertEquals(secondSound, viewing.asked("audioTrackId"))
        assertEquals(subtitle, viewing.asked("subtitleTrackId"))
        // From where the film is now, which the hls playback's clock puts 42 ms on.
        assertEquals(15_042, askedStartMs(viewing))
        assertEquals(listOf("p1", "p2"), viewing.server.ended)
    }

    @Test
    fun aPauseMadeWhileThatSoundIsAskedIsKept() {
        val viewing = restartHoldingSubtitles()
        val answer = viewing.server.startAnswer
        viewing.server.startAnswer = { count, request ->
            viewing.paused = true
            viewing.wait(1)
            answer(count, request)
        }

        viewing.session.chooseAudio(secondSound, viewing.point())
        viewing.session.takeOver(viewing.heldLink, viewing.point())

        assertTrue(viewing.startsPaused)
    }

    @Test
    fun subtitlesPickedWhileNewSubtitlesLoadAreAsked() {
        val viewing = restartHoldingSubtitles()

        viewing.session.chooseSubtitles("english-text", viewing.point())

        assertEquals("english-text", viewing.asked("subtitleTrackId"))
        assertEquals(listOf("p1", "p2"), viewing.server.ended)
    }
}
