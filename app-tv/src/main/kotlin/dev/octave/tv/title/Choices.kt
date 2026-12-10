package dev.octave.tv.title

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import dev.octave.tv.sample.SampleQualities
import dev.octave.tv.sample.SampleTracks
import kotlin.math.abs
import kotlin.math.roundToInt

internal enum class ChoiceKind { Audio, Subtitles, Version, Quality }

// A choice row: how many values its menu offers, and which one is in use.
internal class Choice(val kind: ChoiceKind, val size: Int, chosen: Int) {
    var chosen by mutableIntStateOf(chosen)
    val row = FocusRequester()
    val items = List(size) { FocusRequester() }

    // Where the row is on screen, so its menu opens beside it.
    var rowBounds by mutableStateOf(Rect.Zero)

    // A row with nothing else to choose, such as "None in this file", opens no menu.
    val opens: Boolean get() = size > 1
}

// A value in a choice's menu, with what it means under it where that needs saying.
internal data class ChoiceValue(val words: String, val help: String? = null)

// The page's choice rows and their menus: at most one open, holding focus until it closes.
internal class ChoiceMenus(val choices: List<Choice>) {
    var open: Choice? by mutableStateOf(null)
        private set

    // The value focused in the open menu.
    private var focusedItem = 0

    val kinds: List<ChoiceKind> get() = choices.map { it.kind }

    fun choice(kind: ChoiceKind): Choice = choices.first { it.kind == kind }

    // On a choices row that wraps: the choice on the line above (`step` -1) or below (1), the nearest across; none
    // past the first or last line.
    fun onLine(kind: ChoiceKind, step: Int): ChoiceKind? {
        val across = choice(kind).rowBounds.center.x
        val lines = choices.groupBy { it.rowBounds.top.roundToInt() }.toSortedMap().values.toList()
        val line = lines.indexOfFirst { onIt -> onIt.any { it.kind == kind } }
        val next = lines.getOrNull(line + step) ?: return null
        return next.minBy { abs(it.rowBounds.center.x - across) }.kind
    }

    // Opens on the value in use, focused.
    fun open(choice: Choice) {
        if (!choice.opens) return
        open = choice
        choice.items[choice.chosen].requestFocus()
    }

    fun focused(index: Int) {
        focusedItem = index
    }

    // Up and Down move along the open menu and stop at its ends; nothing else moves out of it.
    fun press(key: Key) {
        val shown = open ?: return
        val step = when (key) {
            Key.DirectionUp -> -1
            Key.DirectionDown -> 1
            else -> return
        }
        shown.items.getOrNull(focusedItem + step)?.requestFocus()
    }

    // Choosing closes the menu on its row, which shows the new value.
    fun choose(choice: Choice, index: Int) {
        choice.chosen = index
        close()
    }

    // Back closes the open menu unchanged. Answers whether one was open.
    fun close(): Boolean {
        val shown = open ?: return false
        open = null
        shown.row.requestFocus()
        return true
    }
}

// The rows a title's page offers, in order: Audio and Subtitles where the server says what the file holds, Version
// where there is more than one, and Quality where lighter pictures are offered.
// shortcut: a choice lasts while its page is open; keep it with the title, and Quality on this device, once the
// player takes the page's choices.
internal fun titleChoices(tracks: SampleTracks?, versions: Int, qualities: SampleQualities?): ChoiceMenus =
    ChoiceMenus(
        tracks?.let(::trackChoices).orEmpty() + listOfNotNull(
            Choice(ChoiceKind.Version, versions, 0).takeIf { versions > 1 },
            qualities?.let { Choice(ChoiceKind.Quality, qualityValues(it), 0) },
        ),
    )

// Audio and Subtitles for a file's tracks: Subtitles offers Off before them.
private fun trackChoices(tracks: SampleTracks): List<Choice> = listOf(
    Choice(ChoiceKind.Audio, tracks.audio.size, 0),
    Choice(ChoiceKind.Subtitles, subtitleValues(tracks), tracks.subtitlesOn?.plus(1) ?: 0),
)

// Off and each track; a file with none offers nothing to choose.
private fun subtitleValues(tracks: SampleTracks): Int {
    if (tracks.subtitles.isEmpty()) return 1
    return tracks.subtitles.size + 1
}

// Automatic, the original, then each lighter step.
private fun qualityValues(qualities: SampleQualities): Int = 2 + qualities.steps.size
