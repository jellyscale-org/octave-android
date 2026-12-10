package dev.octave.tv

import android.content.Context
import android.content.Intent
import dev.octave.tv.signin.serverOpening

// Every build but debug signs in by approval to the viewer's own server, then shows that server's titles (README,
// Signing in). It reads nothing from the intent: no build but debug has another way to open.
@Suppress("UNUSED_PARAMETER")
internal suspend fun buildOpening(context: Context, intent: Intent?): Opening = serverOpening(context)
