package dev.octave.tv

import android.view.KeyEvent

// A show's page on its stage, written from the intended behaviour
// with its own copy of the pages. Sizes are in dp.

private const val ROUND_SIZE = 36

// A season's tab: its words in a room a control tall, hanging `s` past them.
private const val TAB_ROOM_HEIGHT = 28
private const val TAB_HANG = 8

// An episode card, 344 by 194 px; its ring goes round its still.
private const val CARD_WIDTH = 172
private const val STILL_HEIGHT = 97

// "Resume episode 4", whichever season is open. It is read on with the time left.
internal class ShowAction(private val verb: String, val episode: Int) {
    val name get() = "$verb episode $episode"
}

// A show's seasons, each a list of its episodes' names as a card starts its name: "4, The Night Ferry".
internal class ShowModel(
    val title: String,
    val action: ShowAction,
    val seasons: List<List<String>>,
    // The episode the action plays: its season and its place in the season.
    val nextSeason: Int = 0,
    val nextEpisode: Int = 0,
    // How the episode under way's page names Resume, where one is under way.
    val resumeFrom: String? = null,
    // The episodes watched, by season and place.
    val watched: List<Pair<Int, Int>> = emptyList(),
    // Whether the note is cut, so that its More shows.
    val noteCut: Boolean = false,
    // Audio, Subtitles, and Quality where offered; made afresh for each page.
    val rows: () -> List<ChoiceModel> = ::showTracks,
)

private sealed interface ShowSpot {
    data object NoteMore : ShowSpot

    data object Action : ShowSpot

    data object Watched : ShowSpot

    data class Choice(val index: Int) : ShowSpot

    data class Tab(val season: Int) : ShowSpot

    data class Card(val season: Int, val episode: Int) : ShowSpot

    data object Note : ShowSpot
}

// The stage: the note's More; the action and the watched button on a row; the choices on a row under them; the season
// tabs, with one season its heading alone; the open season's cards. A tab with focus shows its season once focus
// rests. Back from the tabs or the cards returns to the action, and from the stage leaves the page.
internal class ShowOracle(private val show: ShowModel) : PageOracle {
    private val rows = show.rows()
    private val oneSeason = show.seasons.size == 1
    private var spot: ShowSpot = ShowSpot.Action
    private var open = show.nextSeason
    private var menu: MenuModel? = null
    private val watched = show.watched.toMutableSet()

    // The episode menu and the episode it is for; an episode's page.
    private var episodeMenu: SheetModel? = null
    private var menuFor: ShowSpot.Card? = null
    private var episodePage: FilmOracle? = null

    // Select on the action or a card plays, which only a scripted walk might do; the gate's walks don't.
    override val maySelect: Boolean
        get() {
            episodePage?.let { return it.maySelect }
            val inMenu = episodeMenu?.focused
            if (inMenu != null) return inMenu !in PLAYS
            return spot != ShowSpot.Action && spot !is ShowSpot.Card
        }

    // An episode's page models its own player; the action's Select is not modelled.
    override val playing get() = episodePage?.playing == true

    override val expected: Expected
        get() {
            episodePage?.let { return it.expected }
            menu?.let { return it.expected() }
            episodeMenu?.let { return it.expected() }
            return when (val at = spot) {
                ShowSpot.NoteMore -> Expected.Control("More", height = PAGE_BUTTON_HEIGHT)
                ShowSpot.Action -> Expected.Control(show.action.name, height = PLAY_BUTTON_HEIGHT, named = Naming.Start, lift = LIFT_BUTTON)
                ShowSpot.Watched -> Expected.Control("Watched", ROUND_SIZE, ROUND_SIZE, lift = LIFT_BUTTON)
                is ShowSpot.Choice -> rows[at.index].stageExpected()
                is ShowSpot.Tab ->
                    Expected.Control("Season ${at.season + 1}", height = TAB_ROOM_HEIGHT, hangs = TAB_HANG)
                is ShowSpot.Card ->
                    Expected.Card(show.seasons[at.season][at.episode], CARD_WIDTH, STILL_HEIGHT, captioned = false)
                ShowSpot.Note -> Expected.Block("A late-night presenter")
            }
        }

