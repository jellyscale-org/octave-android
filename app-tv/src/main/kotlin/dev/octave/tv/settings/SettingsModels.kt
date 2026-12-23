package dev.octave.tv.settings

import android.os.Build
import dev.octave.player.SoundFormat

// The sections down the left of the page, in the design's order.
internal enum class Section { Languages, Playback, Sound, SharedScreen, SignedInDevices, About }

// What the right of the page shows for the open section: its choices, or About's licences, a licence's text, or the
// credits.
internal enum class Pane { Choices, Licences, Text, Credits }

// One of a section's choices, at the right.
internal sealed interface Choice {
    val key: String

    data class Language(val row: LanguageRow) : Choice {
        override val key: String get() = "language-${row.name}"
    }

    data object LanguagesRetry : Choice {
        override val key = "languages-retry"
    }

    data class Step(val seconds: Int) : Choice {
        override val key: String get() = "step-$seconds"
    }

    data object MatchFrameRate : Choice {
        override val key = "match-frame-rate"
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

    data object AskEachTime : Choice {
        override val key = "ask-each-time"
    }

    data object GoStraight : Choice {
        override val key = "go-straight"
    }

    // The account another sign-in goes straight to, shown checked: choosing it changes nothing.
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
}

internal enum class ConfirmFocus { Cancel, SignOut }

internal fun confirmKey(focus: ConfirmFocus): String = when (focus) {
    ConfirmFocus.Cancel -> "device-confirm-cancel"
    ConfirmFocus.SignOut -> "device-confirm-sign-out"
}

// From Android 12 the system's own "match content frame rate" setting decides, so Octave offers its own only before.
private val matchesFrameRate = Build.VERSION.SDK_INT < Build.VERSION_CODES.S

internal val playbackChoices: List<Choice> =
    SKIP_STEPS.map(Choice::Step) + listOfNotNull(Choice.MatchFrameRate.takeIf { matchesFrameRate })

internal fun sectionKey(section: Section): String = "section-${section.name}"
