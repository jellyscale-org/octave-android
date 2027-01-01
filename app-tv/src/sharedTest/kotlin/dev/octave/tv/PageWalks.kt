package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP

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

// From Home's opening on Resume: Details opens the lead's show page, part-way through an episode, quickly too, and
// Back returns to Details; then Continue watching's first card plays and pauses, and Back twice returns to it; then a
// film and a show of numbered episodes from Recently added. It ends where it began, on Resume.
internal fun homePages(): List<Step> = buildList {
    // From Resume, Right twice skips Start over to reach Details.
    addAll(taps(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_CENTER))
    addAll(resumingShowWalk())
    add(Step.Burst(listOf(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_DOWN)))
    add(Step.Burst(listOf(KEYCODE_BACK, KEYCODE_DPAD_LEFT)))
    add(Step.Tap(KEYCODE_DPAD_RIGHT))
    add(Step.Burst(listOf(KEYCODE_DPAD_CENTER, KEYCODE_BACK)))
    add(Step.Tap(KEYCODE_DPAD_DOWN))
    addAll(taps(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_CENTER, KEYCODE_BACK, KEYCODE_BACK))
    addAll(taps(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_CENTER))
    addAll(filmWalk(hasVersions = false, hasAbout = false))
    add(Step.Hold(KEYCODE_DPAD_RIGHT, 8))
    add(Step.Tap(KEYCODE_DPAD_CENTER))
    addAll(numberedShowWalk())
    add(Step.Hold(KEYCODE_DPAD_LEFT, 8))
    addAll(taps(KEYCODE_DPAD_UP, KEYCODE_DPAD_UP))
}

// From a film's page on Play: the player and back; More's versions, where the film has two or more, and its picture
// limits, each with one chosen; Left from Play to the rail and Right back; Down to the cast and details
// where the page has any, which Down again doesn't leave, Left to the rail and back, Select there, and Up to Play; the
// description where it is cut; quick pairs; and Back to the card. Where nothing waits below, Down stays on Play, so
// Select, which would play, is left out.
private fun filmWalk(hasVersions: Boolean, hasAbout: Boolean): List<Step> = buildList {
    addAll(playerWalk())
    addAll(moreWalk(hasVersions))
    addAll(taps(KEYCODE_DPAD_LEFT, KEYCODE_DPAD_RIGHT))
    addAll(taps(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_LEFT, KEYCODE_DPAD_RIGHT))
    if (hasAbout) add(Step.Tap(KEYCODE_DPAD_CENTER))
    add(Step.Tap(KEYCODE_DPAD_UP))
    if (hasAbout) addAll(descriptionWalk())
    add(Step.Burst(listOf(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_UP)))
    add(Step.Burst(listOf(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN)))
    add(Step.Burst(listOf(KEYCODE_DPAD_UP, KEYCODE_DPAD_UP)))
    add(Step.Tap(KEYCODE_BACK))
}

// From Play, and back to it: Up to the description's More, opened with Select and closed with Less, opened again and
// closed with Back; then opened and left open, Down to Play and Up to Less, and closed; and Left to the rail and back.
private fun descriptionWalk(): List<Step> = buildList {
    addAll(taps(KEYCODE_DPAD_UP, KEYCODE_DPAD_UP, KEYCODE_DPAD_CENTER, KEYCODE_DPAD_CENTER))
    addAll(taps(KEYCODE_DPAD_CENTER, KEYCODE_BACK, KEYCODE_DPAD_CENTER, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_UP))
    addAll(taps(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_LEFT, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_DOWN))
}

