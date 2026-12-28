package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP

// The focus gate's scripted tour, which every run walks whole after the sign-in.

// Every run first opens a show's page, plays a Continue watching card, and opens a film's page and a show's from
// Home, then visits each row to its end, the whole menu, every screen, a page from each grid and the risky key
// pairs, then goes at random.
internal fun tour(): List<Step> = buildList {
    addAll(homePages())
    HomeOracle.ROW_SIZES.forEach { size ->
        add(Step.Hold(KEYCODE_DPAD_RIGHT, size + 1))
        add(Step.Tap(KEYCODE_DPAD_LEFT))
        add(Step.Tap(KEYCODE_DPAD_DOWN))
    }
    // Back to the menu with the page where it is, and Right back to the card.
    addAll(taps(KEYCODE_DPAD_UP, KEYCODE_DPAD_DOWN, KEYCODE_BACK, KEYCODE_DPAD_RIGHT))
    // Left from the row's first card to the menu, along it past both ends and Search, the profile's row and Who's
    // watching?, and Settings. Settings' walk ends on the menu's Settings row: Select returns to Settings, Left
    // leaves it again, and Back there opens Home on Home's row.
    add(Step.Tap(KEYCODE_DPAD_LEFT))
    add(Step.Hold(KEYCODE_DPAD_UP, HomeOracle.RAIL_SIZE + 1))
    add(Step.Hold(KEYCODE_DPAD_DOWN, HomeOracle.RAIL_SIZE + 1))
    add(Step.Hold(KEYCODE_DPAD_UP, HomeOracle.RAIL_SIZE + 1))
    addAll(whosWatchingWalk())
    add(Step.Tap(KEYCODE_DPAD_LEFT))
    add(Step.Hold(KEYCODE_DPAD_DOWN, HomeOracle.RAIL_SIZE + 1))
    add(Step.Tap(KEYCODE_DPAD_CENTER))
    addAll(settingsWalk())
    addAll(taps(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_LEFT, KEYCODE_BACK))
    // Films, then Shows, each walked through its letters to its short last row, then through its filters, Sort
    // and both sheets; then Home again, where the viewer left it. Select on a screen's row moves focus into it;
    // each walk ends on the menu.
    addAll(taps(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_CENTER))
    addAll(inTitleOrder())
    addAll(filmFromFilms())
    // Four films in Films' short last row; the chosen letter's first film is seven rows down, the fourth in its
    // row.
    addAll(gridWalk(along = 4, toFirst = 3, upToFirst = 7))
    addAll(controlsWalk())
    // Back on Films' row opens Home on its own row; down to Shows from there.
    addAll(taps(KEYCODE_BACK, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_CENTER))
    addAll(inTitleOrder())
    addAll(showsFromShows())
    // Down from Shows' chosen letter lands on the last show, at its short row's end; the letter chosen again, Q,
    // has its first show two rows down, the fifth in its row.
    addAll(gridWalk(along = 1, toFirst = 4, upToFirst = 2))
    addAll(controlsWalk())
    addAll(taps(KEYCODE_DPAD_UP, KEYCODE_DPAD_UP, KEYCODE_DPAD_CENTER, KEYCODE_DPAD_DOWN))
    addAll(homeAgain())
}

// The tour's end: Home again and its risky key pairs, where the random taps start from.
private fun homeAgain(): List<Step> = buildList {
    // Home chosen again while its rows are scrolled; Up from the lead does nothing.
    HomeOracle.ROW_SIZES.asReversed().forEach { size ->
        add(Step.Hold(KEYCODE_DPAD_RIGHT, size))
        add(Step.Tap(KEYCODE_DPAD_UP))
    }
    add(Step.Tap(KEYCODE_DPAD_DOWN))
    add(Step.Hold(KEYCODE_DPAD_RIGHT, HomeOracle.ROW_SIZES.first()))
    // Back to the menu, and Select on Home's row, the screen shown, returns into it.
    addAll(taps(KEYCODE_BACK, KEYCODE_DPAD_CENTER, KEYCODE_DPAD_DOWN))
    // Pairs with nothing between their keys. Each starts where its note says.
    add(Step.Burst(List(5) { KEYCODE_DPAD_DOWN }))
    add(Step.Burst(listOf(KEYCODE_BACK, KEYCODE_DPAD_RIGHT)))
    add(Step.Burst(listOf(KEYCODE_DPAD_DOWN, KEYCODE_BACK)))
    // From the menu: up to the lead, which plays and pauses, Back twice returns to it, then pairs on its buttons,
    // and Up from it going nowhere.
    add(Step.Burst(listOf(KEYCODE_DPAD_RIGHT, KEYCODE_BACK)))
    addAll(taps(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_UP, KEYCODE_DPAD_UP, KEYCODE_DPAD_CENTER, KEYCODE_DPAD_CENTER))
    addAll(taps(KEYCODE_BACK, KEYCODE_BACK))
    add(Step.Burst(listOf(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_LEFT)))
    add(Step.Burst(listOf(KEYCODE_BACK, KEYCODE_DPAD_RIGHT)))
    add(Step.Burst(List(4) { KEYCODE_DPAD_UP }))
    // From the menu: choosing Home, the screen shown, and moving on in it at once.
    add(Step.Tap(KEYCODE_DPAD_LEFT))
    add(Step.Burst(listOf(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_RIGHT)))
}

