package dev.octave.tv.title

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import dev.octave.playback.PictureLimit
import dev.octave.tv.KeyGate
import dev.octave.tv.sample.SampleVersion
import dev.octave.tv.settings.LIMIT_CHOICES

// The versions of what Play plays, and which of them is in use.
internal class VersionPicks(
    val versions: List<SampleVersion>,
    initialChosen: Int = 0,
    initialPicked: SampleVersion? = null,
) {
    var chosen by mutableIntStateOf(initialChosen.coerceIn(0, maxOf(versions.lastIndex, 0)))
        private set

    // The version the viewer chose, for Play to ask for; none until they choose, so the server picks what plays.
    var picked by mutableStateOf(initialPicked)
        private set

    val items = List(versions.size) { FocusRequester() }

    fun pick(index: Int) {
        chosen = index
        picked = versions[index]
    }
}

// More's menu: closed, at its rows, at the versions, or at the picture limits. A choice applies at once and closes it.
// `picks` is read each time: on a show's page the versions arrive late and change with the episode, and the menu stays
// as it is meanwhile. `openAt` lets Choose another version open the page with Version already open on the version this
// play hasn't tried.
internal class MoreMenu(
    private val gate: KeyGate,
    openAt: Int? = null,
    private val picks: () -> VersionPicks,
) {
    enum class Level { Closed, Top, Versions, Limits }

    private var asked by mutableStateOf(if (openAt != null) Level.Versions else Level.Closed)

    // The versions can go while they are listed, as Play comes to name another episode.
    val level: Level get() = if (asked == Level.Versions && !offersVersions) Level.Top else asked
    val open: Boolean get() = level != Level.Closed

    val versions: List<SampleVersion> get() = picks().versions
    val offersVersions: Boolean get() = versions.size > 1
    val chosen: Int get() = picks().chosen
    val picked: SampleVersion? get() = picks().picked

    val versionRow = FocusRequester()
    val limitRow = FocusRequester()
    val items: List<FocusRequester> get() = picks().items
    val limits = LIMIT_CHOICES.map { FocusRequester() }

    // The row focus is on, or goes to once the level just opened is drawn.
    private var focusedRow = openAt?.let(items::getOrNull) ?: limitRow

    // Whether the menu moved since its layer last gave focus to what it shows.
    var moving = openAt != null
        private set

    // Where More's button is on screen, so the menu hangs under it.
    var button by mutableStateOf(Rect.Zero)

    private fun rows(): List<FocusRequester> = when (level) {
        Level.Closed -> emptyList()
        Level.Top -> listOfNotNull(versionRow.takeIf { offersVersions }, limitRow)
        Level.Versions -> items
        Level.Limits -> limits
    }

    // Each level takes focus once drawn; presses wait meanwhile.
    private fun moveTo(next: Level, row: FocusRequester = focusedRow) {
        asked = next
        focusedRow = row
        moving = true
        gate.close()
    }

    fun moved() {
        moving = false
    }

    // The row may have gone with the versions it stood for: then the one in use, or the first row, takes focus.
    fun focusLevel(moreButton: FocusRequester) {
        val rows = rows()
        val row = when {
            !open -> moreButton
            focusedRow in rows -> focusedRow
            level == Level.Versions -> rows[chosen]
            else -> rows.first()
        }
        row.requestFocus()
    }

    fun openMenu() = moveTo(Level.Top, if (offersVersions) versionRow else limitRow)

    fun openVersions() = openVersionsAt(chosen)

    fun openVersionsAt(index: Int) {
        val row = items.getOrNull(index) ?: return
        moveTo(Level.Versions, row)
    }

    // Opens on the limit in use.
    fun openLimits(inUse: PictureLimit?) = moveTo(Level.Limits, limits[LIMIT_CHOICES.indexOf(inUse)])

    fun focused(row: FocusRequester) {
        if (!moving) focusedRow = row
    }

    // Up and Down move along the rows and stop at their ends; nothing else moves out of the menu.
    fun press(key: Key) {
        val step = when (key) {
            Key.DirectionUp -> -1
            Key.DirectionDown -> 1
            else -> return
        }
        val rows = rows()
        rows.getOrNull(rows.indexOf(focusedRow) + step)?.requestFocus()
    }

    // A version that can't play on this TV is read, never chosen.
    fun choose(index: Int) {
        if (versions[index].playsHere == false) return
        picks().pick(index)
        close()
    }

    // Presses wait while a limit is saved, so the Play pressed next is sent with it.
    fun holdPresses() = gate.close()

    fun close() {
        if (open) moveTo(Level.Closed)
    }

    // Back steps out a level, to the row that opened it, then closes. Answers whether the menu was open.
    fun back(): Boolean {
        when (level) {
            Level.Closed -> return false
            Level.Top -> close()
            Level.Versions -> moveTo(Level.Top, versionRow)
            Level.Limits -> moveTo(Level.Top, limitRow)
        }
        return true
    }
}
