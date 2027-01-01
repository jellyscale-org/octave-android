package dev.octave.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// A sound switched to is on trial until the film has played a while past the switch: a failure then goes back to the
// sound before; any later failure is not the switch's.
class SoundTrialTest {
    private val trial = SoundTrial()

    @Test
    fun aSoundThatFailsSoonAfterTheSwitchGoesBackToTheOneBefore() {
        trial.switched(from = "mono", to = "stereo", positionMs = 60_000)

        assertTrue(trial.onTrial(positionMs = 61_000))
        assertEquals("mono", trial.before)
    }

    @Test
    fun aSoundThatHasPlayedAWhileIsNoLongerOnTrial() {
        trial.switched(from = "mono", to = "stereo", positionMs = 60_000)

        assertFalse(trial.onTrial(positionMs = 60_000 + SOUND_TRIAL_MS))
    }

    @Test
    fun theSoundAFilmStartsWithIsOnTrialUntilItHasPlayedAWhile() {
        trial.started(positionMs = 60_000)
        trial.jumped(byMs = 600_000)

        assertTrue(trial.onTrial(positionMs = 660_000))
        assertFalse(trial.onTrial(positionMs = 660_000 + SOUND_TRIAL_MS))
    }

    @Test
    fun aFilmStalledRightAfterTheSwitchIsStillOnTrial() {
        trial.switched(from = "mono", to = "stereo", positionMs = 60_000)

        assertTrue(trial.onTrial(positionMs = 60_000))
    }

    @Test
    fun aSecondSwitchWhileOnTrialGoesBackToTheSoundThatPlayedBeforeBoth() {
        trial.switched(from = "mono", to = "stereo", positionMs = 60_000)
        trial.switched(from = "stereo", to = "surround", positionMs = 62_000)

        assertTrue(trial.onTrial(positionMs = 63_000))
        assertEquals("mono", trial.before)
    }

    @Test
    fun aSwitchAfterTheTrialGoesBackToTheSoundThatHadPlayed() {
        trial.switched(from = "mono", to = "stereo", positionMs = 60_000)
        trial.switched(from = "stereo", to = "surround", positionMs = 60_000 + SOUND_TRIAL_MS)

        assertEquals("stereo", trial.before)
    }

    @Test
    fun aMediasOwnChoiceIsASoundToGoBackTo() {
        trial.switched(from = null, to = "stereo", positionMs = 0)

        assertTrue(trial.onTrial(positionMs = 1_000))
        assertNull(trial.before)
    }

    @Test
    fun aSeekBackCountsOnlyTheFilmPlayedSinceTheSwitch() {
        trial.switched(from = "mono", to = "stereo", positionMs = 3_600_000)
        trial.jumped(byMs = 600_000 - 3_600_000)

        assertFalse(trial.onTrial(positionMs = 600_000 + SOUND_TRIAL_MS))
    }

    @Test
    fun aSeekForwardKeepsTheSoundOnTrial() {
        trial.switched(from = "mono", to = "stereo", positionMs = 60_000)
        trial.jumped(byMs = 600_000)

        assertTrue(trial.onTrial(positionMs = 661_000))
    }

    @Test
    fun aSwitchBackToTheSoundBeforeEndsTheTrial() {
        trial.switched(from = "mono", to = "stereo", positionMs = 60_000)
        trial.switched(from = "stereo", to = "mono", positionMs = 62_000)

        assertFalse(trial.onTrial(positionMs = 63_000))
    }

    @Test
    fun nothingIsOnTrialOnceItEnds() {
        trial.switched(from = "mono", to = "stereo", positionMs = 60_000)
        trial.end()

        assertFalse(trial.onTrial(positionMs = 60_000))
    }
}
