package dev.octave.tv.ui.theme

import android.content.ContentResolver
import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.annotation.RequiresApi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.concurrent.Executor

// Android TV's "High contrast text" switch. A public setting from API 36; before it, this secure setting, which
// stays readable by apps from API 31 because the platform marks it @Readable.
private const val HIGH_TEXT_CONTRAST = "high_text_contrast_enabled"

// The device's accessibility settings that choose the design's variants, kept current while watched.
// Reduced motion is the system's animator duration scale at 0, as "Remove animations" sets it: the same setting
// Compose scales its own animations by.
internal class DeviceSettings(context: Context) {
    private val resolver: ContentResolver = context.contentResolver
    private val accessibility: AccessibilityManager? = context.getSystemService(AccessibilityManager::class.java)
    private val main = Handler(Looper.getMainLooper())

    var reducedMotion by mutableStateOf(readReducedMotion())
        private set
    var higherContrast by mutableStateOf(readHigherContrast())
        private set

    // A screen reader that takes over the remote, as TalkBack does: other accessibility services leave it to the app.
    var screenReader by mutableStateOf(readScreenReader())
        private set

    // Starts following the settings, reading them afresh; the function handed back stops it.
    fun watch(): () -> Unit {
        val stopMotion = observe(Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE)) {
            reducedMotion = readReducedMotion()
        }
        val stopContrast = watchContrast()
        val stopReader = watchScreenReader()
        reducedMotion = readReducedMotion()
        higherContrast = readHigherContrast()
        screenReader = readScreenReader()
        return {
            stopMotion()
            stopContrast()
            stopReader()
        }
    }

    private fun watchScreenReader(): () -> Unit {
        val listener = AccessibilityManager.TouchExplorationStateChangeListener { screenReader = it }
        accessibility?.addTouchExplorationStateChangeListener(listener)
        return { accessibility?.removeTouchExplorationStateChangeListener(listener) }
    }

    private fun readScreenReader(): Boolean = accessibility?.isTouchExplorationEnabled == true

    private fun watchContrast(): () -> Unit {
        val manager = accessibility
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA && manager != null) {
            return HighContrastText.watch(manager, { main.post(it) }) { higherContrast = it }
        }
        return observe(Settings.Secure.getUriFor(HIGH_TEXT_CONTRAST)) { higherContrast = readHigherContrast() }
    }

    private fun observe(uri: Uri, onChange: () -> Unit): () -> Unit {
        val observer = object : ContentObserver(main) {
            override fun onChange(selfChange: Boolean) = onChange()
        }
        resolver.registerContentObserver(uri, false, observer)
        return { resolver.unregisterContentObserver(observer) }
    }

    private fun readReducedMotion(): Boolean =
        Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f

    private fun readHigherContrast(): Boolean {
        val manager = accessibility
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA && manager != null) {
            return manager.isHighContrastTextEnabled
        }
        // A device that refuses the read is taken to have the switch off, never to stop the app.
        return try {
            Settings.Secure.getInt(resolver, HIGH_TEXT_CONTRAST, 0) == 1
        } catch (refused: SecurityException) {
            false
        }
    }
}

@RequiresApi(Build.VERSION_CODES.BAKLAVA)
private object HighContrastText {
    fun watch(manager: AccessibilityManager, main: Executor, onChange: (Boolean) -> Unit): () -> Unit {
        val listener = AccessibilityManager.HighContrastTextStateChangeListener(onChange)
        manager.addHighContrastTextStateChangeListener(main, listener)
        return { manager.removeHighContrastTextStateChangeListener(listener) }
    }
}
