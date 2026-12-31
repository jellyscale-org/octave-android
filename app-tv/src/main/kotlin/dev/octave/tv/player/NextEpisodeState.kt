package dev.octave.tv.player

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.octave.player.PlayerPhase

internal const val NEXT_OFFER_AT_MS = 20_000L
internal const val NEXT_COUNT_AT_MS = 10_000L
internal const val NEXT_SELECT_GUARD_MS = 500L
internal const val STILL_WATCHING_AFTER = 3

internal enum class OfferButton { Primary, Secondary }

internal enum class NextAction { PlayNextNow, BackToShow }

// Explicit state machine for the next-episode countdown offer and Still watching? prompt.
internal sealed interface NextOffer {
    data object Hidden : NextOffer

    data class Counting(
        val episode: NextEpisode,
        val secondsLeft: Int,
        val openedAtMs: Long,
        // Captured once as the offer opens, so screen readers hear the initial count and never each tick.
        val announcedSeconds: Int,
        val focused: OfferButton = OfferButton.Primary,
    ) : NextOffer

    data class StillWatching(
        val episode: NextEpisode,
        val focused: OfferButton = OfferButton.Primary,
    ) : NextOffer

    // The viewer chose Watch the credits or pressed Back on the offer; it stays gone for this episode.
    data object Dismissed : NextOffer
}

// Tracks the next episode, whether the offer or Still watching? is showing, and the unattended-episode streak.
internal class NextEpisodeState(
    episodesWithoutPress: Int = 0,
    private val nowMs: () -> Long = { SystemClock.elapsedRealtime() },
) {
    var nextEpisode by mutableStateOf<NextEpisode?>(null)
    var offer by mutableStateOf<NextOffer>(NextOffer.Hidden)
        private set
    var streak by mutableIntStateOf(episodesWithoutPress)
        private set

    val hasNext: Boolean get() = nextEpisode != null
    val isShowing: Boolean get() = offer is NextOffer.Counting || offer is NextOffer.StillWatching
    val isCounting: Boolean get() = offer is NextOffer.Counting
    val isStillWatching: Boolean get() = offer is NextOffer.StillWatching

    private val selectGuarded: Boolean
        get() {
            val current = offer as? NextOffer.Counting ?: return false
            return nowMs() - current.openedAtMs < NEXT_SELECT_GUARD_MS
        }

    fun onKeyPressed() {
        streak = 0
    }

    fun nextStreakForAutoPlay(): Int = streak + 1

    fun updateTiming(
        positionMs: Long,
        durationMs: Long?,
        phase: PlayerPhase,
        overlayShown: Shown,
        failed: Boolean,
    ): NextAction? {
        if (failed) {
            offer = NextOffer.Hidden
            return null
        }
        val next = nextEpisode
        if (next == null) {
            offer = NextOffer.Hidden
            return null
        }
        if (offer == NextOffer.Dismissed) return null
        if (phase == PlayerPhase.ENDED) {
            if (streak + 1 >= STILL_WATCHING_AFTER) {
                val current = offer
                val focused = (current as? NextOffer.StillWatching)?.focused ?: OfferButton.Primary
                offer = NextOffer.StillWatching(next, focused)
                return null
            }
            return NextAction.PlayNextNow
        }
        if (overlayShown != Shown.Nothing) {
            if (offer is NextOffer.Counting) offer = NextOffer.Hidden
            return null
        }
        if (durationMs == null || durationMs <= 0L) return null
        if (streak + 1 >= STILL_WATCHING_AFTER) {
            if (offer is NextOffer.Counting) offer = NextOffer.Hidden
            return null
        }
        val remainingMs = (durationMs - positionMs).coerceAtLeast(0L)
        if (remainingMs <= NEXT_OFFER_AT_MS && phase == PlayerPhase.READY) {
            val seconds = countdownSeconds(remainingMs)
            val current = offer
            offer = if (current is NextOffer.Counting) {
                current.copy(episode = next, secondsLeft = seconds)
            } else {
                NextOffer.Counting(next, seconds, openedAtMs = nowMs(), announcedSeconds = seconds)
            }
            return null
        }
        if (offer is NextOffer.Counting) offer = NextOffer.Hidden
        return null
    }

    fun moveFocus(button: OfferButton) {
        offer = when (val current = offer) {
            is NextOffer.Counting -> current.copy(focused = button)
            is NextOffer.StillWatching -> current.copy(focused = button)
            NextOffer.Hidden, NextOffer.Dismissed -> current
        }
    }

    fun dismiss() {
        streak = 0
        offer = NextOffer.Dismissed
    }

    fun chooseFocused(): NextAction? = when (val current = offer) {
        is NextOffer.Counting -> when (current.focused) {
            OfferButton.Primary -> choosePrimary()
            OfferButton.Secondary -> chooseSecondary()
        }
        is NextOffer.StillWatching -> when (current.focused) {
            OfferButton.Primary -> choosePrimary()
            OfferButton.Secondary -> chooseSecondary()
        }
        NextOffer.Hidden, NextOffer.Dismissed -> null
    }

    fun choosePrimary(): NextAction? {
        if (selectGuarded) return null
        if (!isShowing) return null
        streak = 0
        return NextAction.PlayNextNow
    }

    fun chooseSecondary(): NextAction? = when (offer) {
        is NextOffer.Counting -> {
            if (selectGuarded) return null
            dismiss()
            null
        }
        is NextOffer.StillWatching -> {
            streak = 0
            NextAction.BackToShow
        }
        NextOffer.Hidden, NextOffer.Dismissed -> null
    }
}

// Holds at 10 until the final 10 seconds, then counts down by whole seconds remaining (10 down to 1).
internal fun countdownSeconds(remainingMs: Long): Int {
    val maxSeconds = (NEXT_COUNT_AT_MS / 1_000L).toInt()
    if (remainingMs > NEXT_COUNT_AT_MS) return maxSeconds
    return ((remainingMs.coerceAtLeast(0L) + 999L) / 1_000L).toInt().coerceIn(1, maxSeconds)
}
