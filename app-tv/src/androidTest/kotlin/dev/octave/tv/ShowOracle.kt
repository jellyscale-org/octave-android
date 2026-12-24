package dev.octave.tv

import android.view.KeyEvent

// A show's page, written from the intended behavior with its own copy of the pages. Sizes are in dp.

// A season's tab: its words in a room 54 px tall, hanging `s` past them.
private const val TAB_ROOM_HEIGHT = 27
private const val TAB_HANG = 8

// An episode's tile, 400 by 152 px, lifting 1.04 with focus.
private const val TILE_WIDTH = 200
private const val TILE_HEIGHT = 76

// An episode's card in a season with stills: a 480 by 270 px still, lifting 1.08 with focus, its words under it.
private const val STILL_WIDTH = 240
private const val STILL_HEIGHT = 135

// A show's seasons, each a list of its episodes' names as a tile starts its name: "4, The Night Ferry", or in a
// season with stills (`stillSeasons`, counted from 0) as a card starts it: "Episode 4: The Night Ferry". `versions`
// are those of the first episode, which Play plays; with two or more, More shows beside Play. `cutDescription`: whether
// two lines cut its description, so More stands at their end. `cast`: how the name of its cast and details starts.
// `resume`: the episode the viewer is part-way through, where there is one.
internal class ShowModel(
    val title: String,
    val seasons: List<List<String>>,
    val versions: List<String> = emptyList(),
    val stillSeasons: Set<Int> = emptySet(),
    val cutDescription: Boolean = false,
    val cast: String? = null,
    val resume: ResumeAt? = null,
)

// An episode part-way through: its season and its place in it, each counted from 0, and its name.
internal class ResumeAt(val season: Int, val episode: Int, val name: String)

private sealed interface ShowSpot {
    data object Description : ShowSpot

    data object Play : ShowSpot

    data object More : ShowSpot

    data class Tab(val season: Int) : ShowSpot

    data class Tile(val season: Int, val episode: Int) : ShowSpot

    data object Cast : ShowSpot
}

// Play, for the first episode, and More beside it where the episode has two versions or more; or, where the viewer is
// part-way through an episode, Resume for it in Play's place, with no More, and its season open; the season tabs, with one
// season its heading alone; the open season's tiles or cards; then, where the page has any, the cast and details, one
// screen with no ring. A tab with focus opens its season at once. Up from the buttons reaches the description's own
// More, where it is cut. Down runs from there to the buttons, the tabs, the episodes and the cast; Up goes back the
// same way, to what was left in each. Going on to the episodes closes the description, as Back on it does; Back
// elsewhere closes the page.
internal class ShowOracle(private val show: ShowModel) : PageOracle {
    private val oneSeason = show.seasons.size == 1
    private val description = DescriptionModel(show.cutDescription)
    private var spot: ShowSpot = ShowSpot.Play

    // Play or More, whichever had focus last.
    private var button: ShowSpot = ShowSpot.Play
    private var open = show.resume?.season ?: 0

    // More's versions are the first episode's, so Resume, which plays another, has none beside it.
    private val more = MoreModel(if (show.resume == null) show.versions else emptyList())

    private val playName = show.resume?.let { "Resume “${it.name}”, " } ?: "Play episode 1, "

    // The episode last focused in each season, where Down from its tab returns: at first, in the resumed season, the
    // episode Resume plays.
    private val last = show.resume?.let { mutableMapOf(it.season to it.episode) } ?: mutableMapOf()

    override val castShown get() = spot == ShowSpot.Cast

    // Select on Play or a tile plays, which only a scripted walk might do; the gate's walks don't.
    override val maySelect: Boolean
        get() = more.open || !(spot == ShowSpot.Play || spot is ShowSpot.Tile)

    override val expected: Expected
        get() = if (more.open) more.expected else spotExpected(spot)

    private fun spotExpected(at: ShowSpot): Expected =
        when (at) {
            ShowSpot.Description -> description.expected
            ShowSpot.More -> Expected.Control("More", ROUND_BUTTON_SIZE, ROUND_BUTTON_SIZE, lift = LIFT_BUTTON)
            ShowSpot.Play -> Expected.Control(playName, height = PLAY_BUTTON_HEIGHT, named = Naming.Start, lift = LIFT_BUTTON)
            is ShowSpot.Tab -> Expected.Control("Season ${at.season + 1}", height = TAB_ROOM_HEIGHT, hangs = TAB_HANG)
            is ShowSpot.Tile -> tileExpected(at)
            ShowSpot.Cast -> Expected.ReadOnlyPanel(checkNotNull(show.cast))
        }

