package dev.octave.tv.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import dev.octave.tv.grid.Icon
import dev.octave.tv.sharedWords
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

// The boards' measures: a raised panel in the top-right corner of the safe area, over the film.
private val WIDTH = 784.tvDp
private val TOP = 64.tvDp
private val CORNER = 32.tvDp
private val PADDING_X = Tokens.sysSpaceM.tvDp
private val PADDING_Y = 20.tvDp
private val ICON_SIZE = 32.tvDp
private val ICON_GAP = Tokens.sysSpaceS.tvDp
private val LINE_GAP = Tokens.sysSpaceXs.tvDp

// A short notice over the film, top right: an icon and one or two lines. It takes no focus and asks for no press, shows
// with the bar shown or hidden, and is announced once, politely, when it appears. Whoever composes it decides how long
// it stays.
@Composable
internal fun BoxScope.Notice(icon: Int, heading: String, body: String) {
    Box(
        Modifier
            .align(Alignment.TopEnd)
            .padding(top = TOP, end = Tokens.sysSpaceInsetX.tvDp)
            .widthIn(max = WIDTH)
            .background(OctaveColors.surfaceRaised, RoundedCornerShape(CORNER))
            .padding(horizontal = PADDING_X, vertical = PADDING_Y),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(ICON_GAP)) {
            Icon(icon, ICON_SIZE, OctaveColors.textDisplay)
            Column(
                Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                verticalArrangement = Arrangement.spacedBy(LINE_GAP),
            ) {
                OctaveText(
                    heading,
                    OctaveType.body.copy(fontWeight = FontWeight.SemiBold),
                    color = OctaveColors.textPrimary,
                )
                OctaveText(body, OctaveType.meta, color = OctaveColors.textSecondary)
            }
        }
    }
}

// The server warns that the conversion behind the film may stop.
@Composable
internal fun BoxScope.EndsSoonNotice(address: String?) {
    val knownAddress = address?.takeIf { it.isNotBlank() }
    Notice(
        SharedR.drawable.ic_clock,
        sharedWords(SharedR.string.player_ends_soon_title),
        sharedWords(
            SharedR.string.player_ends_soon_body,
            "address" to knownAddress.orEmpty(),
            "addressKnown" to if (knownAddress == null) "other" else "yes",
        ),
    )
}
