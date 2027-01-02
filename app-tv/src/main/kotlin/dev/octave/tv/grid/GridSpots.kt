package dev.octave.tv.grid

import androidx.annotation.StringRes
import dev.octave.design.R as SharedR

// The two ways into your library.
internal enum class Collection(@StringRes val heading: Int, @StringRes val countWords: Int) {
    Films(SharedR.string.heading_films, SharedR.string.format_film_count),
    Shows(SharedR.string.heading_shows, SharedR.string.format_show_count),
}

// The controls in the line above the grid, in the order they stand.
internal enum class Pill { NotWatched, Genre, Sort }

// Where focus is on the screen. The index, a menu and the line of controls each return to the grid.
internal sealed interface Spot {
    data object Card : Spot

    data object Line : Spot

    data object Index : Spot

    data object InMenu : Spot

    // The one button under the words that stand where the titles would.
    data object Action : Spot
}

// How the screen brings a row into view, set by the screen as it is drawn.
internal interface GridMover {
    // The row holding this title, where the focused row sits, laid out at once so its card can take focus.
    fun showTitle(index: Int)

    // The row holding this title, scrolled to while focus is in the letters.
    fun previewTitle(index: Int)

    // What sits above the grid, which scrolls away at large text.
    fun showControls()

    // True when the row holding this title is already laid out on screen.
    fun isTitleVisible(index: Int): Boolean = false
}

internal object StandingStill : GridMover {
    override fun showTitle(index: Int) = Unit

    override fun previewTitle(index: Int) = Unit

    override fun showControls() = Unit
}
