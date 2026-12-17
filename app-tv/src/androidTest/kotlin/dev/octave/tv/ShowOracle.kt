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
// are those of the episode Play plays; with two or more, More shows beside Play. `hasAbout`: the page has more to say
// under the episodes, its description cut at rest or its cast or details.
internal class ShowModel(
    val title: String,
    val seasons: List<List<String>>,
    val versions: List<String> = emptyList(),
    val stillSeasons: Set<Int> = emptySet(),
    val hasAbout: Boolean = false,
)

private sealed interface ShowSpot {
    data object Play : ShowSpot

    data object More : ShowSpot

    data class Tab(val season: Int) : ShowSpot

    data class Tile(val season: Int, val episode: Int) : ShowSpot

    data object About : ShowSpot
}

// Play, for the first episode, and More beside it where the episode has two versions or more; the season tabs, with one
// season its heading alone; the open season's tiles or cards; then, where the page has more to say, the description.
// A tab with focus opens its season at once. Down runs from Play to the tabs, the episodes and the description; Up
// from the description returns to the episode last focused. Back closes the page from anywhere on it.
internal class ShowOracle(private val show: ShowModel) : PageOracle {
    private val oneSeason = show.seasons.size == 1
    private var spot: ShowSpot = ShowSpot.Play
    private var open = 0
    private val more = MoreModel(show.versions)

    // The episode last focused in each season, where Down from its tab returns.
    private val last = mutableMapOf<Int, Int>()

    // Select on Play or a tile plays, which only a scripted walk might do; the gate's walks don't.
    override val maySelect: Boolean
        get() = more.open || spot is ShowSpot.Tab || spot == ShowSpot.About || spot == ShowSpot.More

    override val expected: Expected
        get() = if (more.open) more.expected else spotExpected(spot)

    private fun spotExpected(at: ShowSpot): Expected =
        when (at) {
            ShowSpot.More -> Expected.Control("More", ROUND_BUTTON_SIZE, ROUND_BUTTON_SIZE, lift = LIFT_BUTTON)
            ShowSpot.Play -> Expected.Control("Play episode 1, ", height = PLAY_BUTTON_HEIGHT, named = Naming.Start, lift = LIFT_BUTTON)
            is ShowSpot.Tab -> Expected.Control("Season ${at.season + 1}", height = TAB_ROOM_HEIGHT, hangs = TAB_HANG)
            is ShowSpot.Tile -> tileExpected(at)
            ShowSpot.About -> Expected.Block("${show.title}: description")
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
        if (key == KeyEvent.KEYCODE_BACK) return true
        when (val at = spot) {
            ShowSpot.Play -> pressOnPlay(key)
            ShowSpot.More -> pressOnMore(key)
            is ShowSpot.Tab -> pressOnTab(at.season, key)
            is ShowSpot.Tile -> pressOnTile(at, key)
            ShowSpot.About -> if (key == KeyEvent.KEYCODE_DPAD_UP) spot = entered(open)
        }
        return false
    }

    // Play, the first tab and the first tile have nothing to their left, nor has the description.
    override fun leavesForRail(key: Int): Boolean {
        if (key != KeyEvent.KEYCODE_DPAD_LEFT || more.open) return false
        return when (val at = spot) {
            ShowSpot.More -> false
            ShowSpot.Play, ShowSpot.About -> true
            is ShowSpot.Tab -> at.season == 0
            is ShowSpot.Tile -> at.episode == 0
        }
    }

    private fun pressOnPlay(key: Int) {
        when (key) {
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (more.shows) spot = ShowSpot.More
            KeyEvent.KEYCODE_DPAD_DOWN -> spot = belowPlay()
        }
    }

    // Left to Play, Down to the seasons, Select opens the menu.
    private fun pressOnMore(key: Int) {
        when (key) {
            KeyEvent.KEYCODE_DPAD_LEFT -> spot = ShowSpot.Play
            KeyEvent.KEYCODE_DPAD_DOWN -> spot = belowPlay()
            KeyEvent.KEYCODE_DPAD_CENTER -> more.openMenu()
        }
    }

    // The open season's tab; with one season, its tiles.
    private fun belowPlay(): ShowSpot = if (oneSeason) entered(open) else ShowSpot.Tab(open)

    // Along the tabs, each opening its season as it takes focus; Down and Select enter the season.
    private fun pressOnTab(season: Int, key: Int) {
        when (key) {
            KeyEvent.KEYCODE_DPAD_UP -> spot = ShowSpot.Play
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_CENTER -> spot = entered(season)
            KeyEvent.KEYCODE_DPAD_LEFT -> if (season > 0) focusTab(season - 1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (season < show.seasons.lastIndex) focusTab(season + 1)
        }
    }

    private fun focusTab(season: Int) {
        spot = ShowSpot.Tab(season)
        open = season
    }

    // A season entered at the episode last focused there, else its first.
    private fun entered(season: Int): ShowSpot.Tile = ShowSpot.Tile(season, last[season] ?: 0)

    private fun pressOnTile(at: ShowSpot.Tile, key: Int) {
        val lastEpisode = show.seasons[at.season].lastIndex
        when (key) {
            KeyEvent.KEYCODE_DPAD_UP -> spot = if (oneSeason) ShowSpot.Play else ShowSpot.Tab(at.season)
            KeyEvent.KEYCODE_DPAD_DOWN -> if (show.hasAbout) spot = ShowSpot.About
            KeyEvent.KEYCODE_DPAD_LEFT -> if (at.episode > 0) focusTile(at.copy(episode = at.episode - 1))
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (at.episode < lastEpisode) focusTile(at.copy(episode = at.episode + 1))
        }
        if (spot is ShowSpot.Tile) last[at.season] = (spot as ShowSpot.Tile).episode
    }

    private fun focusTile(at: ShowSpot.Tile) {
        spot = at
    }
}
