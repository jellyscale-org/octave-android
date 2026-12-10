package dev.octave.tv.signin

import android.content.Context
import android.os.Build
import dev.octave.catalog.Catalog
import dev.octave.session.ApprovalSignIn
import dev.octave.session.SignIns
import dev.octave.session.TvSignIn
import dev.octave.tv.Account
import dev.octave.tv.Opening
import dev.octave.tv.endAllButLatest
import dev.octave.tv.library.CatalogLibrary
import dev.octave.tv.library.Plays
import dev.octave.tv.library.ServerPictures
import dev.octave.tv.library.SignedInCall
import dev.octave.tv.settings.PlaybackSettings
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private val opening = Mutex()
private var held: SignIns? = null

// The sign-ins this TV holds, kept in the Session library's protected store, so a sign-in outlasts a restart. Opened
// once for the app's life: the disk and the Keystore are read off the main thread.
internal suspend fun heldSignIns(context: Context): SignIns = opening.withLock {
    held ?: openSignIns { SignIns.open(context.applicationContext) }.also { held = it }
}

// The kept sign-ins as Octave starts. A TV holds one person, so any sign-in a newer one replaced before Octave last
// stopped ends now.
internal suspend fun openSignIns(kept: suspend () -> SignIns): SignIns = kept().also { it.endAllButLatest() }

// Sign-in by approval to the viewer's own server, then that server's titles, every request through Session's one
// signed-in client, and their posters, through Session's client for that server that holds no credential. `guard`
// narrows the servers a build may sign in to, and `plays` says what Play plays: by default the title's own film from
// the server the TV signed in to, which every build but debug opens with. Home opens at once on a sign-in already
// held.
internal suspend fun serverOpening(
    context: Context,
    guard: (TvSignIn) -> TvSignIn = { it },
    plays: (SignIns) -> Plays = { Plays.FromServer(it) },
): Opening {
    val signIns = heldSignIns(context)
    val library = CatalogLibrary(Catalog(SignedInCall(signIns)), plays(signIns), ServerPictures(signIns))
    val signIn = guard(ApprovalSignIn(Build.MODEL, signIns))
    val account = Account(signIns) { PlaybackSettings.of(context).forgetPersonChoices() }
    return Opening(library, signIn, signedIn = signIns.signedIn.value.isNotEmpty(), account = account)
}
