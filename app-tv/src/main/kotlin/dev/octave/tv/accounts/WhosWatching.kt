package dev.octave.tv.accounts

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import dev.octave.session.SignedInServer
import dev.octave.tv.LocalKeyGate
import dev.octave.tv.R
import dev.octave.tv.rememberOpenGate
import dev.octave.tv.settings.fingerprintOf
import dev.octave.tv.settings.rememberNextInView
import dev.octave.tv.signin.Refusal
import dev.octave.tv.ui.theme.BUTTON_LIFT
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.focusLift
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.tvDp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import dev.octave.design.OctaveTokensTvDark as Tokens

// The room under the rows, in canvas pixels, holds why a choice failed, so nothing moves then.
private const val UNDER_ROWS = 88
private const val ADD_PADDING_X = 44

// A wait this long says so, and is long enough for rows still to come not to hold up the first focus.
private const val LASTING_MILLIS = 1_000L

// Who's watching?: every profile of every account on this TV, a row to an account, with Add a profile last in the last
// row, whose screen takes this one's place while it is open, and Add an account under them. The profile in use has
// focus as it opens, else the one used last on this TV (`lastProfile`, by its fingerprint), else the first. A profile's
// Select opens it, then `onOpened`. `onRest` hears the profile whose disc has focus, or null for anything else. The
// rail is hidden: this is a first screen. With `givesWay`, an only profile opens by itself, unless something was
// pressed first; its disc is never drawn meanwhile.
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun WhosWatching(
    profiles: TvProfiles,
    accounts: List<SignedInServer>,
    lastProfile: String?,
    onOpened: () -> Unit,
    onAdd: () -> Unit,
    onRest: (AccountProfile?) -> Unit = {},
    givesWay: Boolean = false,
) {
    val state = remember(profiles) { WhosWatchingFocus() }
    var adding by remember(profiles) { mutableStateOf<AddingProfile?>(null) }
    // Add a profile's screen goes with its account.
    val naming = (adding as? AddingProfile.Name)?.profile?.takeIf { it.account in accounts }
    // Read again after Add a profile, which may have added one without hearing so.
    LaunchedEffect(profiles, naming == null) { if (naming == null) profiles.refreshAll() }
    // Read as a flow, so that moving focus doesn't recompose the screen. A remembered profile is heard of again once its
    // server has said which one is in use.
    LaunchedEffect(state) { snapshotFlow { state.focused?.let(profiles::withFingerprint) }.collect { onRest(it) } }
    val choose = rememberChoose(profiles, onOpened) { chosen ->
        if (adding == null) return@rememberChoose
        // One just added shows among the others, with why it didn't open.
        adding = null
        state.returnTo(chosen.fingerprint)
    }
    val only = profiles.onlyProfile().takeIf { givesWay && profiles.problem == null && profiles.signedOutOf.isEmpty() }
    val gate = LocalKeyGate.current
    // Decided once, as the answer comes: a press made while the profile opens no longer keeps this screen.
    val givingWay = remember(only?.fingerprint) { only != null && !gate.pressed }
    LaunchedEffect(givingWay) { if (givingWay && only != null) choose(only) }
    // Giving way, the screen goes on as it was before the answer.
    val knownOf = { account: SignedInServer ->
        if (givingWay) AccountProfiles.Loading else profiles.profilesOf(account)
    }
    val waited = rememberLasting(true)
    val loading = accounts.any { knownOf(it) == AccountProfiles.Loading }
    // Add a profile comes last, once every row has come.
    val addsIn = if (loading) null else accounts.lastOrNull { knownOf(it) is AccountProfiles.Ready }
    val rows = accounts.associate { fingerprintOf(it) to focusKeys(it, knownOf(it), addsHere = it == addsIn) }
    val preferred = listOfNotNull(profiles.inUse?.fingerprint, lastProfile)
    val settled = !loading || rows.values.any { it.isNotEmpty() }
    // With nothing to choose yet, focus waits for it, however long that takes; Back works meanwhile.
    val waiting = !settled || loading && !waited
    val aim = remember(rows, waiting, naming) { state.aim(rows, preferred, waiting) }
    if (naming == null) TakeFocus(state, rows, aim, waiting, waited, choosing = { profiles.opening != null })
    // Nothing of the screen is drawn before the disc that takes focus is, so that they arrive together.
    val slow = rememberSlow(settled)
    val shown = state.placed || aim != null || slow
    // Read once for the whole screen, however many rows are still loading as it shows.
    val spoken = remember(shown) { accounts.firstOrNull { knownOf(it) == AccountProfiles.Loading } }
    val labels = if (accounts.size > 1) accountLabels(LocalContext.current, accounts, profiles::accountName) else emptyMap()

    fun name(account: SignedInServer) {
        gate.close()
        state.returnTo(ADD_PROFILE_KEY)
        adding = AddingProfile.Name(NewProfile(profiles, account))
    }

    fun addProfile() {
        // A press made with no remote can come while a profile opens.
        if (profiles.opening != null) return
        if (accounts.size == 1) return name(accounts.single())
        gate.close()
        adding = AddingProfile.WhichAccount
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(OctaveColors.ground)
            .focusProperties { onExit = { cancelFocusChange() } }
            .focusGroup(),
    ) {
        if (naming != null) {
            AddProfile(naming, onAdded = choose) {
                gate.close()
                adding = null
            }
            return@Box
        }
        CompositionLocalProvider(
            LocalBringIntoViewSpec provides rememberNextInView(),
            LocalAwaited provides aim.takeUnless { state.placed },
        ) {
            Column(
                Modifier.fillMaxSize().alpha(if (shown) 1f else 0f).verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (accounts.isEmpty()) Heading(profiles.signedOutOf, several = false)
                AccountRows(profiles, labels, accounts, knownOf, spoken, state, choose, addsIn, ::addProfile)
                Problem(profiles.problem)
                AddAnAccount(state, enabled = settled, onAdd)
                Spacer(Modifier.height(Tokens.sysSpaceInsetY.tvDp))
            }
        }
        if (adding == AddingProfile.WhichAccount && labels.isNotEmpty()) {
            WhichAccountMenu(
                state.addProfileBounds,
                labels,
                isOpen = { adding == AddingProfile.WhichAccount },
                onChoose = ::name,
                onClose = {
                    adding = null
                    state.requester(ADD_PROFILE_KEY).requestFocus()
                },
            )
        }
    }
}

