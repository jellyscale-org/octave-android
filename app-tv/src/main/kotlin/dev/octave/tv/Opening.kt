package dev.octave.tv

import android.net.ConnectivityManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.octave.contract.Action
import dev.octave.session.SignIns
import dev.octave.session.TvSignIn
import dev.octave.tv.accounts.Entering
import dev.octave.tv.accounts.GoingStraight
import dev.octave.tv.accounts.ServerProfileCalls
import dev.octave.tv.accounts.SignOuts
import dev.octave.tv.accounts.StillSignedIn
import dev.octave.tv.accounts.TvProfiles
import dev.octave.tv.accounts.Wanted
import dev.octave.tv.accounts.WhosWatching
import dev.octave.tv.library.EarlyHome
import dev.octave.tv.library.Library
import dev.octave.tv.library.LibraryLists
import dev.octave.tv.library.Loaded
import dev.octave.tv.pictures.LocalPictureSource
import dev.octave.tv.settings.KeptChoices
import dev.octave.tv.settings.KeptSettings
import dev.octave.tv.signin.BackBehindGate
import dev.octave.tv.signin.SignInScreen
import dev.octave.tv.signin.shownAddress
import dev.octave.tv.title.MessagePage
import dev.octave.tv.title.TitlePageState
import dev.octave.tv.ui.theme.OctaveColors

