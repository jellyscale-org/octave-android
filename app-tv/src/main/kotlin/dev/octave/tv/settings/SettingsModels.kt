package dev.octave.tv.settings

import android.os.Build
import androidx.compose.ui.input.key.Key
import dev.octave.player.SoundFormat

// The sections down the left of the page, in the design's order.
internal enum class Section { Languages, Name, Playback, Sound, SharedScreen, SignedInDevices, Account, About }

// What the right of the page shows for the open section: its choices, a Playback setting's own choices, or About's
// licences, a licence's text, or the credits.
internal enum class Pane { Choices, SkipStep, PictureLimit, Licences, Text, Credits }

// One of a section's choices, at the right.
internal sealed interface Choice {
    val key: String

    data class Language(val row: LanguageRow) : Choice {
        override val key: String get() = "language-${row.name}"
    }

    data object LanguagesRetry : Choice {
        override val key = "languages-retry"
    }

    data object Name : Choice {
        override val key = "name"
    }

    data object SkipStep : Choice {
        override val key = "skip-step"
    }

    data object PictureLimit : Choice {
        override val key = "picture-limit"
    }

    data class Step(val seconds: Int) : Choice {
        override val key: String get() = "step-$seconds"
    }

    data object MatchFrameRate : Choice {
        override val key = "match-frame-rate"
    }

    // A picture limit; null for none.
    data class Limit(val limit: dev.octave.playback.PictureLimit?) : Choice {
        override val key: String get() = "limit-${limit?.name}"
    }

    data object SoundAutomatic : Choice {
        override val key = "sound-automatic"
    }

    data object SoundChosen : Choice {
        override val key = "sound-chosen"
    }

    // A format under Send as it is: a switch where this TV reports it, a row that opens the TV's settings where not.
    data class Sound(val format: SoundFormat) : Choice {
        override val key: String get() = "sound-${format.name}"
    }

    data object AskWhosWatching : Choice {
        override val key = "ask-whos-watching"
    }

    data object GoStraight : Choice {
        override val key = "go-straight"
    }

    // Another profile than the one in use, which the TV goes straight to, shown checked: choosing it changes nothing.
    data object StraightToAnother : Choice {
        override val key = "straight-to-another"
    }

    data object Licences : Choice {
        override val key = "licences"
    }

    data object Credits : Choice {
        override val key = "credits"
    }

    data class Device(val id: String) : Choice {
        override val key: String get() = "device-$id"
    }

    data object DevicesRetry : Choice {
        override val key = "devices-retry"
    }

    data object UseAnotherAddress : Choice {
        override val key = "use-another-address"
    }

    data object SignOut : Choice {
        override val key = "sign-out"
    }
}

// What presses what has focus.
internal val SELECT = setOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter)

internal enum class ConfirmFocus { Cancel, SignOut }

internal fun confirmKey(focus: ConfirmFocus): String = when (focus) {
    ConfirmFocus.Cancel -> "device-confirm-cancel"
    ConfirmFocus.SignOut -> "device-confirm-sign-out"
}

// From Android 12 the system's own "match content frame rate" setting decides, so Octave offers its own only before.
private val matchesFrameRate = Build.VERSION.SDK_INT < Build.VERSION_CODES.S

internal val skipStepChoices: List<Choice.Step> = SKIP_STEPS.map(Choice::Step)

internal val limitChoices: List<Choice.Limit> = LIMIT_CHOICES.map(Choice::Limit)

internal val playbackChoices: List<Choice> = listOfNotNull(
    Choice.SkipStep,
    Choice.MatchFrameRate.takeIf { matchesFrameRate },
    Choice.PictureLimit,
)

internal fun sectionKey(section: Section): String = "section-${section.name}"
