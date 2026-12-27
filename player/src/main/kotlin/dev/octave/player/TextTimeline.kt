package dev.octave.player

import android.os.Handler
import android.os.Looper
import androidx.media3.common.Player
import androidx.media3.common.text.Cue

/**
 * Finds which lines of the subtitle [text] belong to the film's position. [onChange] hears of new [cues] to draw. Call
 * [sync] on whatever may move the film or stop it; between those it wakes itself only where lines are due to change.
 */
internal class TextTimeline(private val player: Player, private val onChange: () -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    private val wake = Runnable(::sync)

    var text: SubtitleText? = null
        set(value) {
            field = value
            sync()
        }

    /** Whether the viewer chose these subtitles. */
    var chosen = false
        set(value) {
            field = value
            sync()
        }

    /** What to draw now. */
    var cues: List<Cue> = emptyList()
        private set

    fun sync() {
        main.removeCallbacks(wake)
        val shown = text?.takeIf { chosen && player.playbackState in SHOWING_STATES } ?: return show(emptyList())
        val position = player.currentPosition
        show(shown.at(position))
        if (!player.isPlaying) return
        val next = shown.nextChangeAfter(position) ?: return
        main.postDelayed(wake, player.waitFor(next - position))
    }

    private fun show(next: List<Cue>) {
        if (next === cues) return
        cues = next
        onChange()
    }
}
