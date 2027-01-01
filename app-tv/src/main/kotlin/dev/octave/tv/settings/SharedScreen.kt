package dev.octave.tv.settings

import android.content.Context
import dev.octave.session.SignIns
import dev.octave.session.SignedInServer
import dev.octave.tv.Opening
import dev.octave.tv.accounts.Entering
import dev.octave.tv.accounts.Wanted
import kotlinx.coroutines.flow.first
import java.security.MessageDigest

// A sign-in's fingerprint: its address and the moment it was approved, hashed, so the kept choice names no server and
// a sign-in made again later is a different one.
internal fun fingerprintOf(signedIn: SignedInServer): String =
    hashOf("${signedIn.server.url}\n${signedIn.signedInOnMillis}")

// A profile's fingerprint: its sign-in's words and its id, hashed, so a kept choice names nobody.
internal fun fingerprintOf(signedIn: SignedInServer, profileId: String): String =
    hashOf("${signedIn.server.url}\n${signedIn.signedInOnMillis}\n$profileId")

private fun hashOf(words: String): String =
    MessageDigest.getInstance("SHA-256").digest(words.toByteArray()).joinToString("") { "%02x".format(it) }

// Octave opens with the choices this TV keeps, read once before its first screen, so the grids open in the order left.
// Where there is nobody to choose between, it opens on Home as the only profile; else straight to the profile chosen in
// Settings, Shared screen, while this TV still holds its sign-in; otherwise on Who's watching?. A choice kept before
// accounts had profiles names the sign-in only, and opens the profile it is on.
internal suspend fun openingWithKeptChoices(context: Context, opening: Opening): Opening {
    val kept = KeptSettings.of(context).choices.first()
    if (opening.profiles?.useOnlyRemembered() == true) {
        return opening.copy(kept = kept, goStraight = true, asksAgain = true)
    }
    val straight = straightSignIn(kept, opening.signIns) ?: return opening.copy(kept = kept)
    val wanted = kept.straightToProfile?.let { Wanted.Kept(it) } ?: Wanted.Current
    opening.profiles?.openWithoutAsking(Entering(straight, wanted))
    return opening.copy(kept = kept, goStraight = true)
}

private fun straightSignIn(kept: KeptChoices, signIns: SignIns?): SignedInServer? {
    val chosen = kept.straightTo ?: return null
    return signIns?.signedIn?.value.orEmpty().firstOrNull { fingerprintOf(it) == chosen }
}
