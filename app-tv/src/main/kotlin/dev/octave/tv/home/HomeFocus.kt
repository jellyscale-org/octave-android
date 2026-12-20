package dev.octave.tv.home

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged

// Whether Home, built anew while it is shown, takes focus: only where the Home it replaces held it. An answer that
// comes while the viewer is on the rail, in Settings or in the account menu leaves focus where it is.
internal class HomeFocus {
    private var onScreen = false
    private var held = false
    private var built: HomeState? = null
    private var handsOn: Boolean? = null

    // Called as Home is composed, before the Home it replaces is gone, so `held` is still that Home's.
    fun built(home: HomeState?) {
        if (home === built) return
        handsOn = if (built != null && onScreen) held else null
        built = home
    }

    // Whether this Home takes focus because it replaced one shown; none where it is shown afresh. Asked once.
    fun handsOn(): Boolean? = handsOn.also { handsOn = null }

    @Composable
    fun Shown(content: @Composable () -> Unit) {
        DisposableEffect(Unit) {
            onScreen = true
            onDispose {
                onScreen = false
                held = false
            }
        }
        Box(Modifier.onFocusChanged { held = it.hasFocus }) { content() }
    }
}