    override fun settle() {
        episodePage?.settle()
        val at = spot
        if (at is ShowSpot.Tab && episodePage == null) open = at.season
    }

    override fun holdSelect() {
        val at = spot as? ShowSpot.Card ?: return
        if (episodePage != null || anythingOpen()) return
        openEpisodeMenu(at)
    }

    override fun press(key: Int): Boolean {
        episodePage?.let { page ->
            if (page.press(key)) episodePage = null
            return false
        }
        if (pressInOpen(key)) return false
        if (key == KeyEvent.KEYCODE_BACK) return back()
        when (val at = spot) {
            ShowSpot.NoteMore -> pressOnNoteMore(key)
            ShowSpot.Action -> pressOnButton(key, left = null, right = ShowSpot.Watched)
            ShowSpot.Watched -> pressOnWatched(key)
            is ShowSpot.Choice -> pressOnChoice(at.index, key)
            is ShowSpot.Tab -> pressOnTab(at.season, key)
            is ShowSpot.Card -> pressOnCard(at, key)
            // The note's sheet scrolls; nothing moves focus out of it but Back.
            ShowSpot.Note -> Unit
        }
        return false
    }

    // The note's More, the action, and the first choice, tab and card have nothing to their left; an episode's page
    // answers for itself.
    override fun leavesForRail(key: Int): Boolean {
        episodePage?.let { return it.leavesForRail(key) }
        if (key != KeyEvent.KEYCODE_DPAD_LEFT || menu != null || episodeMenu != null) return false
        return when (val at = spot) {
            ShowSpot.NoteMore, ShowSpot.Action -> true
            ShowSpot.Watched, ShowSpot.Note -> false
            is ShowSpot.Choice -> at.index == 0
            is ShowSpot.Tab -> at.season == 0
            is ShowSpot.Card -> at.episode == 0
        }
    }

    private fun anythingOpen() = menu != null || episodeMenu != null || spot == ShowSpot.Note

    // A choice's menu or the episode menu. Answers whether one was open.
    private fun pressInOpen(key: Int): Boolean {
        menu?.let { shown ->
            if (shown.press(key)) menu = null
            return true
        }
        episodeMenu?.let { shown ->
            pressInEpisodeMenu(shown, key)
            return true
        }
        return false
    }

    private fun pressOnNoteMore(key: Int) {
        when (key) {
            KeyEvent.KEYCODE_DPAD_DOWN -> spot = ShowSpot.Action
            KeyEvent.KEYCODE_DPAD_CENTER -> spot = ShowSpot.Note
        }
    }

    // The action and the watched button: Up to the note's More where it is cut, Down to the first choice.
    private fun pressOnButton(key: Int, left: ShowSpot?, right: ShowSpot?) {
        when (key) {
            KeyEvent.KEYCODE_DPAD_UP -> if (show.noteCut) spot = ShowSpot.NoteMore
            KeyEvent.KEYCODE_DPAD_DOWN -> spot = ShowSpot.Choice(0)
            KeyEvent.KEYCODE_DPAD_LEFT -> left?.let { spot = it }
            KeyEvent.KEYCODE_DPAD_RIGHT -> right?.let { spot = it }
        }
    }

    // Select marks the episode the action plays, or unmarks it; focus stays.
    private fun pressOnWatched(key: Int) {
        if (key != KeyEvent.KEYCODE_DPAD_CENTER) return pressOnButton(key, left = ShowSpot.Action, right = null)
        val next = show.nextSeason to show.nextEpisode
        if (next in watched) watched -= next else watched += next
    }

