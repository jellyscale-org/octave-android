package dev.octave.tv.grid

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import dev.octave.tv.home.HOME_BACKDROP_REST_MS
import dev.octave.tv.sample.SampleTitle

// Starting pace: half a second before letter stepping begins, then five letters a second by the clock.
internal const val LETTER_HOLD_DELAY_MS = 500L
internal const val LETTER_HOLD_STEP_MS = 200L

// The letter and title count displayed in place of the focused title while holding or resting.
internal data class HeldLetter(val letter: Char, val count: Int)

// One screen-reader announcement emitted on release (or after Rewind/Fast-forward), keyed by `seq` so releasing on
// the same letter twice still announces once each time.
internal data class LetterAnnouncement(val seq: Int, val letter: Char, val count: Int)

// Explicit state machine for holding Up/Down through letters and pressing Rewind/Fast-forward on Films and Shows.
// Holds only viewer-visible state so frame-clock ticks never trigger recomposition between steps.
internal sealed interface LetterHoldPhase {
    data object Idle : LetterHoldPhase

    data class Pending(val key: Key, val direction: Int) : LetterHoldPhase

    data class Holding(
        val key: Key,
        val direction: Int,
        val letter: Char,
        val count: Int,
        val targetIndex: Int,
    ) : LetterHoldPhase

    // Key is still held after reaching either end without having stepped yet; keeps repeats quiet with no letter shown.
    data class AtEnd(val key: Key) : LetterHoldPhase

    data class Resting(val letter: Char, val count: Int, val targetIndex: Int) : LetterHoldPhase
}

// Next title index for a hold step: every step moves at least one row. Going Up moves to the start of the current
// letter first when that start sits on an earlier row, then to the letter before. Stops at the list's ends.
internal fun nextLetterByHold(
    shown: List<SampleTitle>,
    letterStarts: Map<Char, Int>,
    fromIndex: Int,
    direction: Int,
    columns: Int,
): Int? {
    if (shown.isEmpty() || columns <= 0 || fromIndex !in shown.indices) return null
    val currentRow = fromIndex / columns
    val lastRow = shown.lastIndex / columns
    val orderedStarts = letterStarts.values.sorted()
    if (direction > 0) {
        if (currentRow >= lastRow) return null
        return orderedStarts.firstOrNull { start -> start > fromIndex && start / columns > currentRow }
    }
    if (direction < 0) {
        val currentStart = letterStarts[letterOf(shown[fromIndex].title)]
        if (currentStart != null && currentStart / columns < currentRow) return currentStart
        if (currentRow == 0) return null
        return orderedStarts.lastOrNull { start -> start / columns < currentRow }
    }
    return null
}

// Next title index for a Rewind or Fast-forward press: moves one letter per press, including within the same row.
// Rewind moves to the start of the current letter first, then to the letter before. Stops at the list's ends.
internal fun nextLetterByMediaKey(
    shown: List<SampleTitle>,
    letterStarts: Map<Char, Int>,
    fromIndex: Int,
    direction: Int,
): Int? {
    if (shown.isEmpty() || fromIndex !in shown.indices) return null
    val orderedStarts = letterStarts.values.sorted()
    if (direction > 0) {
        return orderedStarts.firstOrNull { start -> start > fromIndex }
    }
    if (direction < 0) {
        val currentStart = letterStarts[letterOf(shown[fromIndex].title)]
        if (currentStart != null && currentStart < fromIndex) return currentStart
        return orderedStarts.lastOrNull { start -> start < fromIndex }
    }
    return null
}

// Drives letter-hold timing from the frame clock, never from remote key repeats.
internal class LetterHoldController {
    var phase by mutableStateOf<LetterHoldPhase>(LetterHoldPhase.Idle)
        private set

    var announcement by mutableStateOf<LetterAnnouncement?>(null)
        private set

    // Card to focus on the frame after a screen-reader announcement composes, so the letter and count read first.
    var pendingFocusIndex by mutableStateOf<Int?>(null)
        private set

    private var announcementSeq = 0

    // Frame-clock bookkeeping stays outside Compose snapshot state so frame ticks never recompose the grid.
    private var downMs = 0L
    private var nextStepAtMs = 0L
    private var restMs = 0L
    private var frameAtMs: Long? = null

    val needsClock: Boolean
        get() = when (phase) {
            is LetterHoldPhase.Pending, is LetterHoldPhase.Holding, is LetterHoldPhase.Resting -> true
            LetterHoldPhase.Idle, is LetterHoldPhase.AtEnd -> false
        }

    val blocksBackdrop: Boolean
        get() = when (phase) {
            is LetterHoldPhase.Pending, is LetterHoldPhase.Holding, is LetterHoldPhase.AtEnd -> true
            LetterHoldPhase.Idle, is LetterHoldPhase.Resting -> false
        }

    val shownLetter: HeldLetter?
        get() = when (val current = phase) {
            is LetterHoldPhase.Holding -> HeldLetter(current.letter, current.count)
            is LetterHoldPhase.Resting -> HeldLetter(current.letter, current.count)
            LetterHoldPhase.Idle, is LetterHoldPhase.Pending, is LetterHoldPhase.AtEnd -> null
        }

