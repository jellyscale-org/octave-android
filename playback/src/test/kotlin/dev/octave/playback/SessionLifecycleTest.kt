package dev.octave.playback

import dev.octave.contract.decodePlayback
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionLifecycleTest {
    private val samplePlayback = decodePlayback(Published.playback.toString())

    @Test
    fun markEndedIfAwayRecordsOnlyWhileAway() {
        val lifecycle = SessionLifecycle()
        lifecycle.putAway()

        assertTrue(lifecycle.markEndedIfAway(samplePlayback))
        assertTrue(lifecycle.isEndedAway(samplePlayback))
    }

    @Test
    fun markEndedIfAwayAfterComeBackDoesNotRecordStalePlayback() {
        val lifecycle = SessionLifecycle()
        lifecycle.putAway()
        lifecycle.comeBack()

        assertFalse(lifecycle.markEndedIfAway(samplePlayback))
        lifecycle.putAway()
        assertFalse(lifecycle.isEndedAway(samplePlayback))
    }

    @Test
    fun comeBackClearsPreviouslyRecordedEndedAway() {
        val lifecycle = SessionLifecycle()
        lifecycle.putAway()
        assertTrue(lifecycle.markEndedIfAway(samplePlayback))

        lifecycle.comeBack()
        assertFalse(lifecycle.isEndedAway(samplePlayback))

        lifecycle.putAway()
        assertFalse(lifecycle.isEndedAway(samplePlayback))
    }

    @Test
    fun clearEndedAwayDropsEndedReferenceWhileStillAway() {
        val lifecycle = SessionLifecycle()
        lifecycle.putAway()
        assertTrue(lifecycle.markEndedIfAway(samplePlayback))

        lifecycle.clearEndedAway()
        assertFalse(lifecycle.isEndedAway(samplePlayback))
    }
}
