package dev.octave.tv

import android.view.KeyEvent

// What a viewer expects to have focus on a film's or a show's page. Written from the intended behaviour, with its own copy
// of the pages the gate opens: it shares nothing with the app. Sizes are in dp.
internal const val PAGE_BUTTON_HEIGHT = 36

// Resume or Play, the play button: 96 px tall with one block of words.
internal const val PLAY_BUTTON_HEIGHT = 48
internal const val CHOICE_ROW_HEIGHT = 28

// Home's Details, a see-through capsule a control tall.
internal const val DETAILS_HEIGHT = 36

// A choice on a stage: bare words in a focus room a control tall, the first hanging 8 dp into the margin.
internal const val CHOICE_HEIGHT = 36
internal const val CHOICE_HANG = 8

internal sealed interface PageOracle {
    val expected: Expected

    // Select plays a film or an episode, which only the gate's scripted walks do: playing, the band hides after
    // five seconds by itself.
    val maySelect: Boolean get() = true

    // Whether Select has opened the player here, whose band hides by itself while playing.
    val playing: Boolean get() = false

    // Every key does something or nothing harmless on a page.
    val movingKeys: List<Int>
        get() = listOfNotNull(
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_CENTER.takeIf { maySelect },
            KeyEvent.KEYCODE_BACK,
        )

    // Answers whether the press closed the page.
    fun press(key: Int): Boolean

    // Whether the key leaves the page for the rail: Left from its leftmost item, with nothing open over it. Asked
    // before the key is pressed.
    fun leavesForRail(key: Int): Boolean

    // Select held past the long-press time.
    fun holdSelect() = Unit

    // Focus has rested: a season with focus has its episodes listed.
    fun settle() = Unit
}

// A choice row: its name, its values, and the one in use. Values with what they mean under them, as Quality's, are
// taller than a control and read as a block.
internal class ChoiceModel(val name: String, val values: List<String>, val explained: Boolean = false) {
    var chosen = 0
    val opens get() = values.size > 1

    fun expected() = Expected.Control("$name, ${values[chosen]}", height = CHOICE_ROW_HEIGHT)

    fun stageExpected() = Expected.Control("$name, ${values[chosen]}", height = CHOICE_HEIGHT, hangs = CHOICE_HANG)

    fun valueExpected(index: Int): Expected {
        if (explained) return Expected.Block(values[index])
        return Expected.Control(values[index], height = PAGE_BUTTON_HEIGHT)
    }
}

// A menu at its row: Up and Down along it, Select chooses and returns to the row, Back returns unchanged.
internal class MenuModel(private val row: ChoiceModel) {
    var at = row.chosen
        private set

    fun expected() = row.valueExpected(at)

    // Answers whether the menu closed.
    fun press(key: Int): Boolean {
        when (key) {
            KeyEvent.KEYCODE_DPAD_UP -> at = (at - 1).coerceAtLeast(0)
            KeyEvent.KEYCODE_DPAD_DOWN -> at = (at + 1).coerceAtMost(row.values.lastIndex)
            KeyEvent.KEYCODE_DPAD_CENTER -> {
                row.chosen = at
                return true
            }
            KeyEvent.KEYCODE_BACK -> return true
        }
        return false
    }
}

// A side sheet of actions: Up and Down along them, stopping at the ends.
internal class SheetModel(var actions: List<String>, var at: Int = 0) {
    val focused get() = actions[at]

    // Start over on a title's page goes on with its running time and when it ends, which depends on the clock.
    fun expected(): Expected {
        val named = if (focused == START_OVER) Naming.Start else Naming.Whole
        return Expected.Control(focused, height = PAGE_BUTTON_HEIGHT, named = named)
    }

    fun move(key: Int) {
        when (key) {
            KeyEvent.KEYCODE_DPAD_UP -> at = (at - 1).coerceAtLeast(0)
            KeyEvent.KEYCODE_DPAD_DOWN -> at = (at + 1).coerceAtMost(actions.lastIndex)
        }
    }
}

internal const val START_OVER = "Start over"

private fun numbered(vararg titles: String) = titles.mapIndexed { index, title -> "${index + 1}, $title" }

private fun numbersOnly(episodes: Int) = (1..episodes).map { "$it, Episode $it" }

internal fun audio(vararg tracks: String) = ChoiceModel("Audio", tracks.toList())

internal fun subtitles(vararg tracks: String) = ChoiceModel("Subtitles", listOf("Off") + tracks)

internal fun quality(original: String, vararg steps: String) =
    ChoiceModel("Quality", listOf("Automatic", "Original, $original") + steps, explained = true)

internal fun showTracks() = listOf(
    audio("English 5.1, original", "English stereo"),
    subtitles("English", "English for deaf and hard of hearing"),
)

// The pages the gate opens, by the title on their card.
internal val PAGES: Map<String, () -> PageOracle> = mapOf(
    "Nine Winters North" to {
        FilmOracle(
            FilmModel(
                title = "Nine Winters North",
                primary = "Resume, 1 hour 12 minutes left, ends at ",
                descriptionCut = true,
                rows = listOf(
                    audio("English 5.1, original", "English stereo", "English, audio description", "French 5.1"),
                    subtitles("English", "English for deaf and hard of hearing", "French"),
                    ChoiceModel("Version", listOf("4K HDR, original", "1080p")),
                    quality("4K HDR", "1080p", "720p"),
                ),
                more = listOf(START_OVER),
                about = "A surveyor sent to map",
                // Quality wraps onto a line of its own.
                choiceLines = listOf(3, 1),
                cast = "Cast and crew. Ingrid Hale, Maren Voss",
            ),
        )
    },
    "The Long Quiet" to {
        FilmOracle(
            FilmModel(
                title = "The Long Quiet",
                primary = "Play, Ends at ",
                descriptionCut = false,
                rows = listOf(audio("English 5.1, original", "English stereo"), subtitles("English", "French")),
                more = emptyList(),
                about = "",
            ),
        )
    },
    "Saltmarsh Radio" to {
        ShowOracle(
            ShowModel(
                title = "Saltmarsh Radio",
                action = ShowAction("Resume", episode = 4),
                seasons = listOf(
                    numbered(
                        "Dead Air", "The Shipping Forecast", "Long Wave", "Static on the Line", "High Water",
                        "Sign-off",
                    ),
                    numbered(
                        "Back on Air", "Spring Tide", "The Lighthouse Keeper", "The Night Ferry", "Interference",
                        "Last Request", "Low Pressure",
                    ),
                    numbered("New Frequency", "The Second Caller"),
                ),
                nextSeason = 1,
                nextEpisode = 3,
                // The Night Ferry, 22 minutes left of 54.
                resumeFrom = "Resume, 22 minutes left, ends at ",
                watched = (0..5).map { 0 to it } + (0..2).map { 1 to it },
                noteCut = true,
                rows = { showTracks() + quality("1080p", "720p") },
            ),
        )
    },
    "The Understudies" to {
        ShowOracle(ShowModel("The Understudies", ShowAction("Play", 1), List(2) { numbersOnly(6) }))
    },
    "Orrery Lane" to {
        ShowOracle(ShowModel("Orrery Lane", ShowAction("Play", 1), List(7) { numbersOnly(6) }))
    },
)
