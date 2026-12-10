package dev.octave.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import dev.octave.contract.Action
import dev.octave.session.TvSignIn
import dev.octave.tv.library.Library
import dev.octave.tv.library.LibraryLists
import dev.octave.tv.library.Loaded
import dev.octave.tv.pictures.LocalPictureSource
import dev.octave.tv.signin.SignInScreen
import dev.octave.tv.title.MessagePage
import dev.octave.tv.title.TitlePageState
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.tvDp
import dev.octave.tv.who.NobodyHere
import dev.octave.tv.who.NobodyNotice
import dev.octave.tv.who.PersonHere
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

// Choosing: Who's watching? with the person signed in. Nobody: Who's watching? with nobody signed in. Address: the
// first start, with no server kept. AddingPerson: the code screen from Add a person. SignedOut: the server ended the
// sign-in. ChangingServer: Use another server, still signed in until the new sign-in succeeds.
private enum class Stage { Choosing, Nobody, Address, AddingPerson, App, SignedOut, SigningInAgain, ChangingServer }

// What Octave opens on: where its titles come from, the sign-in that comes first where the build has one, whether
// a sign-in is held already, and the account Settings can sign out.
internal class Opening(
    val library: Library,
    val signIn: TvSignIn?,
    val signedIn: Boolean = false,
    val account: Account? = null,
)

// Octave on what it `opened` on before, or once `open` has said. Until then only the ground shows: no sign-in screen,
// while a sign-in may yet be found held.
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
        Octave(shown.library, shown.signIn, shown.signedIn, shown.account)
    }
}

// Where the build signs in, Octave starts on Who's watching?: with a sign-in held, on the person, whose Home opens once
// chosen; a sign-in just approved opens Home (screen 09, B1 and B11). With a server kept and nobody signed in, it
// starts on Who's watching? with nobody, whose Add a person opens the code screen (screen 09, N1 to N10); with none
// kept, on the address step. Once the server ends the TV's sign-in, the app gives way to the signed-out screen, and
// from there to sign-in again (the TV supplement, E6 and E7). Signing out in Settings forgets the sign-in and returns to
// Who's watching? with nobody (screen 08, B9; screen 09, N7); Use another server opens the address step and forgets
// nothing until a new sign-in succeeds (screen 08, B11).
@Composable
internal fun Octave(library: Library, signIn: TvSignIn?, signedIn: Boolean = false, account: Account? = null) {
    if (signIn == null) {
        AppShell(library, signInEnded = null)
        return
    }
    var stage by rememberSaveable { mutableStateOf(if (signedIn) Stage.Choosing else Stage.Nobody) }
    // A build that can't keep a sign-in says so after a restart (the TV's sign-in, SI5).
    var notice by rememberSaveable { mutableStateOf(NobodyNotice.Restarted.takeUnless { signIn.keepsSignIn }) }
    val gate = LocalKeyGate.current

    // Presses wait for the next screen's opening focus.
    fun moveTo(next: Stage) {
        stage = next
        gate.close()
    }

    // A TV holds one person: a new sign-in ends any it replaces.
    fun opened() {
        stage = Stage.App
        account?.endAllButLatest()
    }

    // The screen changes at once; the account's own work signs out, and outlives this screen.
    fun signOut() {
        val held = account ?: return
        held.signOut()
        notice = NobodyNotice.SignedOut
        moveTo(Stage.Nobody)
    }

    // The code screen shows no notice, and coming back from it shows none (N6).
    fun addPerson() {
        notice = null
        moveTo(Stage.AddingPerson)
    }

    val choices = account?.let { AccountChoices(it, ::signOut) { moveTo(Stage.ChangingServer) } }
    when (stage) {
        Stage.Choosing -> PersonHere(onChoose = { moveTo(Stage.App) })
        Stage.Nobody -> NobodyHere(notice, ::addPerson, onNoServer = { moveTo(Stage.Address) })
        Stage.Address -> SignInScreen(signIn, signedIn = ::opened)
        Stage.AddingPerson -> SignInScreen(signIn, signedIn = ::opened, again = true, onBack = { moveTo(Stage.Nobody) })
        Stage.SigningInAgain -> SignInScreen(signIn, signedIn = ::opened, again = true)
        Stage.App -> AppShell(library, signInEnded = { moveTo(Stage.SignedOut) }, choices)
        Stage.SignedOut -> SignedOutScreen(onSignIn = { moveTo(Stage.SigningInAgain) })
        Stage.ChangingServer ->
            SignInScreen(signIn, signedIn = ::opened, again = true, atAddress = true, onBack = { moveTo(Stage.App) })
    }
}

// Answers whether the server has said the TV must sign in again, for a list or the page shown.
internal fun hasSignInEnded(lists: LibraryLists, page: TitlePageState?): Boolean {
    val pageProblem = (page as? MessagePage)?.problem
    val answers = listOf(lists.home, lists.films, lists.shows, pageProblem)
    return answers.any { it is Loaded.Problem && it.action == Action.SIGN_IN }
}

// The reason's words as a screen, Sign in focused (E6). Back is the system's: it leaves Octave (E9).
// shortcut: a TV holds one person, so Back leaves Octave; Who's watching? comes first once a TV holds several (E8).
@Composable
private fun SignedOutScreen(onSignIn: () -> Unit) {
    val button = remember { FocusRequester() }
    val openGate = rememberOpenGate()
    LaunchedEffect(Unit) {
        button.requestFocus()
        withFrameNanos {}
        openGate()
    }
    val problem = Loaded.Problem(NOT_SIGNED_IN, Action.SIGN_IN)
    Box(
        Modifier
            .fillMaxSize()
            .background(OctaveColors.ground)
            .padding(horizontal = Tokens.sysSpaceInsetX.tvDp, vertical = Tokens.sysSpaceInsetY.tvDp),
    ) {
        Message(
            reasonHeading(problem),
            reasonBody(problem),
            MessageButton(SharedR.string.action_sign_in, button, onSignIn),
        )
    }
}

private const val NOT_SIGNED_IN = "not-signed-in"
