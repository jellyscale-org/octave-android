package dev.octave.tv

import android.content.Context
import android.content.Intent
import dev.octave.session.ParsedAddress
import dev.octave.session.ServerAddress
import dev.octave.session.SignIns
import dev.octave.tv.accounts.TvProfiles
import dev.octave.tv.library.Plays
import dev.octave.tv.library.buildLibrary
import dev.octave.tv.signin.FakeTvSignIn
import dev.octave.tv.signin.ThisComputerOnly
import dev.octave.tv.signin.keepsAServer
import dev.octave.tv.signin.serverOpening
import okhttp3.Dns

// Opened with this extra, a debug build signs in first: "fake" against the stand-in sign-in, "server" against a
// development server on this computer, whose titles then play their own films from it (README, Signing in), and
// "sample" onto one account with no server behind it, so a screen that needs an account can be walked by hand and by
// the focus gate. Without it, no sign-in, and the sample's titles.
internal const val SIGN_IN_EXTRA = "dev.octave.tv.signin"
private const val FAKE = "fake"
private const val SERVER = "server"
private const val SAMPLE = "sample"

// The stand-in sign-ins' accounts and their profiles, which last while the app runs.
private var fakeSignIns: SignIns? = null
private var sampleSignIns: SignIns? = null
private val sampleProfiles = SampleProfiles()

// A server this computer has nothing on: a sign-out asked of it fails at once, leaving the account signed in.
private const val SAMPLE_ADDRESS = "http://127.0.0.1:1/"
private const val SAMPLE_SIGNED_IN_ON = 1_796_288_400_000L

internal suspend fun buildOpening(context: Context, intent: Intent?): Opening =
    when (intent?.getStringExtra(SIGN_IN_EXTRA)) {
        SERVER -> serverOpening(context, ::ThisComputerOnly) { Plays.FromServer(it) }
        FAKE -> {
            // Held only while the app runs, and for the whole run: the stand-in's approvals add accounts, which Who's
            // watching? lists and a rebuilt screen still holds.
            val signIns = fakeSignIns ?: SignIns().also { fakeSignIns = it }
            Opening(
                buildLibrary(context, intent),
                FakeTvSignIn(signIns),
                signIns,
                profiles = TvProfiles(signIns, sampleProfiles),
                keepsServer = keepsAServer(context),
            )
        }
        SAMPLE -> {
            // One sign-in, held while the app runs, that no server answers: Who's watching? lists its sample profiles,
            // and Settings' sign-outs fail as an offline TV's do.
            val signIns = sampleSignIns ?: SignIns().also { held ->
                val address = (ServerAddress.parse(SAMPLE_ADDRESS) as ParsedAddress.NeedsWarning).address
                held.add(address, "sample-credential", Dns.SYSTEM, SAMPLE_SIGNED_IN_ON)
                sampleSignIns = held
            }
            Opening(
                buildLibrary(context, intent),
                FakeTvSignIn(signIns),
                signIns,
                Account(signIns),
                TvProfiles(signIns, sampleProfiles),
                keepsServer = true,
            )
        }
        else -> Opening(buildLibrary(context, intent), signIn = null)
    }
