package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import android.view.KeyEvent.KEYCODE_MENU

// The focus gate's steps, and its walks through the film and show pages it opens.

internal sealed interface Step {
    val keys: List<Int>

    data class Tap(val key: Int) : Step {
        override val keys = listOf(key)
    }

    data class Hold(val key: Int, val presses: Int) : Step {
        override val keys = List(presses) { key }
    }

    // Separate presses with no pause between them.
    data class Burst(override val keys: List<Int>) : Step
}

internal fun taps(vararg keys: Int): List<Step> = keys.map { Step.Tap(it) }

internal fun times(count: Int, key: Int): List<Step> = List(count) { Step.Tap(key) }

// Select held past the long-press time.
private val HOLD_SELECT = Step.Hold(KEYCODE_DPAD_CENTER, 6)

// From Home's opening on Resume: Recently added's first film opens its page, quickly too, and Back returns to the
// card; then a show of numbered episodes. It ends where it began, on Resume.
internal fun homePages(): List<Step> = buildList {
    addAll(taps(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_CENTER))
    addAll(filmWalk(rows = 2, hasMore = false, descriptionCut = false))
    add(Step.Burst(listOf(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_DOWN)))
    add(Step.Burst(listOf(KEYCODE_BACK, KEYCODE_DPAD_RIGHT)))
    add(Step.Tap(KEYCODE_DPAD_LEFT))
    add(Step.Burst(listOf(KEYCODE_DPAD_CENTER, KEYCODE_BACK)))
    add(Step.Hold(KEYCODE_DPAD_RIGHT, 8))
    add(Step.Tap(KEYCODE_DPAD_CENTER))
    addAll(numberedShowWalk())
    add(Step.Hold(KEYCODE_DPAD_LEFT, 8))
    addAll(taps(KEYCODE_DPAD_UP, KEYCODE_DPAD_UP))
}

// From a film's page on Resume: the player and back; the description's More and About where it is cut; along the
// buttons to both ends, Left from Resume to the rail and Right back; the watched button on and off, and More's sheet;
// along the choices to both ends, Left from the first to the rail and Right back; Cast and crew where there is one,
// About at its people and Back twice to Resume; a choice's menu moved in, chosen from, opened again and closed with
// Back; quick pairs; and Back to the card.
private fun filmWalk(rows: Int, hasMore: Boolean, descriptionCut: Boolean, hasCast: Boolean = false): List<Step> =
    buildList {
        val buttonsAfterPlay = if (hasMore) 2 else 1
        addAll(playerWalk())
        if (descriptionCut) addAll(taps(KEYCODE_DPAD_UP, KEYCODE_DPAD_CENTER, KEYCODE_DPAD_DOWN, KEYCODE_BACK, KEYCODE_DPAD_DOWN))
        addAll(times(buttonsAfterPlay + 1, KEYCODE_DPAD_RIGHT))
        addAll(times(buttonsAfterPlay, KEYCODE_DPAD_LEFT))
        addAll(taps(KEYCODE_DPAD_LEFT, KEYCODE_DPAD_RIGHT))
        addAll(taps(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_CENTER, KEYCODE_DPAD_CENTER, KEYCODE_DPAD_RIGHT))
        if (hasMore) addAll(moreWalk())
        addAll(times(buttonsAfterPlay, KEYCODE_DPAD_LEFT))
        add(Step.Tap(KEYCODE_DPAD_DOWN))
        addAll(times(rows, KEYCODE_DPAD_RIGHT))
        addAll(times(rows - 1, KEYCODE_DPAD_LEFT))
        addAll(taps(KEYCODE_DPAD_LEFT, KEYCODE_DPAD_RIGHT))
        if (hasCast) {
            add(Step.Hold(KEYCODE_DPAD_DOWN, rows + 1))
            addAll(taps(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_DOWN, KEYCODE_BACK, KEYCODE_BACK, KEYCODE_DPAD_DOWN))
        }
        addAll(taps(KEYCODE_DPAD_CENTER))
        addAll(taps(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_UP, KEYCODE_DPAD_LEFT, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_DOWN))
        addAll(taps(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_CENTER, KEYCODE_BACK))
        add(Step.Burst(listOf(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_CENTER)))
        add(Step.Burst(listOf(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN)))
        add(Step.Burst(listOf(KEYCODE_DPAD_UP, KEYCODE_DPAD_UP)))
        add(Step.Tap(KEYCODE_BACK))
    }