    private fun tileExpected(at: ShowSpot.Tile): Expected {
        val name = show.seasons[at.season][at.episode]
        if (at.season in show.stillSeasons) return Expected.Card(name, STILL_WIDTH, STILL_HEIGHT, captioned = false)
        return Expected.Control(name, TILE_WIDTH, TILE_HEIGHT, named = Naming.Start, lift = LIFT_BUTTON)
    }

    override fun press(key: Int): Boolean {
        if (more.open) {
            more.press(key)
            return false
        }
        if (key == KeyEvent.KEYCODE_BACK) return back()
        when (val at = spot) {
            ShowSpot.Description -> pressOnDescription(key)
            ShowSpot.Play -> pressOnPlay(key)
            ShowSpot.More -> pressOnMore(key)
            is ShowSpot.Tab -> pressOnTab(at.season, key)
            is ShowSpot.Tile -> pressOnTile(at, key)
            ShowSpot.Cast -> if (key == KeyEvent.KEYCODE_DPAD_UP) spot = entered(open)
        }
        return false
    }

    // Answers whether it closed the page.
    private fun back(): Boolean {
        if (spot != ShowSpot.Description || !description.open) return true
        description.close()
        return false
    }

    // Play, the first tab and the first tile have nothing to their left, nor have the description and the cast.
    override fun leavesForRail(key: Int): Boolean {
        if (key != KeyEvent.KEYCODE_DPAD_LEFT || more.open) return false
        return when (val at = spot) {
            ShowSpot.More -> false
            ShowSpot.Description, ShowSpot.Play, ShowSpot.Cast -> true
            is ShowSpot.Tab -> at.season == 0
            is ShowSpot.Tile -> at.episode == 0
        }
    }

    private fun pressOnPlay(key: Int) {
        when (key) {
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (more.shows) spot = ShowSpot.More
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> leaveButtons(key)
        }
    }

    // Up to the description where it is cut; Down to the seasons.
    private fun leaveButtons(key: Int) {
        button = spot
        if (key == KeyEvent.KEYCODE_DPAD_DOWN) spot = belowButtons()
        if (key == KeyEvent.KEYCODE_DPAD_UP && description.cut) spot = ShowSpot.Description
    }

    private fun pressOnDescription(key: Int) {
        when (key) {
            KeyEvent.KEYCODE_DPAD_DOWN -> spot = button
            KeyEvent.KEYCODE_DPAD_CENTER -> description.toggle()
        }
    }

    // Left to Play, Up and Down as from Play, Select opens the menu.
    private fun pressOnMore(key: Int) {
        when (key) {
            KeyEvent.KEYCODE_DPAD_LEFT -> spot = ShowSpot.Play
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> leaveButtons(key)
            KeyEvent.KEYCODE_DPAD_CENTER -> more.openMenu()
        }
    }

    // The open season's tab; with one season, its tiles.
    private fun belowButtons(): ShowSpot = if (oneSeason) entered(open) else ShowSpot.Tab(open)

    // Along the tabs, each opening its season as it takes focus; Down and Select enter the season.
    private fun pressOnTab(season: Int, key: Int) {
        when (key) {
            KeyEvent.KEYCODE_DPAD_UP -> spot = button
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_CENTER -> spot = entered(season)
            KeyEvent.KEYCODE_DPAD_LEFT -> if (season > 0) focusTab(season - 1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (season < show.seasons.lastIndex) focusTab(season + 1)
        }
    }

    private fun focusTab(season: Int) {
        spot = ShowSpot.Tab(season)
        open = season
    }

    // A season entered at the episode last focused there, else its first, which closes the description.
    private fun entered(season: Int): ShowSpot.Tile {
        description.close()
        return ShowSpot.Tile(season, last[season] ?: 0)
    }

    private fun pressOnTile(at: ShowSpot.Tile, key: Int) {
        val lastEpisode = show.seasons[at.season].lastIndex
        when (key) {
            KeyEvent.KEYCODE_DPAD_UP -> spot = if (oneSeason) button else ShowSpot.Tab(at.season)
            KeyEvent.KEYCODE_DPAD_DOWN -> if (show.cast != null) spot = ShowSpot.Cast
            KeyEvent.KEYCODE_DPAD_LEFT -> if (at.episode > 0) focusTile(at.copy(episode = at.episode - 1))
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (at.episode < lastEpisode) focusTile(at.copy(episode = at.episode + 1))
        }
        if (spot is ShowSpot.Tile) last[at.season] = (spot as ShowSpot.Tile).episode
    }

    private fun focusTile(at: ShowSpot.Tile) {
        spot = at
    }
}
