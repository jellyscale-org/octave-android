package dev.octave.tv.settings

import android.content.Context
import dev.octave.session.SignIns
import dev.octave.session.SignedInServer
import dev.octave.tv.Opening
import kotlinx.coroutines.flow.first
import java.security.MessageDigest

// A sign-in's fingerprint: its address and the moment it was approved, hashed, so the kept choice names no server and
// a sign-in made again later is a different one.
internal fun fingerprintOf(signedIn: SignedInServer): String {
    val words = "${signedIn.server.url}\n${signedIn.signedInOnMillis}"
    return MessageDigest.getInstance("SHA-256").digest(words.toByteArray()).joinToString("") { "%02x".format(it) }
}

// Octave opens with the choices this TV keeps, read once before its first screen, so the grids open in the order left;
// and straight to the sign-in chosen in Settings, Shared screen, while this TV still holds it, otherwise as it was
// built to, on Choose an account.
internal suspend fun openingWithKeptChoices(context: Context, opening: Opening): Opening {
    val kept = KeptSettings.of(context).choices.first()
    val straight = straightSignIn(kept, opening.signIns) ?: return opening.copy(kept = kept)
    opening.signIns?.choose(straight)
    return opening.copy(kept = kept, goStraight = true)
}

private fun straightSignIn(kept: KeptChoices, signIns: SignIns?): SignedInServer? {
    val chosen = kept.straightTo ?: return null
    return signIns?.signedIn?.value.orEmpty().firstOrNull { fingerprintOf(it) == chosen }
}