// From More: its sheet on Start over, Down and Up going nowhere, Back to More, and Right going nowhere.
private fun moreWalk(): List<Step> = buildList {
    addAll(taps(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_UP, KEYCODE_BACK, KEYCODE_DPAD_RIGHT))
}

// From Resume or Play: the film plays, Select pauses it on the band's Play, along the buttons to both ends, the
// timeline and back down, Subtitles and audio through both lists, the sound changed while the subtitles are the
// player's own pick, a subtitle chosen, the sound changed again, closed with Back, then Back hides the band and Back
// again returns to Resume or Play. Paused, the band never hides by itself, so nothing but the keys moves focus.
private fun playerWalk(): List<Step> = buildList {
    addAll(taps(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_CENTER))
    addAll(times(2, KEYCODE_DPAD_LEFT))
    addAll(taps(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_CENTER))
    addAll(times(2, KEYCODE_DPAD_RIGHT))
    addAll(taps(KEYCODE_DPAD_UP, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_LEFT, KEYCODE_DPAD_DOWN))
    addAll(taps(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_CENTER))
    addAll(times(4, KEYCODE_DPAD_UP))
    addAll(taps(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_UP, KEYCODE_DPAD_LEFT))
    add(Step.Tap(KEYCODE_BACK))
    addAll(soundSwitchWalk())
    addAll(taps(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_CENTER))
    addAll(soundSwitchWalk())
    addAll(taps(KEYCODE_BACK, KEYCODE_DPAD_DOWN))
    addAll(taps(KEYCODE_BACK, KEYCODE_BACK))
}

// From Subtitles and audio's button: French sound chosen and the overlay opened again on the subtitles in use, then
// English chosen and opened again. It ends with the overlay open.
private fun soundSwitchWalk(): List<Step> = buildList {
    addAll(taps(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_CENTER, KEYCODE_DPAD_CENTER))
    addAll(taps(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_UP, KEYCODE_DPAD_CENTER, KEYCODE_DPAD_CENTER))
}

// From a show's page whose episodes are known by number, two seasons of six: Audio's menu chosen from, Subtitles'
// menu closed with Back, nothing after Subtitles; the tabs to the last, the other season entered, its cards to their
// end, Back to Play and Down to the tabs again, and Left and Down together; the Menu key's menu marking and
// unmarking; a held Select's menu to an episode's page and back to its card; Back to Play, and Back out.
private fun numberedShowWalk(): List<Step> = buildList {
    addAll(taps(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_CENTER, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_CENTER))
    addAll(taps(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_CENTER, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_UP))
    addAll(taps(KEYCODE_BACK, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_DOWN))
    add(Step.Hold(KEYCODE_DPAD_RIGHT, 3))
    add(Step.Tap(KEYCODE_DPAD_DOWN))
    add(Step.Hold(KEYCODE_DPAD_RIGHT, 8))
    addAll(taps(KEYCODE_DPAD_LEFT, KEYCODE_DPAD_UP, KEYCODE_BACK, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN))
    add(Step.Burst(listOf(KEYCODE_DPAD_LEFT, KEYCODE_DPAD_DOWN)))
    addAll(taps(KEYCODE_MENU, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_CENTER, KEYCODE_DPAD_CENTER, KEYCODE_BACK))
    add(HOLD_SELECT)
    addAll(taps(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_CENTER))
    addAll(taps(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_UP))
    addAll(taps(KEYCODE_DPAD_UP, KEYCODE_BACK))
    addAll(taps(KEYCODE_BACK, KEYCODE_BACK))
}

