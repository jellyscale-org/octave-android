package dev.octave.playback

import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

// The contract's sound held by the file it plays, and a subtitle track.
private const val heldSound = "b6c1d9a2-4e8f-4a37-9b25-7c0d1e2f3a45.1"
private const val subtitle = "b6c1d9a2-4e8f-4a37-9b25-7c0d1e2f3a45.3"

// A sound the file playing holds is picked through the server only where the player couldn't switch to it, so from
// then the viewing takes only streams, for as long as it asks for that sound.
class PlaybackStreamedSoundTest {
    private val viewing = SlowViewing(PlaybackTarget("film", subtitleTrackId = subtitle))

    private fun pickTheHeldSound() {
        viewing.session.start()
        viewing.session.chooseAudio(heldSound, viewing.point())
    }

    private fun serverEndsThePlayback() {
        viewing.server.reportAnswer = { FakeServer.refusal(reportsContract, "post", "410", "playback-ended") }
        viewing.session.changed(viewing.point())
    }

    private fun askedDelivery() = viewing.server.startRequests.last()
        .getValue("device").jsonObject.getValue("delivery").jsonArray.map { it.jsonPrimitive.content }

    @Test
    fun theStreamIsAskedWithTheSubtitlePickKept() {
        pickTheHeldSound()

        assertEquals(listOf("hls"), askedDelivery())
        assertEquals(heldSound, viewing.asked("audioTrackId"))
        assertEquals(subtitle, viewing.asked("subtitleTrackId"))
    }

    @Test
    fun aStreamThatGetsNoAnswerLeavesTheFilmPlayingAndTheSoundToBePickedAgain() {
        viewing.session.start()
        viewing.server.startAnswer = { _, _ -> ServerAnswer.NoAnswer }

        viewing.session.chooseAudio(heldSound, viewing.point())

        assertEquals(PlaybackState.AudioRefused(heldSound), viewing.states.last())
        assertEquals(emptyList<String>(), viewing.server.ended)
        viewing.server.startAnswer = ::ownLink

        viewing.session.chooseAudio(heldSound, viewing.point())

        assertEquals(heldSound, viewing.playing.selectedAudioTrackId)
        assertEquals(listOf("hls"), askedDelivery())
    }

    @Test
    fun afterAStreamThatGotNoAnswerTheNextPlayTakesAFileAgain() {
        viewing.session.start()
        viewing.server.startAnswer = { _, _ -> ServerAnswer.NoAnswer }
        viewing.session.chooseAudio(heldSound, viewing.point())
        viewing.server.startAnswer = ::ownLink

        serverEndsThePlayback()

        assertNull(viewing.asked("audioTrackId"))
        assertEquals(listOf("file", "hls"), askedDelivery())
    }

    @Test
    fun aSoundTheServerCanNoLongerSendLeavesAFileToBePlayedAgain() {
        pickTheHeldSound()
        viewing.server.startAnswer = { count, request ->
            if ("audioTrackId" in request) refusedPlay(422, "track-unavailable") else ownLink(count, request)
        }

        serverEndsThePlayback()

        assertNull(viewing.asked("audioTrackId"))
        assertEquals(listOf("file", "hls"), askedDelivery())
    }

    @Test
    fun tryingAgainOnAnOutOfDateTitleTakesAFileAgain() {
        pickTheHeldSound()
        viewing.server.startAnswer = { _, _ -> refusedPlay(422, "version-gone", action = "reload") }
        serverEndsThePlayback()
        viewing.server.startAnswer = ::ownLink

        viewing.session.retry(paused = false)

        assertNull(viewing.asked("audioTrackId"))
        assertEquals(listOf("file", "hls"), askedDelivery())
    }
}
