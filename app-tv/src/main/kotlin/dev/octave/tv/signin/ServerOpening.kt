package dev.octave.tv.signin

import android.content.Context
import android.os.Build
import dev.octave.catalog.Catalog
import dev.octave.contract.LanguagePreferences
import dev.octave.session.Answered
import dev.octave.session.ApprovalSignIn
import dev.octave.session.SignIns
import dev.octave.session.SignedInServer
import dev.octave.session.TvSignIn
import dev.octave.tv.Account
import dev.octave.tv.Opening
import dev.octave.tv.PlaybackRuntime
import dev.octave.tv.accounts.ServerProfileCalls
import dev.octave.tv.accounts.TvProfiles
import dev.octave.tv.library.CatalogLibrary
import dev.octave.tv.library.KeptPictures
import dev.octave.tv.library.Plays
import dev.octave.tv.library.ServerPictures
import dev.octave.tv.library.SignedInCall
import dev.octave.tv.library.accountCall
import dev.octave.tv.pictures.PictureSource
import dev.octave.tv.player.ServerPlaying
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private val opening = Mutex()
private var held: SignIns? = null
private var keptPictures: KeptPictures? = null

// The sign-ins this TV holds, kept in the Session library's protected store, so a sign-in outlasts a restart. Opened
// once for the app's life: the disk and the Keystore are read off the main thread.
internal suspend fun heldSignIns(context: Context): SignIns = opening.withLock {
    held ?: SignIns.open(context.applicationContext).also { held = it }
}

// The pictures kept on disk, once for the app's life, so that a folder is never written through two caches.
private suspend fun heldKeptPictures(context: Context, signIns: SignIns): KeptPictures = opening.withLock {
    keptPictures ?: KeptPictures(signIns, withContext(Dispatchers.IO) { context.cacheDir.resolve("pictures") })
        .also { keptPictures = it }
}

// Whether this TV keeps a server's address, so Who's watching? comes before the address step.
internal suspend fun keepsAServer(context: Context): Boolean = RememberedServer.of(context).read() != null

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
    val address = { signIns.active.value?.let { shownAddress(it.server) } }
    val kept = heldKeptPictures(context, signIns)
    val device = {
        PlaybackRuntime.failed.stated(signIns.active.value?.server?.url, ServerPlaying.device(context))
    }
    val languages: suspend () -> LanguagePreferences? = {
        (signIns.active.value?.languagePreferences() as? Answered.Ok)?.value
    }
    val library = CatalogLibrary(
        Catalog(SignedInCall(signIns)),
        plays(signIns),
        address,
        accounts = { account -> accountLibrary(account, ServerPictures(signIns, kept, account)) },
        posters = ServerPictures(signIns, kept),
        device = device,
        languages = languages,
    )
    val signIn = guard(ApprovalSignIn(Build.MODEL, signIns))
    val profiles = TvProfiles(signIns, ServerProfileCalls)
    return Opening(library, signIn, signIns, Account(signIns), profiles, keepsServer = keepsAServer(context))
}

// One account's titles, asked with its own sign-in.
private fun accountLibrary(account: SignedInServer, pictures: PictureSource) =
    CatalogLibrary(Catalog(accountCall(account)), address = { shownAddress(account.server) }, posters = pictures)