    private fun pressOnChoice(index: Int, key: Int) {
        when (key) {
            KeyEvent.KEYCODE_DPAD_UP -> spot = ShowSpot.Action
            KeyEvent.KEYCODE_DPAD_DOWN -> spot = if (oneSeason) entered(open) else ShowSpot.Tab(open)
            KeyEvent.KEYCODE_DPAD_LEFT -> if (index > 0) spot = ShowSpot.Choice(index - 1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (index < rows.lastIndex) spot = ShowSpot.Choice(index + 1)
            KeyEvent.KEYCODE_DPAD_CENTER -> if (rows[index].opens) menu = MenuModel(rows[index])
        }
    }

    private fun pressOnTab(season: Int, key: Int) {
        when (key) {
            KeyEvent.KEYCODE_DPAD_UP -> spot = ShowSpot.Choice(0)
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_CENTER -> spot = entered(season)
            KeyEvent.KEYCODE_DPAD_LEFT -> if (season > 0) spot = ShowSpot.Tab(season - 1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (season < show.seasons.lastIndex) spot = ShowSpot.Tab(season + 1)
        }
    }

    // The season shows, entered at the action's episode if it is that season's, else at its first.
    private fun entered(season: Int): ShowSpot.Card {
        open = season
        val episode = if (season == show.nextSeason) show.nextEpisode else 0
        return ShowSpot.Card(season, episode)
    }

    private fun pressOnCard(at: ShowSpot.Card, key: Int) {
        val last = show.seasons[at.season].lastIndex
        when (key) {
            KeyEvent.KEYCODE_DPAD_UP -> spot = if (oneSeason) ShowSpot.Choice(0) else ShowSpot.Tab(at.season)
            KeyEvent.KEYCODE_DPAD_LEFT -> if (at.episode > 0) spot = at.copy(episode = at.episode - 1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (at.episode < last) spot = at.copy(episode = at.episode + 1)
            KeyEvent.KEYCODE_MENU -> openEpisodeMenu(at)
        }
    }

    // The server's place: marking on the page keeps it.
    private fun isUnderWay(at: ShowSpot.Card) =
        at.season == show.nextSeason && at.episode == show.nextEpisode && show.resumeFrom != null &&
            (at.season to at.episode) !in show.watched

    // Play or Resume first, then the title menu's other items the server can carry out, then Episode page.
    private fun episodeActions(at: ShowSpot.Card): List<String> {
        val underWay = isUnderWay(at)
        val marked = (at.season to at.episode) in watched
        return listOfNotNull(
            if (underWay) "Resume" else "Play",
            if (marked) "Mark as not watched" else "Mark as watched",
            START_OVER.takeIf { underWay },
            "Episode page",
        )
    }

    private fun openEpisodeMenu(at: ShowSpot.Card) {
        menuFor = at
        episodeMenu = SheetModel(episodeActions(at))
    }

    // Marking keeps the menu open on the opposite; Episode page opens it; the rest close on the card.
    private fun pressInEpisodeMenu(shown: SheetModel, key: Int) {
        val at = menuFor ?: return
        when (key) {
            KeyEvent.KEYCODE_BACK -> episodeMenu = null
            KeyEvent.KEYCODE_DPAD_CENTER -> chooseInMenu(shown, at)
            else -> shown.move(key)
        }
    }

    private fun chooseInMenu(shown: SheetModel, at: ShowSpot.Card) {
        val chosen = shown.focused
        if (chosen.startsWith("Mark as")) {
            val key = at.season to at.episode
            if (key in watched) watched -= key else watched += key
            shown.actions = episodeActions(at)
            return
        }
        episodeMenu = null
        if (chosen == "Episode page") episodePage = FilmOracle(episodeModel(at))
    }

    // An episode's page: Play, or Resume from its place, with More for its place actions; the show's choices.
    private fun episodeModel(at: ShowSpot.Card): FilmModel {
        val underWay = isUnderWay(at)
        val name = show.seasons[at.season][at.episode].substringAfter(", ")
        return FilmModel(
            title = name,
            primary = if (underWay) show.resumeFrom.orEmpty() else "Play, Ends at ",
            descriptionCut = false,
            rows = show.rows(),
            more = if (underWay) listOf(START_OVER) else emptyList(),
            about = "",
        )
    }

    // The note's sheet closes on its More; from the tabs or the cards, the action; from the stage, the page closes.
    private fun back(): Boolean {
        when (spot) {
            ShowSpot.Note -> spot = ShowSpot.NoteMore
            is ShowSpot.Tab, is ShowSpot.Card -> spot = ShowSpot.Action
            else -> return true
        }
        return false
    }

    private companion object {
        val PLAYS = setOf("Play", "Resume", START_OVER)
    }
}
