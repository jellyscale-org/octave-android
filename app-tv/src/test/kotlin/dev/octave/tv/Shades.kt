package dev.octave.tv

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.KeyEvent
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import dev.octave.tv.title.stage.EpisodesScrimStrength
import dev.octave.tv.title.stage.SAFE_STRENGTH
import dev.octave.tv.title.stage.ScrimStrength
import dev.octave.tv.title.stage.TabsScrimStrength
import dev.octave.tv.title.stage.TitleScrimStrength

// Frames watched after a press: past `duration.dwell` and an ease after it, so a shade that rose to read the picture
// again would be seen to.
internal const val SHADE_FRAMES = 40

// How strong the shade over a title page's picture is: behind the title, behind the words under it, behind
// a show's season tabs where they reach past the words, and behind a show's episode row.
internal data class Shades(val title: Float?, val words: Float?, val tabs: Float? = null, val episodes: Float? = null)

internal val STRONGEST = Shades(SAFE_STRENGTH, SAFE_STRENGTH)

// What an ease's arithmetic may lose of a strength.
internal const val ROUNDING = 0.0001f

internal fun AndroidComposeTestRule<*, MainActivity>.shades(): Shades =
    Shades(read(TitleScrimStrength), read(ScrimStrength), read(TabsScrimStrength), read(EpisodesScrimStrength))

private fun AndroidComposeTestRule<*, MainActivity>.read(strength: SemanticsPropertyKey<Float>): Float? =
    onAllNodes(SemanticsMatcher.keyIsDefined(strength), useUnmergedTree = true)
        .fetchSemanticsNodes()
        .singleOrNull()
        ?.config
        ?.getOrNull(strength)

// Waits for the picture to be read and the shade to ease to its strength.
internal fun AndroidComposeTestRule<*, MainActivity>.settledShades(): Shades {
    waitUntil(timeoutMillis = 10_000) {
        mainClock.advanceTimeBy(100)
        (shades().words ?: SAFE_STRENGTH) < SAFE_STRENGTH
    }
    mainClock.advanceTimeBy(1_000)
    draw()
    return shades()
}

// The shades in each frame after a press, with the clock stopped. Each frame is drawn, as on a TV: stepping the clock
// alone draws nothing here, and the shade eases on from what was drawn.
internal fun AndroidComposeTestRule<*, MainActivity>.shadesAfter(key: Int, frames: Int = SHADE_FRAMES): List<Shades> {
    waitForIdle()
    mainClock.autoAdvance = false
    runOnUiThread {
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
    }
    return List(frames) {
        mainClock.advanceTimeByFrame()
        draw()
        shades()
    }
}

// Draws the window as it stands, to a canvas nobody looks at.
private fun AndroidComposeTestRule<*, MainActivity>.draw() {
    waitForIdle()
    runOnUiThread { activity.window.decorView.draw(Canvas(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888))) }
}