// What Octave opens on: where its titles come from, the sign-in that comes first where the build has one, the sign-ins
// it holds, the account Settings signs out, the accounts' profiles, whether a server's address is kept, the choices
// this TV keeps, whether it opens straight to a profile, and whether that profile was taken as remembered, so that its
// server is still to be asked.
internal data class Opening(
    val library: Library,
    val signIn: TvSignIn?,
    val signIns: SignIns? = null,
    val account: Account? = null,
    val profiles: TvProfiles? = null,
    val keepsServer: Boolean = false,
    val kept: KeptChoices = KeptChoices(),
    val goStraight: Boolean = false,
    val asksAgain: Boolean = false,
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

// Choosing: Who's watching?. App: the library of the profile in use. Entering: opening a profile without asking.
// Starting: the first start's address step, with no server kept. Adding: the code screen from Add an account.
// Changing: the address step from Use another address, with every account signed out.
private enum class Stage { Choosing, App, Entering, Starting, Adding, Changing }

// Where the build signs in, Octave starts on Who's watching?: every profile of every account this TV holds; on the
// first start instead, with no server kept, on the address step; and straight on Home where Settings chose a profile
// to open. Choosing a profile opens Home for its library and history; Add an account opens sign-in. Once the server
// ends an account's sign-in, or no longer has the profile in use, Who's watching? comes back.
@Composable
internal fun Octave(opening: Opening) {
    if (opening.signIn == null) {
        AppShell(opening.library, signInEnded = null, kept = opening.kept)
        return
    }
    if (opening.signIns == null || opening.profiles == null) {
        SignInThenApp(opening, opening.signIn)
        return
    }
    SignedInOctave(opening, opening.signIn, opening.signIns, opening.profiles)
}

// A sign-in that holds no accounts here: once it succeeds, the library.
@Composable
private fun SignInThenApp(opening: Opening, signIn: TvSignIn) {
    var stage by rememberSaveable { mutableStateOf(firstStage(opening, holdsNone = true)) }
    val gate = LocalKeyGate.current
    val none = remember { SignIns() }
    val noProfiles = remember { TvProfiles(none, ServerProfileCalls) }

    fun moveTo(next: Stage) {
        stage = next
        gate.close()
    }
    when (stage) {
        Stage.App, Stage.Entering -> AppShell(opening.library, signInEnded = { moveTo(Stage.Choosing) }, kept = opening.kept)
        Stage.Choosing -> {
            BackBehindGate(gate) { false }
            WhosWatching(noProfiles, emptyList(), null, onOpened = {}, onAdd = { moveTo(Stage.Adding) })
        }
        Stage.Starting -> SignInScreen(signIn, signedIn = { moveTo(Stage.App) })
        Stage.Adding, Stage.Changing -> SignInScreen(
            signIn,
            signedIn = { moveTo(Stage.App) },
            again = true,
            onBack = { moveTo(Stage.Choosing) },
        )
    }
}

@Composable
private fun SignedInOctave(opening: Opening, signIn: TvSignIn, signIns: SignIns, profiles: TvProfiles) {
    // The sign-ins held now, so the first screen is chosen from them and not from an empty list.
    val held by signIns.signedIn.collectAsStateWithLifecycle()
    val accounts = profiles.stillHeld(held)
    val context = LocalContext.current
    val network = remember(context) { context.getSystemService(ConnectivityManager::class.java) }
    val signOuts = remember(profiles) { SignOuts(signIns, profiles) { network.activeNetwork == null } }
    val scope = rememberCoroutineScope()
    val early = remember(profiles) { EarlyHome(opening.library, profiles, scope, context.assets) }
    val store = remember(context) { KeptSettings.of(context) }
    val kept by store.choices.collectAsStateWithLifecycle(opening.kept)
    val gate = LocalKeyGate.current
    var stage by rememberSaveable { mutableStateOf(firstStage(opening, accounts.isEmpty())) }
    // Counts the choices made on Who's watching?: each opens a shell of its own, on Home, with nothing of the last.
    var opened by rememberSaveable { mutableIntStateOf(0) }
    // As Octave opens, and only then, Who's watching? gives way to an only profile.
    var mayGiveWay by remember { mutableStateOf(!opening.goStraight) }
    if (opening.asksAgain) LaunchedEffect(profiles) { profiles.refreshAll() }
    val inUse = profiles.inUse?.takeIf { signOuts.underWay || it.account in accounts }
    val entering = profiles.entering
    val shown = when {
        stage != Stage.App -> stage
        entering != null -> Stage.Entering
        inUse == null -> Stage.Choosing
        else -> Stage.App
    }

    // Presses wait for the next screen's opening focus.
    HoldPressesAsItChanges(shown, gate)
    ForgetsWhatSessionForgot(profiles, accounts, signOuts)
    KeepsWhatGoingStraightFound(store, kept, profiles)
    LaunchedEffect(inUse?.fingerprint) {
        inUse?.let { store.rememberLastProfile(it.fingerprint) }
    }
    // Again after each choice: one made before the account's name came ended Who's watching?'s own reading of it.
    LaunchedEffect(inUse?.account, opened) { profiles.learnName() }

    // An account's only profile opens at once; with more, the viewer chooses.
    suspend fun signedIn() {
        signIns.active.value?.let { profiles.openWithoutAsking(Entering(it, Wanted.OnlyOne)) }
        profiles.enter()
        stage = Stage.App
    }

    // Leaves the profile in use, whose account stays signed in.
    fun addAccount() {
        profiles.leave()
        stage = Stage.Adding
    }

    // With no account left, sign-in follows, unless its server had ended it: Who's watching? says that.
    suspend fun signOut(): StillSignedIn? {
        signOuts.signOut()?.let { return it }
        val noneLeft = profiles.stillHeld(signIns.signedIn.value).isEmpty()
        if (noneLeft && profiles.signedOutOf.isEmpty()) stage = Stage.Adding
        return null
    }

    suspend fun useAnotherAddress(): StillSignedIn? {
        signOuts.signOutOfAll()?.let { return it }
        stage = Stage.Changing
        return null
    }

    val whosWatching: @Composable (Boolean) -> Unit = { givesWay ->
        DisposableEffect(early) { onDispose { early.leave() } }
        WhosWatching(
            profiles,
            accounts,
            kept.lastProfile,
            onOpened = {
                mayGiveWay = false
                opened++
                stage = Stage.App
            },
            onAdd = ::addAccount,
            onRest = early::rest,
            givesWay = givesWay,
        )
    }
    when (shown) {
        Stage.Choosing -> {
            BackBehindGate(gate) { false }
            whosWatching(mayGiveWay)
        }
        Stage.Entering -> if (entering != null) {
            GoingStraight(profiles, entering)
        }
        Stage.App -> if (inUse != null) {
            StaysTheProfileInUse(profiles)
            key(opened, inUse.fingerprint) {
                val library = remember { early.take(inUse) }
                AppShell(
                    library,
                    signInEnded = { profiles.signedOut(inUse.account, notice = true) },
                    opening.account?.let { AccountChoices(it, profiles, ::signOut, ::useAnotherAddress) { whosWatching(false) } },
                    shownAddress(inUse.account.server),
                    kept,
                    profileKey = inUse.fingerprint,
                )
            }
        }
        Stage.Starting -> SignInScreen(signIn, ::signedIn)
        Stage.Adding -> SignInScreen(signIn, ::signedIn, again = true, onBack = { stage = Stage.Choosing })
        Stage.Changing ->
            SignInScreen(signIn, ::signedIn, again = true, atAddress = true, onBack = { stage = Stage.Choosing })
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
    val answers = listOf(lists.home, lists.continuing, lists.films.titles, lists.shows.titles, pageProblem)
    return answers.any { it is Loaded.Problem && it.action == Action.SIGN_IN }
}
