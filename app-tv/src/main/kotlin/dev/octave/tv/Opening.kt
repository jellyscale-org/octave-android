package dev.octave.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.octave.contract.Action
import dev.octave.session.SignIns
import dev.octave.session.TvSignIn
import dev.octave.tv.accounts.ChooseAccount
import dev.octave.tv.library.Library
import dev.octave.tv.library.LibraryLists
import dev.octave.tv.library.Loaded
import dev.octave.tv.pictures.LocalPictureSource
import dev.octave.tv.settings.KeptChoices
import dev.octave.tv.signin.SignInScreen
import dev.octave.tv.signin.shownAddress
import dev.octave.tv.title.MessagePage
import dev.octave.tv.title.TitlePageState
import dev.octave.tv.ui.theme.OctaveColors

// What Octave opens on: where its titles come from, the sign-in that comes first where the build has one, the sign-ins
// it holds, the account Settings signs out, whether a server's address is kept, the choices this TV keeps, and whether
// it opens straight to the account in use, as Settings' Shared screen can choose.
internal data class Opening(
    val library: Library,
    val signIn: TvSignIn?,
    val signIns: SignIns? = null,
    val account: Account? = null,
    val keepsServer: Boolean = false,
    val kept: KeptChoices = KeptChoices(),
    val goStraight: Boolean = false,
)

// Octave on what it `opened` on before, or once `open` has said. Until then only the ground shows: no screen, while a
// sign-in may yet be found held.
@Composable
internal fun Octave(opened: Opening?, open: suspend () -> Opening) {
    var opening by remember { mutableStateOf(opened) }
    LaunchedEffect(Unit) {
        if (opening == null) opening = open()
    }
    val shown = opening
    if (shown == null) {
        Box(Modifier.fillMaxSize().background(OctaveColors.ground))
        return
    }
    val assets = LocalContext.current.assets
    val pictures = remember(shown.library) { shown.library.pictures(assets) }
    CompositionLocalProvider(LocalPictureSource provides pictures) {
        Octave(shown)
    }
}

// Choosing: Choose this TV's account. App: the library and history of the account in use. Starting: the first start's
// address step, with no server kept. Adding: the code screen from Add an account. Changing: Use another server, still
// signed in until the new sign-in succeeds.
private enum class Stage { Choosing, App, Starting, Adding, Changing }

// Where the build signs in, Octave starts on Choose an account: every sign-in this TV holds, the first focused and Add
// an account last; on the first start instead, with no server kept, on the address step; and straight on Home where
// Settings chose to go straight to the account, already in use. Choosing an account opens Home for its library and
// history; Add an account opens sign-in. Once the server ends the account's sign-in, Choose an account comes back with
// whatever the TV still holds, and Settings' Sign out comes back to none.
@Composable
internal fun Octave(opening: Opening) {
    val signIn = opening.signIn
    val signIns = opening.signIns
    if (signIn == null) {
        AppShell(opening.library, signInEnded = null, kept = opening.kept)
        return
    }
    // The account in use, whose server the screens' empty states name.
    val inUse = signIns?.active?.collectAsStateWithLifecycle()?.value
    val server = inUse?.let { shownAddress(it.server) }
    // The sign-ins held now, so the first screen is chosen from them and not from an empty list.
    val held = signIns?.signedIn?.let { it.collectAsStateWithLifecycle() }?.value.orEmpty()
    var stage by rememberSaveable { mutableStateOf(firstStage(opening, held.isEmpty())) }
    val gate = LocalKeyGate.current

    // Presses wait for the next screen's opening focus.
    fun moveTo(next: Stage) {
        stage = next
        gate.close()
    }

    // The sign-in succeeded, and the account it added is the one in use.
    fun opened() = moveTo(Stage.App)

    // The screen changes once the server has ended the account; a server that can't be reached leaves it signed in,
    // and the account menu says so.
    fun signOut() {
        opening.account?.end { moveTo(Stage.Choosing) }
    }

    // Use another server opens the address step once the server has ended the account in use; a server that can't be
    // reached leaves it signed in, and the question says so rather than taking the viewer to the address step.
    fun useAnotherServer() {
        opening.account?.end { moveTo(Stage.Changing) }
    }

    val choices = opening.account?.let { AccountChoices(it, ::signOut, ::useAnotherServer) }
    when (stage) {
        Stage.Choosing -> ChooseAccount(
            accounts = held,
            onChoose = { account ->
                signIns?.choose(account)
                moveTo(Stage.App)
            },
            onAdd = { moveTo(Stage.Adding) },
        )
        Stage.App -> AppShell(opening.library, signInEnded = { moveTo(Stage.Choosing) }, choices, server, opening.kept)
        Stage.Starting -> SignInScreen(signIn, signedIn = ::opened)
        Stage.Adding -> SignInScreen(signIn, signedIn = ::opened, again = true, onBack = { moveTo(Stage.Choosing) })
        Stage.Changing ->
            SignInScreen(signIn, signedIn = ::opened, again = true, atAddress = true, onBack = { moveTo(Stage.Choosing) })
    }
}

private fun firstStage(opening: Opening, holdsNone: Boolean): Stage {
    if (opening.goStraight) return Stage.App
    if (holdsNone && !opening.keepsServer) return Stage.Starting
    return Stage.Choosing
}

// Answers whether the server has said the TV must sign in again, for a list or the page shown.
internal fun hasSignInEnded(lists: LibraryLists, page: TitlePageState?): Boolean {
    val pageProblem = (page as? MessagePage)?.problem
    val answers = listOf(lists.home, lists.continuing, lists.films, lists.shows, pageProblem)
    return answers.any { it is Loaded.Problem && it.action == Action.SIGN_IN }
}