// From Films' first card: Nine Winters North, the third row's fourth card, its page, and back to the first card.
internal fun filmFromFilms(): List<Step> = buildList {
    addAll(times(3, KEYCODE_DPAD_DOWN))
    addAll(times(2, KEYCODE_DPAD_RIGHT))
    add(Step.Tap(KEYCODE_DPAD_CENTER))
    addAll(filmWalk(rows = 4, hasMore = true, descriptionCut = true, hasCast = true))
    addAll(times(2, KEYCODE_DPAD_LEFT))
    addAll(times(3, KEYCODE_DPAD_UP))
}

// From Shows' first card: Saltmarsh Radio, under way in its second season, then Orrery Lane, whose seven seasons'
// tabs all fit on its page, each page and back to the first card.
internal fun showsFromShows(): List<Step> = buildList {
    addAll(times(3, KEYCODE_DPAD_DOWN))
    add(Step.Tap(KEYCODE_DPAD_RIGHT))
    add(Step.Tap(KEYCODE_DPAD_CENTER))
    addAll(showUnderWayWalk())
    add(Step.Tap(KEYCODE_DPAD_LEFT))
    addAll(times(3, KEYCODE_DPAD_UP))
    addAll(times(2, KEYCODE_DPAD_DOWN))
    add(Step.Tap(KEYCODE_DPAD_RIGHT))
    add(Step.Tap(KEYCODE_DPAD_CENTER))
    addAll(manySeasonsWalk())
    add(Step.Tap(KEYCODE_DPAD_LEFT))
    addAll(times(2, KEYCODE_DPAD_UP))
}

// Audio's menu chosen from; Quality's menu along and closed; the watched button on and off; the note's More, its
// sheet and Back; the open season's tab and its cards from the place to their end; the tabs to the last, that season
// entered, and Down from the open season's tab at the place; a held Select's menu on the place, marking it and back;
// to the episode's page, More's sheet there, the choices, and Back to the card; Right and Down together into another
// season, and Back out.
private fun showUnderWayWalk(): List<Step> = buildList {
    addAll(taps(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_CENTER, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_CENTER))
    addAll(taps(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_CENTER, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN))
    addAll(taps(KEYCODE_BACK, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_UP, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_CENTER))
    addAll(taps(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_UP, KEYCODE_DPAD_CENTER, KEYCODE_DPAD_DOWN))
    addAll(taps(KEYCODE_BACK, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN))
    add(Step.Hold(KEYCODE_DPAD_RIGHT, 5))
    addAll(taps(KEYCODE_DPAD_LEFT, KEYCODE_DPAD_UP))
    add(Step.Hold(KEYCODE_DPAD_RIGHT, 3))
    addAll(taps(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_UP, KEYCODE_DPAD_LEFT, KEYCODE_DPAD_DOWN))
    add(HOLD_SELECT)
    addAll(taps(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_CENTER, KEYCODE_DPAD_CENTER, KEYCODE_BACK))
    add(HOLD_SELECT)
    addAll(times(4, KEYCODE_DPAD_DOWN))
    addAll(taps(KEYCODE_DPAD_UP, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_CENTER))
    addAll(taps(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_CENTER, KEYCODE_DPAD_DOWN, KEYCODE_BACK))
    addAll(taps(KEYCODE_DPAD_LEFT, KEYCODE_DPAD_LEFT, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_CENTER))
    addAll(taps(KEYCODE_DPAD_DOWN, KEYCODE_BACK, KEYCODE_BACK))
    addAll(taps(KEYCODE_BACK, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN))
    add(Step.Burst(listOf(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_DOWN)))
    addAll(taps(KEYCODE_BACK, KEYCODE_BACK))
}

// The choices to the seven seasons' tabs, along them to the last, which stops there, that season entered, the one
// before it entered from its tab, and Back out.
private fun manySeasonsWalk(): List<Step> = buildList {
    addAll(taps(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN))
    add(Step.Hold(KEYCODE_DPAD_RIGHT, 8))
    addAll(taps(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_UP, KEYCODE_DPAD_LEFT, KEYCODE_DPAD_DOWN, KEYCODE_BACK, KEYCODE_BACK))
}
