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
import dev.octave.tv.grid.Icon
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.TightText
import dev.octave.tv.ui.theme.tvDp
import dev.octave.tv.ui.theme.withHue
import dev.octave.design.R as SharedR

// A sign-in's disc: the `user` icon on a hue taken from the address and the day it was signed in, never red or rose.
// A row's disc is 56 with a 32 icon; the account menu's header draws it 64 with a 40 icon.
private val DISC_TONE = Color(0xFF2E6B2E)
private const val ROW_DISC = 56
private const val ROW_ICON = 32

@Composable
internal fun AccountDisc(address: String, signedInOnMillis: Long, disc: Int = ROW_DISC, icon: Int = ROW_ICON) {
    Box(
        Modifier
            .size(disc.tvDp)
            .background(DISC_TONE.withHue(accountHue(address, signedInOnMillis)), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(SharedR.drawable.ic_user, icon.tvDp, OctaveColors.textPrimary)
    }
}

// A profile's disc: its name's initial on a hue taken from its id. Its name stands beside it, so it is not read out.
private const val INITIAL_SHARE = 0.46f

@Composable
internal fun ProfileDisc(name: String, id: String, disc: Int) {
    val initial = String(Character.toChars(name.codePointAt(0))).uppercase()
    // Sized by the disc, not by the device's text size, which would push it out of the disc.
    val size = with(LocalDensity.current) { (disc.tvDp * INITIAL_SHARE).toSp() }
    Box(
        Modifier.size(disc.tvDp).background(DISC_TONE.withHue(discHue(id)), CircleShape).clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) {
        TightText(initial, OctaveType.label.copy(fontSize = size, lineHeight = 1.em))
    }
}