    val holdRingIndex: Int?
        get() = when (val current = phase) {
            is LetterHoldPhase.Holding -> current.targetIndex
            is LetterHoldPhase.Resting -> pendingFocusIndex
            LetterHoldPhase.Idle, is LetterHoldPhase.Pending, is LetterHoldPhase.AtEnd -> null
        }

    fun startPending(key: Key, direction: Int) {
        announcement = null
        pendingFocusIndex = null
        resetClock()
        phase = LetterHoldPhase.Pending(key = key, direction = direction)
    }

    fun isHoldingKey(key: Key): Boolean = when (val current = phase) {
        is LetterHoldPhase.Pending -> current.key == key
        is LetterHoldPhase.Holding -> current.key == key
        is LetterHoldPhase.AtEnd -> current.key == key
        LetterHoldPhase.Idle, is LetterHoldPhase.Resting -> false
    }

    // Advances hold or rest timing by one frame timestamp from the screen's frame clock.
    // `onStep` receives the direction (+1 or -1) and returns the landed letter/count/index, or null at a list end.
    fun onFrame(frameMs: Long, onStep: (direction: Int) -> Pair<HeldLetter, Int>?) {
        when (val current = phase) {
            LetterHoldPhase.Idle, is LetterHoldPhase.AtEnd -> return
            is LetterHoldPhase.Pending -> {
                val passed = frameAtMs?.let { (frameMs - it).coerceAtLeast(0L) } ?: 0L
                frameAtMs = frameMs
                downMs += passed
                if (downMs < LETTER_HOLD_DELAY_MS) return
                val landed = onStep(current.direction)
                if (landed == null) {
                    resetClock()
                    phase = LetterHoldPhase.AtEnd(current.key)
                    return
                }
                val (held, targetIndex) = landed
                nextStepAtMs = LETTER_HOLD_DELAY_MS + LETTER_HOLD_STEP_MS
                phase = LetterHoldPhase.Holding(
                    key = current.key,
                    direction = current.direction,
                    letter = held.letter,
                    count = held.count,
                    targetIndex = targetIndex,
                )
            }
            is LetterHoldPhase.Holding -> {
                val passed = frameAtMs?.let { (frameMs - it).coerceAtLeast(0L) } ?: 0L
                frameAtMs = frameMs
                downMs += passed
                if (downMs < nextStepAtMs) return
                nextStepAtMs = if (downMs - nextStepAtMs >= LETTER_HOLD_STEP_MS) {
                    downMs + LETTER_HOLD_STEP_MS
                } else {
                    nextStepAtMs + LETTER_HOLD_STEP_MS
                }
                val landed = onStep(current.direction) ?: return
                val (held, targetIndex) = landed
                phase = current.copy(
                    letter = held.letter,
                    count = held.count,
                    targetIndex = targetIndex,
                )
            }
            is LetterHoldPhase.Resting -> {
                val passed = frameAtMs?.let { (frameMs - it).coerceAtLeast(0L) } ?: 0L
                frameAtMs = frameMs
                restMs += passed
                if (restMs < HOME_BACKDROP_REST_MS) return
                resetClock()
                phase = LetterHoldPhase.Idle
            }
        }
    }

    // Ends an active press. From Holding, keeps the letter and count through the rest and emits one announcement.
    fun release(key: Key? = null, cancelled: Boolean = false, screenReader: Boolean = false) {
        if (key != null && !isHoldingKey(key)) return
        when (val current = phase) {
            is LetterHoldPhase.Pending, is LetterHoldPhase.AtEnd -> {
                resetClock()
                phase = LetterHoldPhase.Idle
            }
            is LetterHoldPhase.Holding -> {
                resetClock()
                if (cancelled) {
                    phase = LetterHoldPhase.Idle
                    if (screenReader) pendingFocusIndex = current.targetIndex
                    return
                }
                emitAnnouncement(current.letter, current.count)
                if (screenReader) pendingFocusIndex = current.targetIndex
                phase = LetterHoldPhase.Resting(
                    letter = current.letter,
                    count = current.count,
                    targetIndex = current.targetIndex,
                )
            }
            LetterHoldPhase.Idle, is LetterHoldPhase.Resting -> return
        }
    }

    // Records a Rewind or Fast-forward jump: shows the letter and count immediately, announces once, and rests.
    fun showMediaStep(held: HeldLetter, targetIndex: Int, deferFocus: Boolean = false) {
        resetClock()
        pendingFocusIndex = if (deferFocus) targetIndex else null
        emitAnnouncement(held.letter, held.count)
        phase = LetterHoldPhase.Resting(
            letter = held.letter,
            count = held.count,
            targetIndex = targetIndex,
        )
    }

    fun consumePendingFocus() {
        pendingFocusIndex = null
    }

    // Moving to a different card while resting immediately brings back that card's title.
    fun onCardFocused(index: Int) {
        val current = phase
        if (current is LetterHoldPhase.Resting && index != current.targetIndex) {
            resetClock()
            phase = LetterHoldPhase.Idle
            announcement = null
        }
    }

    fun cancel() {
        resetClock()
        phase = LetterHoldPhase.Idle
        pendingFocusIndex = null
        announcement = null
    }

    private fun resetClock() {
        downMs = 0L
        nextStepAtMs = 0L
        restMs = 0L
        frameAtMs = null
    }

    private fun emitAnnouncement(letter: Char, count: Int) {
        announcementSeq++
        announcement = LetterAnnouncement(announcementSeq, letter, count)
    }
}
