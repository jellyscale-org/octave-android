package dev.octave.tv

import android.view.KeyEvent

// What a viewer expects to have focus on a film's or a show's page. Written from the intended behaviour, with its own copy
// of the pages the gate opens: it shares nothing with the app. Sizes are in dp.
internal const val PAGE_BUTTON_HEIGHT = 36

// Play, the play button: 96 px tall with one block of words.
internal const val PLAY_BUTTON_HEIGHT = 48

// A round icon button, Home's Details and a page's More: 72 px across.
internal const val ROUND_BUTTON_SIZE = 36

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

    // Select held past the long-press time: nothing more than Select on a page.
    fun holdSelect() = Unit

    // Focus has rested: nothing on a page waits for it.
    fun settle() = Unit
}

private fun numbered(vararg titles: String) = titles.mapIndexed { index, title -> "${index + 1}, $title" }

private fun numbersOnly(episodes: Int) = (1..episodes).map { "$it, Episode $it" }

// A season with stills names each card "Episode 4: The Night Ferry".
private fun carded(vararg titles: String) = titles.mapIndexed { index, title -> "Episode ${index + 1}: $title" }

// The address the sample's facts come from, the last section under a page's buttons.
private const val SOURCES = "Facts and pictures come from "

// The pages the gate opens, by the title on their card.
internal val PAGES: Map<String, () -> PageOracle> = mapOf(
    "Nine Winters North" to {
        FilmOracle(
            FilmModel(
                "Nine Winters North",
                versions = listOf("4K HDR", "1080p"),
                about = listOf("Nine Winters North: description", "Cast & Crew", "DIRECTED BY", SOURCES),
                resumes = true,
            ),
        )
    },
    "The Long Quiet" to { FilmOracle(FilmModel("The Long Quiet")) },
    "Saltmarsh Radio" to {
        ShowOracle(
            ShowModel(
                title = "Saltmarsh Radio",
                seasons = listOf(
                    numbered(
                        "Dead Air", "The Shipping Forecast", "Long Wave", "Static on the Line", "High Water",
                        "Sign-off",
                    ),
                    carded(
                        "Back on Air", "Spring Tide", "The Lighthouse Keeper", "The Night Ferry", "Interference",
                        "Last Request", "Low Pressure",
                    ),
                    numbered("New Frequency", "The Second Caller"),
                ),
                versions = listOf("1080p", "720p"),
                stillSeasons = setOf(1),
                about = listOf("Saltmarsh Radio: description", "Cast", "STUDIO", SOURCES),
                resume = ResumeAt(season = 1, episode = 3, name = "The Night Ferry"),
            ),
        )
    },
    "The Understudies" to {
        ShowOracle(ShowModel("The Understudies", List(2) { numbersOnly(6) }, versions = listOf("1080p", "720p")))
    },
    "Orrery Lane" to { ShowOracle(ShowModel("Orrery Lane", List(7) { numbersOnly(6) })) },
)
