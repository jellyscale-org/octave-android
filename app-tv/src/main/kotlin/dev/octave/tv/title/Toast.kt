package dev.octave.tv.title

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveCorners
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.cornerShape
import dev.octave.tv.ui.theme.isLargeText
import dev.octave.tv.ui.theme.tvDp
import kotlinx.coroutines.delay
import dev.octave.tv.CONTENT_START
import dev.octave.design.OctaveTokensTvDark as Tokens

private val TOAST_PADDING_X = 24.tvDp
private val TOAST_PADDING_Y = 14.tvDp

// A short line saying what just changed, such as "Marked as watched.", for `duration.linger`.
internal class PageToast {
    @get:StringRes
    var words: Int? by mutableStateOf(null)
        private set

    // Counts the lines shown, so a second one shows for its own while.
    var shown by mutableIntStateOf(0)
        private set

    fun show(@StringRes said: Int) {
        words = said
        shown++
    }

    fun hide() {
        words = null
    }
}

// At the foot of the safe area, at the left; at large text, where the page's one column scrolls its controls to the
// foot, at the right, clear of them; while the page is moved up to a row of cards along the foot (`aboveRow`), at the
// top right, over the picture. A screen reader reads it as it shows. It takes no focus.
@Composable
internal fun ToastLayer(toast: PageToast, aboveRow: Boolean = false) {
    LaunchedEffect(toast.shown) {
        delay(Tokens.sysMotionDurationLinger.toLong())
        toast.hide()
    }
    val words = toast.words ?: return
    Box(
        Modifier
            .fillMaxSize()
            .padding(
                start = CONTENT_START.tvDp,
                end = Tokens.sysSpaceInsetX.tvDp,
                top = Tokens.sysSpaceInsetY.tvDp,
                bottom = Tokens.sysSpaceInsetY.tvDp,
            ),
        contentAlignment = toastPlace(aboveRow, isLargeText()),
    ) {
        OctaveText(
            stringResource(words),
            OctaveType.label,
            Modifier
                .semantics { liveRegion = LiveRegionMode.Polite }
                .background(OctaveColors.sheetFill, cornerShape(OctaveCorners.small))
                .padding(horizontal = TOAST_PADDING_X, vertical = TOAST_PADDING_Y),
        )
    }
}

private fun toastPlace(aboveRow: Boolean, largeText: Boolean): Alignment {
    if (aboveRow) return Alignment.TopEnd
    if (largeText) return Alignment.BottomEnd
    return Alignment.BottomStart
}
