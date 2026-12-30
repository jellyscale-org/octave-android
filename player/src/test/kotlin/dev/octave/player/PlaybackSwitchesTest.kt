package dev.octave.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackSwitchesTest {
    private val initial = Choices(audioId = "mono", subtitles = SubtitleChoice.Automatic, speed = 1f)
    private val switches = PlaybackSwitches()

    @Test
    fun startsIdleWithNoPendingRollback() {
        assertEquals(SwitchPhase.Idle, switches.phase)
        assertFalse(switches.pending)
        assertFalse(switches.soundSwitching)
        assertFalse(switches.applied)
        assertFalse(switches.reopeningSound)
        assertFalse(switches.failed)
        assertNull(switches.before)
    }

    @Test
    fun audioSwitchTransitionsThroughPendingAppliedAndIdle() {
        switches.start(switches = true, sound = true, before = initial)
        assertTrue(switches.pending)
        assertTrue(switches.soundSwitching)
        assertFalse(switches.applied)
        assertEquals(initial, switches.before)

        assertFalse(switches.tracksChanged(audioSelected = true))
        assertTrue(switches.applied)
        assertTrue(switches.soundSwitching)

        val held = switches.finish()
        assertEquals(HeldRequests(), held)
        assertEquals(SwitchPhase.Idle, switches.phase)
        assertNull(switches.before)
    }

    @Test
    fun reopeningSoundWaitsForAudioToStopBeforeMarkingApplied() {
        switches.reopenSound(before = initial)
        assertTrue(switches.reopeningSound)
        assertTrue(switches.soundSwitching)
        assertFalse(switches.applied)

        // Tracks changing while audio is still selected does not end the reopen step.
        assertFalse(switches.tracksChanged(audioSelected = true))
        assertTrue(switches.reopeningSound)
        assertFalse(switches.applied)

        // Once audio is unselected, the reopen moves into Pending without marking applied yet.
        assertTrue(switches.tracksChanged(audioSelected = false))
        assertFalse(switches.reopeningSound)
        assertTrue(switches.pending)
        assertTrue(switches.waitsForSound)
        assertFalse(switches.applied)

        // The next track update applies the new audio.
        assertFalse(switches.tracksChanged(audioSelected = true))
        assertTrue(switches.applied)
    }

    @Test
    fun subtitleSwitchDoesNotBlockOnSound() {
        switches.start(switches = true, sound = false, before = initial)
        assertTrue(switches.pending)
        assertFalse(switches.waitsForSound)
        assertFalse(switches.soundSwitching)
    }

    @Test
    fun finishingReturnsBothHeldAudioAndSpeedAndClearsQueue() {
        switches.start(switches = true, sound = true, before = initial)
        switches.holdAudio("stereo")
        switches.holdSpeed(1.5f)

        val held = switches.finish()
        assertEquals(HeldRequests(audioId = "stereo", speed = 1.5f), held)
        assertEquals(SwitchPhase.Idle, switches.phase)

        // Starting the queued audio switch keeps speed explicitly re-held until that switch settles.
        switches.start(switches = true, sound = true, before = initial.copy(audioId = "stereo"))
        switches.holdSpeed(checkNotNull(held.speed))

        assertEquals(HeldRequests(audioId = null, speed = 1.5f), switches.finish())
        assertEquals(HeldRequests(), switches.finish())
    }

    @Test
    fun failRollbackDiscardsHeldRequestsAndMarksFailed() {
        switches.start(switches = true, sound = true, before = initial)
        switches.holdAudio("surround")
        switches.holdSpeed(2f)

        switches.failRollback()

        assertEquals(SwitchPhase.Idle, switches.phase)
        assertTrue(switches.failed)
        assertEquals(HeldRequests(), switches.finish())
    }

    @Test
    fun resetForLoadKeepsHeldSpeedOnlyAndClearsFailure() {
        switches.failRollback()
        switches.start(switches = true, sound = true, before = initial)
        switches.holdAudio("surround")
        switches.holdSpeed(1.25f)

        assertEquals(1.25f, switches.resetForLoad())
        assertEquals(SwitchPhase.Idle, switches.phase)
        assertFalse(switches.failed)
        assertEquals(HeldRequests(), switches.finish())
    }
}
