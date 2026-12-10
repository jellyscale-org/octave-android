package dev.octave.tv

import android.content.Context
import android.content.Intent
import dev.octave.tv.library.Plays
import dev.octave.tv.library.buildLibrary
import dev.octave.tv.signin.FakeTvSignIn
import dev.octave.tv.signin.ThisComputerOnly
import dev.octave.tv.signin.serverOpening

// Opened with this extra, a debug build signs in first: "fake" against the stand-in sign-in, "server" against a
// development server on this computer, whose titles then play their own films from it (README, Signing in). Without
// it, no sign-in, and the sample's titles.
internal const val SIGN_IN_EXTRA = "dev.octave.tv.signin"
private const val FAKE = "fake"
private const val SERVER = "server"

internal suspend fun buildOpening(context: Context, intent: Intent?): Opening =
    when (intent?.getStringExtra(SIGN_IN_EXTRA)) {
        SERVER -> serverOpening(context, ::ThisComputerOnly) { Plays.FromServer(it) }
        FAKE -> Opening(buildLibrary(context, intent), FakeTvSignIn())
        else -> Opening(buildLibrary(context, intent), signIn = null)
    }
