package dev.octave.player

import androidx.media3.common.Player
import androidx.media3.common.text.Cue

/**
 * Finds which lines of the subtitle [text] belong to the film's position. [onChange] hears of new [cues] to draw. Call
 * [sync] on whatever may move the film or stop it; between those it wakes itself only where lines are due to change.
 */
internal class TextTimeline(player: Player, private val onChange: () -> Unit) {
    private val schedule = CueSchedule(
        player = player,
        clear = { show(emptyList()) },
        update = ::update,
    )

    var text: SubtitleText? = null
        set(value) {
            field = value
            schedule.sync()
        }

    /** Whether the viewer chose these subtitles. */
    var chosen: Boolean
        get() = schedule.chosen
        set(value) {
            schedule.chosen = value
        }

    /** What to draw now. */
    var cues: List<Cue> = emptyList()
        private set

    fun sync() = schedule.sync()

    fun release() {
        text = null
        schedule.cancelAll()
    }

    private fun update(positionMs: Long, playing: Boolean): Long? {
        val shown = text ?: run {
            show(emptyList())
            return null
        }
        show(shown.at(positionMs))
        return if (playing) shown.nextChangeAfter(positionMs) else null
    }

    private fun show(next: List<Cue>) {
        if (next === cues) return
        cues = next
        onChange()
    }
}