// What the short gate walks in a freshly opened Home before its second and third endings, so that they start where
// the tour ends: each grid left as the tour leaves it, on its first row's end with Newest added kept, and Home
// through the tour's own end. Unlike after the tour, this activity has opened no page, Settings or player.
internal fun walkEnd(): List<Step> = buildList {
    // From Home's Resume to the menu, down to Films and into it.
    addAll(taps(KEYCODE_DPAD_LEFT, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_CENTER))
    addAll(gridAsLeft())
    addAll(taps(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_CENTER))
    addAll(gridAsLeft())
    // Home again from the menu, down to its last row, where the tour's end begins.
    addAll(taps(KEYCODE_DPAD_UP, KEYCODE_DPAD_UP, KEYCODE_DPAD_CENTER, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN))
    addAll(homeAgain())
}

// From a grid's first card: title order, back to the menu, and the tour's last walk of the grid.
private fun gridAsLeft(): List<Step> = inTitleOrder() + Step.Tap(KEYCODE_BACK) + controlsWalk()

// From the grid's first card: along its first row into the letters, down them, Select to choose one, down to the
// short last row and along it into the letters, up them and Select again, then up to the first row, `toFirst`
// along to its first card, Left to the menu and Right back, and Back to the menu.
private fun gridWalk(along: Int, toFirst: Int, upToFirst: Int): List<Step> = buildList {
    add(Step.Hold(KEYCODE_DPAD_RIGHT, 5))
    addAll(List(7) { Step.Tap(KEYCODE_DPAD_DOWN) })
    add(Step.Tap(KEYCODE_DPAD_CENTER))
    addAll(List(8) { Step.Tap(KEYCODE_DPAD_DOWN) })
    addAll(List(along) { Step.Tap(KEYCODE_DPAD_RIGHT) })
    addAll(List(8) { Step.Tap(KEYCODE_DPAD_UP) })
    add(Step.Tap(KEYCODE_DPAD_CENTER))
    // `upToFirst` rows stand between the chosen letter's title and the first row: one more Up would leave the
    // grid for the sort line.
    addAll(List(upToFirst) { Step.Tap(KEYCODE_DPAD_UP) })
    addAll(List(toFirst) { Step.Tap(KEYCODE_DPAD_LEFT) })
    addAll(taps(KEYCODE_DPAD_LEFT, KEYCODE_DPAD_RIGHT, KEYCODE_BACK))
}

// From a grid's first card: up to the sort line and title order chosen, whatever order an earlier run left kept
// on the device, and down to the first card again, which the walks after it count from.
private fun inTitleOrder(): List<Step> = buildList {
    addAll(taps(KEYCODE_DPAD_UP, KEYCODE_DPAD_CENTER))
    add(Step.Hold(KEYCODE_DPAD_UP, 4))
    addAll(taps(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_DOWN))
}

// From the menu: right to the first card and up to the sort line, its sheet to Newest added, along the first row
// into the letters, down them and Left choosing one, and Back to the menu.
private fun controlsWalk(): List<Step> = buildList {
    addAll(taps(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_UP))
    // The sheet opens on the order in use: Newest added is two rows down.
    addAll(taps(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_CENTER))
    // Choosing leaves focus on Sort: down to the first card, along its row and on into the letters.
    add(Step.Tap(KEYCODE_DPAD_DOWN))
    addAll(List(4) { Step.Tap(KEYCODE_DPAD_RIGHT) })
    add(Step.Tap(KEYCODE_DPAD_RIGHT))
    addAll(taps(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_LEFT, KEYCODE_BACK))
}