// What can take focus in an account's row: its profiles' discs, with Add a profile after them where it `addsHere`, or Try
// again where they didn't come.
private fun focusKeys(account: SignedInServer, profiles: AccountProfiles, addsHere: Boolean): List<String> = when (profiles) {
    AccountProfiles.Loading -> emptyList()
    is AccountProfiles.Failed -> listOf(fingerprintOf(account))
    is AccountProfiles.Ready ->
        profiles.profiles.map { fingerprintOf(account, it.id) } + listOfNotNull(ADD_PROFILE_KEY.takeIf { addsHere })
}

// Puts focus where the rows drawn now want it, then lets the presses that waited go on to it. With nothing to focus
// after a second, the gate opens all the same, so Back works. A profile being opened keeps it closed.
@Composable
private fun TakeFocus(
    state: WhosWatchingFocus,
    rows: FocusRows,
    aim: String?,
    waiting: Boolean,
    waited: Boolean,
    choosing: () -> Boolean,
) {
    val openGate = rememberOpenGate()
    SideEffect { state.drawn(rows) }
    LaunchedEffect(rows, waiting) {
        if (aim != null) state.requester(aim).requestFocus()
        withFrameNanos {}
        if (state.placed && !choosing()) openGate()
    }
    LaunchedEffect(waited) {
        if (waited && !choosing()) openGate()
    }
}

// Presses do nothing while a profile opens. One that didn't leaves focus on its disc, and presses work again, unless
// another is opening by then: a choice made with no remote can come at any time. `onCouldnt` hears which didn't.
@Composable
private fun rememberChoose(
    profiles: TvProfiles,
    onOpened: () -> Unit,
    onCouldnt: (AccountProfile) -> Unit,
): (AccountProfile) -> Unit {
    val scope = rememberCoroutineScope()
    val gate = LocalKeyGate.current
    val openGate = rememberOpenGate()
    return { chosen ->
        gate.closeAndDrop()
        scope.launch {
            if (profiles.open(chosen)) {
                onOpened()
                return@launch
            }
            onCouldnt(chosen)
            // The rows may have changed with the answer: focus is put right by the frame after.
            withFrameNanos {}
            withFrameNanos {}
            if (profiles.opening == null) openGate()
        }
    }
}

// Whether `now` has held for a second without a break.
@Composable
internal fun rememberLasting(now: Boolean): Boolean {
    var lasting by remember(now) { mutableStateOf(false) }
    LaunchedEffect(now) {
        if (!now) return@LaunchedEffect
        delay(LASTING_MILLIS)
        lasting = true
    }
    return lasting
}

// Why the profile chosen didn't open, under the rows, brought into view as it comes.
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Problem(problem: OpenProblem?) {
    val requester = remember { BringIntoViewRequester() }
    LaunchedEffect(problem) {
        if (problem != null) requester.bringIntoView()
    }
    Box(
        Modifier
            .heightIn(min = UNDER_ROWS.tvDp)
            .padding(horizontal = Tokens.sysSpaceInsetX.tvDp)
            .bringIntoViewRequester(requester),
        contentAlignment = Alignment.Center,
    ) {
        if (problem != null) Refusal(problemWords(problem))
    }
}

@Composable
private fun problemWords(problem: OpenProblem): String = when (problem) {
    is OpenProblem.Couldnt -> couldntWords(problem.name, problem.still)
    is OpenProblem.Removed -> removedWords(problem.name)
}

@Composable
private fun couldntWords(name: String, still: String?): String {
    if (still == null) return stringResource(R.string.who_couldnt_open, name)
    return stringResource(R.string.who_couldnt_switch, name, still)
}

@Composable
private fun removedWords(name: String?): String {
    if (name == null) return stringResource(R.string.who_that_profile_removed)
    return stringResource(R.string.who_profile_removed, name)
}

// A quiet text button, never a disc: it adds a sign-in, not a profile.
@Composable
private fun AddAnAccount(state: WhosWatchingFocus, enabled: Boolean, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val ringed = focused || LocalAwaited.current == ADD_KEY
    Box(
        Modifier
            .heightIn(min = Tokens.sysSizeControl.tvDp)
            .focusRequester(state.requester(ADD_KEY))
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) state.focused(ADD_KEY)
            }
            .clickable(
                interactionSource = null,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .focusLift(ringed, BUTTON_LIFT)
            .focusRing(ringed, OctaveColors.focusRing, corner = (Tokens.sysSizeControl / 2).tvDp)
            .padding(horizontal = ADD_PADDING_X.tvDp),
        contentAlignment = Alignment.Center,
    ) {
        OctaveText(
            stringResource(R.string.account_add),
            OctaveType.label,
            color = addColor(enabled, ringed),
        )
    }
}

@Composable
private fun addColor(enabled: Boolean, ringed: Boolean): Color = when {
    !enabled -> OctaveColors.textDisabled
    ringed -> OctaveColors.textPrimary
    else -> OctaveColors.textSecondary
}
