package dev.octave.playback

import dev.octave.contract.Action
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

// The contract's sound held by the file it plays, and a subtitle track.
private const val heldSound = "b6c1d9a2-4e8f-4a37-9b25-7c0d1e2f3a45.1"
private const val subtitle = "b6c1d9a2-4e8f-4a37-9b25-7c0d1e2f3a45.3"

// A sound the file playing holds is picked through the server only where the player couldn't switch to it, so a viewing
// that got its stream takes only streams from then, whatever is picked after. Only a sound the server can no longer send,
// or trying again on an out-of-date title, brings files back.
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
    fun aStreamThisTvCannotPlayLeavesTheFilmPlayingAndTheNextPlayTakesAFile() {
        viewing.session.start()
        viewing.server.startAnswer = { _, _ -> refusedPlay(422, "device-cannot-play") }

        viewing.session.chooseAudio(heldSound, viewing.point())

        assertEquals(PlaybackState.AudioRefused(heldSound), viewing.states.last())
        assertEquals(emptyList<String>(), viewing.server.ended)
        viewing.server.startAnswer = ::ownLink

        serverEndsThePlayback()

        assertNull(viewing.asked("audioTrackId"))
        assertEquals(listOf("file", "hls"), askedDelivery())
    }

    @Test
    fun aStreamRefusedUntilSigningInStopsTheFilm() {
        viewing.session.start()
        viewing.server.startAnswer = { _, _ -> refusedPlay(401, "not-signed-in", action = "sign-in") }

        viewing.session.chooseAudio(heldSound, viewing.point())

        assertEquals(PlaybackState.Refused("not-signed-in", Action.SIGN_IN), viewing.states.last())
        assertEquals(listOf("p1"), viewing.server.ended)
    }

    // The playback in the way is ended to make room, so a second refusal leaves nothing playing.
    @Test
    fun aStreamRefusedTwiceAtTheAccountLimitEndsTheFilm() {
        viewing.session.start()
        viewing.server.startAnswer = { _, _ -> refusedPlay(409, "account-stream-limit", action = "retry") }

        viewing.session.chooseAudio(heldSound, viewing.point())

        assertEquals(listOf("p1"), viewing.server.ended)
        assertEquals(3, viewing.server.startRequests.size)
        assertEquals(listOf("hls"), askedDelivery())
        assertEquals(PlaybackState.Refused("account-stream-limit", Action.RETRY), viewing.states.last())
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
