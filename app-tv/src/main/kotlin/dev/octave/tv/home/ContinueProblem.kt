package dev.octave.tv.home

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import dev.octave.tv.grid.Icon
import dev.octave.tv.sharedWords
import dev.octave.tv.signin.ButtonLook
import dev.octave.tv.signin.SignInButton
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

private val ALERT = 28.tvDp

// Asks for Continue watching again; once the answer comes, `focusWaits` says whether Try again still has focus.
internal typealias RetryContinue = (focusWaits: () -> Boolean) -> Unit

// Continue watching didn't load: where its row would be, under the lead, the alert and what didn't load, announced as
// a status, then Try again on the control tone. Down from the lead reaches Try again, and Down from it the first row.
// Try again keeps focus while it asks; brought, the row takes its place and focus its first card.
@Composable
internal fun ContinueProblem(home: HomeState, onRetry: RetryContinue, modifier: Modifier) {
    var focused by remember { mutableStateOf(false) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Tokens.sysSpaceM.tvDp)) {
        Row(
            Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            horizontalArrangement = Arrangement.spacedBy(Tokens.sysSpaceXs.tvDp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(SharedR.drawable.ic_alert, ALERT, OctaveColors.textPrimary)
            OctaveText(sharedWords(SharedR.string.error_load_continue), OctaveType.meta, color = OctaveColors.textPrimary)
        }
        SignInButton(
            sharedWords(SharedR.string.action_try_again),
            home.tryAgain,
            ButtonLook.Secondary,
            Modifier
                // Right stops at Try again's end, as it does at the lead's buttons'.
                .focusProperties { right = FocusRequester.Cancel }
                .onFocusChanged {
                    focused = it.isFocused
                    if (!it.isFocused) return@onFocusChanged
                    home.onTryAgain = true
                    home.showRow(ON_LEAD)
                    // Try again draws its own ring, so no row keeps one while the page glides to it.
                    home.releaseRing()
                }
                .onPreviewKeyEvent {
                    val down = it.nativeKeyEvent.keyCode == AndroidKeyEvent.KEYCODE_DPAD_DOWN
                    if (!down || home.rows.isEmpty()) return@onPreviewKeyEvent false
                    if (it.type == KeyEventType.KeyDown) home.focusFirstRow()
                    true
                },
            roomForLift = false,
        ) { onRetry { focused } }
    }
}
