package dev.octave.tv.accounts

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import dev.octave.tv.grid.Icon
import dev.octave.tv.ui.theme.OctaveColors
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
