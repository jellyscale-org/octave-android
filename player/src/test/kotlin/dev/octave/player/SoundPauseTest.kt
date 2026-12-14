package dev.octave.player

import android.app.Application
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.Looper
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog

// Media3 pauses a film itself when its sound goes: a sound system switched off, or another app taking the sound for
// good. The player says so, and logs why.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SoundPauseTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val context: Application = RuntimeEnvironment.getApplication()
    private val audio = shadowOf(context.getSystemService(AudioManager::class.java))
    private lateinit var player: VideoPlayer

    @Before
    fun start() {
        player = VideoPlayer(context, okhttp3.OkHttpClient())
    }

    @After
    fun stop() = player.release()

    @Test
    fun saysItPausedWhenAnotherAppTakesTheSoundForGood() {
        play()

        loseFocus()
        waitUntil(player) { !player.state.playWhenReady }

        assertTrue(player.state.pausedForSound)
        assertTrue(logged("another app took the sound"))
        player.play()
        waitUntil(player) { player.state.playWhenReady }
        assertFalse(player.state.pausedForSound)
    }

    @Test
    fun saysItPausedWhenTheSoundOutputGoesAway() {
        play()
        // Media3 listens for it from its own thread.
        waitUntil(player) { shadowOf(context).registeredReceivers.any { it.intentFilter.hasAction(AudioManager.ACTION_AUDIO_BECOMING_NOISY) } }

        context.sendBroadcast(Intent(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        waitUntil(player) { !player.state.playWhenReady }

        assertTrue(player.state.pausedForSound)
        assertTrue(logged("the sound output went away"))
    }

    // Once the sound is lost, Media3 gives the same reason for the viewer's own pause.
    @Test
    fun theViewersOwnPauseIsTheirsAfterTheSoundWasLost() {
        play()
        loseFocus()
        waitUntil(player) { player.state.pausedForSound }
        player.play()
        waitUntil(player) { player.state.playWhenReady }

        loseFocus()
        waitUntil(player) { player.state.pausedForSound }
        player.pause()
        // Media3 answers a lost sound on its own thread, and only once its playback thread has caught up with the
        // pause: how many answers it gives is its business, and every one it has has landed once the main looper has
        // run dry. The pause is still the viewer's.
        shadowOf(Looper.getMainLooper()).idle()

        assertFalse(player.state.pausedForSound)
        assertFalse(player.state.playWhenReady)
    }

    // Paused by the viewer, who may have hidden the band, the film is theirs to play again: losing the sound changes
    // nothing they see.
    @Test
    fun losingTheSoundWhilePausedLeavesTheViewersPause() {
        play()
        player.pause()
        waitUntil(player) { !player.state.playWhenReady }

        loseFocus()
        waitUntil(player) { lossesLogged() == 1 }

        assertFalse(player.state.pausedForSound)
    }

    @Test
    fun aViewersPauseIsNotAPauseForTheSound() {
        play()

        player.pause()
        waitUntil(player) { !player.state.playWhenReady }

        assertFalse(player.state.pausedForSound)
    }

    // Long enough that Robolectric, which runs through a film far faster than a device, is still in it.
    private fun play() {
        val file = folder.newFile()
        file.writeBytes(wav(seconds = 30))
        player.load(Media(Uri.fromFile(file).toString()))
        waitUntil(player) { player.state.playWhenReady && audio.lastAudioFocusRequest != null }
    }

    private fun loseFocus() = audio.lastAudioFocusRequest.listener.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS)

    private fun logged(words: String) = ShadowLog.getLogsForTag("OctavePlayer").any { words in it.msg }

    private fun lossesLogged() = ShadowLog.getLogsForTag("OctavePlayer").count { "another app took the sound" in it.msg }
}
