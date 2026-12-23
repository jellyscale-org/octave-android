package dev.octave.tv.accounts

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.em
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.TightText
import dev.octave.tv.ui.theme.titleHue
import dev.octave.tv.ui.theme.tvDp
import dev.octave.tv.ui.theme.withHue

private val DISC_TONE = Color(0xFF2E6B2E)

// A disc's hues, kept out of red and rose.
private const val LEAST_HUE = 60
private const val HUE_SPAN = 210

// A profile's disc: its name's initial on a hue taken from its id. Its name stands beside it, so it is not read out.
private const val INITIAL_SHARE = 0.46f

@Composable
internal fun ProfileDisc(name: String, id: String, disc: Int, initialShare: Float = INITIAL_SHARE) {
    val initial = String(Character.toChars(name.codePointAt(0))).uppercase()
    // Sized by the disc, not by the device's text size, which would push it out of the disc.
    val size = with(LocalDensity.current) { (disc.tvDp * initialShare).toSp() }
    Box(
        Modifier.size(disc.tvDp).background(DISC_TONE.withHue(discHue(id)), CircleShape).clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) {
        TightText(initial, OctaveType.label.copy(fontSize = size, lineHeight = 1.em))
    }
}

// A disc's hue, always the same for the same words.
internal fun discHue(words: String): Int = LEAST_HUE + titleHue(words) % HUE_SPAN
