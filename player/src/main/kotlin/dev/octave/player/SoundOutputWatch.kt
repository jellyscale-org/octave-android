@file:OptIn(UnstableApi::class)

package dev.octave.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioCapabilitiesReceiver

/**
 * Calls [onChange] each time this device's sound output changes, as when a receiver is switched on or off or the TV's
 * sound settings change, until the result is closed. Main thread only: the broadcast arrives on the thread that
 * registers it.
 */
fun watchSoundOutput(context: Context, onChange: () -> Unit): AutoCloseable {
    val receiver = AudioCapabilitiesReceiver(context.applicationContext) { onChange() }
    receiver.register()
    return AutoCloseable { receiver.unregister() }
}