// From Play: More, then, where there are versions, its rows both ways, the versions along and the second chosen, the
// menu again on it, and Back to the rows; the picture limits to their last and Back, 720p chosen, then Best for this TV
// chosen; and Left to Play.
private fun moreWalk(hasVersions: Boolean): List<Step> = buildList {
    val toLimit = if (hasVersions) taps(KEYCODE_DPAD_DOWN) else emptyList()
    addAll(taps(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_CENTER))
    if (hasVersions) {
        addAll(taps(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_UP, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_CENTER))
        addAll(taps(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_UP, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_CENTER))
        addAll(taps(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_CENTER, KEYCODE_BACK))
    }
    addAll(toLimit)
    add(Step.Tap(KEYCODE_DPAD_CENTER))
    add(Step.Hold(KEYCODE_DPAD_DOWN, 8))
    addAll(taps(KEYCODE_BACK, KEYCODE_DPAD_CENTER, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_CENTER))
    add(Step.Tap(KEYCODE_DPAD_CENTER))
    addAll(toLimit)
    addAll(taps(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_UP, KEYCODE_DPAD_UP, KEYCODE_DPAD_CENTER, KEYCODE_DPAD_LEFT))
}

// From Play: the film plays, Select pauses it on the timeline and Down goes to the band's Play, along the buttons to
// both ends, How it plays with its picture limit menu and Technical details, each closed again, the timeline and back down, Subtitles and
// audio through both lists, the sound changed while the subtitles are the player's own pick, a subtitle chosen, the
// sound changed again, closed with Back, then Back hides the band and Back again returns to Play. Paused, the band
// never hides by itself and the short test film never reaches its end, so nothing but the keys moves focus.
private fun playerWalk(): List<Step> = buildList {
    addAll(taps(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_CENTER, KEYCODE_DPAD_DOWN))
    addAll(times(2, KEYCODE_DPAD_LEFT))
    addAll(taps(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_CENTER))
    addAll(times(3, KEYCODE_DPAD_RIGHT))
    add(Step.Tap(KEYCODE_DPAD_CENTER))
    addAll(pictureLimitWalk())
    addAll(taps(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_CENTER, KEYCODE_DPAD_DOWN, KEYCODE_BACK, KEYCODE_BACK))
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

// From How it plays, on its Picture limit row: the directions that go nowhere, the menu opened, both its ends reached
// and left with Back, 720p chosen and the menu opened on it again, then Best for this TV chosen. It ends on the row.
private fun pictureLimitWalk(): List<Step> = buildList {
    addAll(taps(KEYCODE_DPAD_LEFT, KEYCODE_DPAD_UP, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_CENTER))
    addAll(taps(KEYCODE_DPAD_UP, KEYCODE_DPAD_LEFT, KEYCODE_DPAD_RIGHT))
    add(Step.Hold(KEYCODE_DPAD_DOWN, 8))
    addAll(taps(KEYCODE_BACK, KEYCODE_DPAD_CENTER, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_CENTER))
    addAll(taps(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_UP, KEYCODE_DPAD_UP, KEYCODE_DPAD_CENTER))
}

// From Subtitles and audio's button: French sound chosen and the overlay opened again on the subtitles in use, then
// English chosen and opened again. It ends with the overlay open.
private fun soundSwitchWalk(): List<Step> = buildList {
    addAll(taps(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_CENTER, KEYCODE_DPAD_CENTER))
    addAll(taps(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_UP, KEYCODE_DPAD_CENTER, KEYCODE_DPAD_CENTER))
}

// From a show's page whose episodes are known by number, two seasons of six: More beside Play, its second version
// chosen, and Left to Play; the tabs, each opening its season as it takes focus, and a season entered; the tiles to their end, which stops there; Down from a tab returning to the
// tile last focused; Down from a tile, where nothing more is said, and Up to its tab; Left and Down together into the
// other season; and Back out.
private fun numberedShowWalk(): List<Step> = buildList {
    addAll(taps(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_CENTER, KEYCODE_DPAD_CENTER, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_CENTER))
    add(Step.Tap(KEYCODE_DPAD_LEFT))
    addAll(taps(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_RIGHT))
    addAll(taps(KEYCODE_DPAD_UP, KEYCODE_DPAD_LEFT, KEYCODE_DPAD_DOWN))
    add(Step.Hold(KEYCODE_DPAD_RIGHT, 8))
    addAll(taps(KEYCODE_DPAD_LEFT, KEYCODE_DPAD_UP, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN))
    add(Step.Tap(KEYCODE_DPAD_UP))
    add(Step.Burst(listOf(KEYCODE_DPAD_LEFT, KEYCODE_DPAD_DOWN)))
    add(Step.Tap(KEYCODE_BACK))
}

// From Films' first card: Nine Winters North, the third row's fourth card, its page, and back to the first card.
internal fun filmFromFilms(): List<Step> = buildList {
    addAll(times(3, KEYCODE_DPAD_DOWN))
    addAll(times(2, KEYCODE_DPAD_RIGHT))
    add(Step.Tap(KEYCODE_DPAD_CENTER))
    addAll(filmWalk(hasVersions = true, hasAbout = true))
    addAll(times(2, KEYCODE_DPAD_LEFT))
    addAll(times(3, KEYCODE_DPAD_UP))
}

// From Shows' first card: Saltmarsh Radio, three seasons of named episodes, then Orrery Lane, whose seven seasons'
// tabs all fit on its page, each page and back to the first card.
internal fun showsFromShows(): List<Step> = buildList {
    addAll(times(3, KEYCODE_DPAD_DOWN))
    add(Step.Tap(KEYCODE_DPAD_RIGHT))
    add(Step.Tap(KEYCODE_DPAD_CENTER))
    addAll(resumingShowWalk())
    add(Step.Tap(KEYCODE_DPAD_LEFT))
    addAll(times(3, KEYCODE_DPAD_UP))
    addAll(times(2, KEYCODE_DPAD_DOWN))
    add(Step.Tap(KEYCODE_DPAD_RIGHT))
    add(Step.Tap(KEYCODE_DPAD_CENTER))
    addAll(manySeasonsWalk())
    add(Step.Tap(KEYCODE_DPAD_LEFT))
    addAll(times(2, KEYCODE_DPAD_UP))
}

// From Resume, opened on the resumed episode's season, the second of three: More, holding the picture limit alone,
// opened and closed, and Left to Resume; Down to that season's tab and Down again to the resumed episode, then Up to
// the tab; along the tabs to the last, which stops there; its tiles to their end; the season of stills entered with
// Select, at the resumed episode, and its cards to their end; the cast and details, and Up to the card last focused,
// its tab and Resume; the description; Down to the open season's tab and its card last focused, Left along the cards
// and Up; Left and Down, and Right twice, together; Left to the rail and back; and Back out.
private fun resumingShowWalk(): List<Step> = buildList {
    addAll(taps(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_CENTER, KEYCODE_BACK, KEYCODE_DPAD_LEFT))
    addAll(taps(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_UP))
    addAll(taps(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_DOWN))
    addAll(taps(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_UP, KEYCODE_DPAD_LEFT, KEYCODE_DPAD_CENTER))
    add(Step.Hold(KEYCODE_DPAD_RIGHT, 8))
    addAll(taps(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_UP, KEYCODE_DPAD_UP, KEYCODE_DPAD_UP))
    addAll(descriptionWalk())
    add(Step.Tap(KEYCODE_DPAD_DOWN))
    addAll(taps(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_LEFT, KEYCODE_DPAD_LEFT, KEYCODE_DPAD_UP))
    add(Step.Burst(listOf(KEYCODE_DPAD_LEFT, KEYCODE_DPAD_DOWN)))
    add(Step.Burst(listOf(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_RIGHT)))
    addAll(taps(KEYCODE_DPAD_LEFT, KEYCODE_DPAD_LEFT, KEYCODE_DPAD_LEFT, KEYCODE_DPAD_RIGHT, KEYCODE_BACK))
}

// The seven seasons' tabs, along them to the last, which stops there, that season entered, the one before it entered
// from its tab, and Back out.
private fun manySeasonsWalk(): List<Step> = buildList {
    add(Step.Tap(KEYCODE_DPAD_DOWN))
    add(Step.Hold(KEYCODE_DPAD_RIGHT, 8))
    addAll(taps(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_UP, KEYCODE_DPAD_LEFT, KEYCODE_DPAD_DOWN, KEYCODE_BACK))
}
