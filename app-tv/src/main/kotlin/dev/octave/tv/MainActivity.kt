package dev.octave.tv

import dev.octave.session.SignIns
import dev.octave.session.TvSignIn
import dev.octave.tv.signin.keepsAServer
import android.content.Context
import android.os.Bundle
import android.util.AttributeSet
import android.view.KeyEvent
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.viewModels
import androidx.core.view.WindowCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.focusGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.octave.tv.accounts.AccountMenuLayer
import dev.octave.tv.accounts.AccountMenuState
import dev.octave.tv.grid.Collection
import dev.octave.tv.grid.GridScreen
import dev.octave.tv.grid.GridState
import dev.octave.tv.grid.rememberGrid
import dev.octave.tv.grid.SortMenu
import dev.octave.tv.home.HomeFocus
import dev.octave.tv.home.HomeLoading
import dev.octave.tv.home.HomeScreen
import dev.octave.tv.home.HomeState
import dev.octave.tv.library.Library
import dev.octave.tv.library.LibraryLists
import dev.octave.tv.library.RefreshAfterPlaying
import dev.octave.tv.library.continueRetry
import dev.octave.tv.library.placeIn
import dev.octave.tv.library.homeRows
import dev.octave.tv.library.rememberHomeLead
import dev.octave.tv.library.Loaded
import dev.octave.tv.library.readyValue
import dev.octave.tv.player.KIND_EPISODE
import dev.octave.tv.player.PlayAsk
import dev.octave.tv.player.PlayRequest
import dev.octave.tv.player.PlayerControls
import dev.octave.tv.player.PlayerScreen
import dev.octave.tv.player.ServerPlaying
import dev.octave.tv.player.Unplayable
import dev.octave.tv.player.playRequestSaver
import dev.octave.tv.player.request
import dev.octave.tv.sample.SampleArt
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.settings.KeptChoices
import dev.octave.tv.settings.KeptSettings
import dev.octave.tv.settings.SettingsPage
import dev.octave.tv.settings.SettingsState
import dev.octave.tv.settings.openTvSoundSettings
import dev.octave.tv.settings.openingWithKeptChoices
import dev.octave.tv.settings.soundOutputChanges
import dev.octave.tv.search.SearchScreen
import dev.octave.tv.search.SearchState
import dev.octave.tv.title.LoadingPage
import dev.octave.tv.title.MessagePage
import dev.octave.tv.title.PageRail
import dev.octave.tv.title.TitleColored
import dev.octave.tv.title.TitleKind
import dev.octave.tv.title.titleKind
import dev.octave.tv.title.TitlePage
import dev.octave.tv.title.TitlePageState
import dev.octave.tv.title.TitleSubject
import dev.octave.tv.title.VersionChoice
import dev.octave.tv.title.loadedPage
import dev.octave.tv.title.openingPage
import dev.octave.tv.title.titlePageSaver
import dev.octave.tv.ui.theme.DeviceOctaveTheme
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.tvDp
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The system keyboard's height reaches the page as an inset, which the sign-in address step lifts clear of;
        // the window must not shrink under the keyboard instead.
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val keyGate = KeyGate()
        val kept: KeptOpening by viewModels()
        val content = ComposeView(this).apply {
            setContent {
                CompositionLocalProvider(LocalKeyGate provides keyGate) {
                    DeviceOctaveTheme { Octave(kept.opening) { open().also { kept.opening = it } } }
                }
            }
        }
        setContentView(KeyGateLayout(this).apply {
            gate = keyGate
            addView(content, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        })
    }

    // What the build opens on, unless the application names the library or the sign-in, as the tests' do; with the
    // choices this TV keeps, and straight to the account in use where Settings chose that.
    private suspend fun open(): Opening = openingWithKeptChoices(applicationContext, openAsBuilt())

    private suspend fun openAsBuilt(): Opening {
        val built = buildOpening(applicationContext, intent)
        val library = (application as? LibraryOwner)?.library ?: built.library
        val owner = application as? SignInOwner ?: return built.copy(library = library)
        return Opening(library, owner.signIn, owner.signIns, owner.account, keepsServer = keepsAServer(this))
    }
}

// What Octave opened on, kept while Android rebuilds the activity, so the rebuilt one opens at once: a press made as
// it is rebuilt then reaches its screen.
internal class KeptOpening : ViewModel() {
    var opening: Opening? = null
}

// The activity's content. Every key press passes the gate on its way in: presses wait while one screen replaces
// another (see KeyGate).
internal class KeyGateLayout @JvmOverloads constructor(context: Context, attributes: AttributeSet? = null) :
    FrameLayout(context, attributes) {
    var gate: KeyGate? = null

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (gate?.holds(event) == true) return true
        return super.dispatchKeyEvent(event)
    }
}

// An application that names the library, as the tests' does. Otherwise the build chooses (BuildOpening).
internal interface LibraryOwner {
    val library: Library
}

// An application that names the sign-in, as the tests' does. Otherwise the build chooses (BuildOpening).
internal interface SignInOwner {
    val signIn: TvSignIn

    // The sign-ins this application holds, for Choose an account; none when it holds nothing.
    val signIns: SignIns? get() = null

    // The account Settings can sign out; none where the tests' sign-in holds nothing to end.
    val account: Account? get() = null
}

// The app's screens. `signInEnded` is called once the server says the TV's sign-in has ended; null in a build that
// can't sign in. `account` gives Settings its Account group, where the build signs in, and `server` is the address of
// the account in use, which the screens' empty states name; null where the library is not a server's. `kept` is what
// this TV kept of the viewer's choices as Octave opened.
@Composable
internal fun AppShell(
    library: Library,
    signInEnded: (() -> Unit)?,
    account: AccountChoices? = null,
    server: String? = null,
    kept: KeptChoices = KeptChoices(),
) {
    var tab by rememberSaveable { mutableStateOf(Tab.Home) }
    // The tab chosen now, for a screen's focus to read when an answer lands late.
    val chosen = rememberUpdatedState(tab)
    val scope = rememberCoroutineScope()
    val lists = remember(library) { LibraryLists(library, scope) }
    // Home and each grid exist once their titles have come, and there are some; Home once its lead is chosen too, from
    // Continue watching or its newest titles' pages, so that its Play or Resume says and does what it will.
    val homeRows = lists.homeRows()
    val lead = homeRows?.let { rememberHomeLead(library, lists, it) }
    // Continue watching brought by its Try again builds Home anew, even with nothing in it, to open on the first row.
    val continueFailed = lists.continuing is Loaded.Problem
    val home = homeRows?.let { rows ->
        (lead as? Loaded.Ready)?.let { chosen ->
            rememberSaveable(rows, chosen.value, continueFailed, saver = HomeState.saver(rows, chosen.value)) {
                HomeState.of(rows, chosen.value, onRows = lists.takeOpensOnRows())
            }
        }
    }
    // The choices kept on this device, as read when Octave opened until they are read again; the grids open in the
    // order the viewer left them. Read only where they are used: a choice kept redraws nothing else.
    val context = LocalContext.current
    val store = remember(context) { KeptSettings.of(context) }
    val keptState = store.choices.collectAsStateWithLifecycle(kept)
    val latestChoices: () -> KeptChoices = { keptState.value }
    val films = rememberGrid(Collection.Films, lists.films.readyValue(), latestChoices, store)
    val shows = rememberGrid(Collection.Shows, lists.shows.readyValue(), latestChoices, store)
    // The button of whichever list's refusal shows.
    val messageButton = remember { FocusRequester() }
    val rail = remember(account != null) { RailState(withAccount = account != null) }
    // Search, in place of the tab's screen: its query, results and focus stay while Octave runs, and go with the
    // shell on a sign-out or a change of account.
    val search = remember(library) { SearchState(library, scope) }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    val homeFocus = remember { HomeFocus() }
    homeFocus.built(home) { rail.hasFocus }
    val gate = LocalKeyGate.current
    val openGate = rememberOpenGate()
    // A film playing, over everything else. The page it was played from keeps its place underneath.
    var playing by rememberSaveable(stateSaver = playRequestSaver(library.plays)) { mutableStateOf<PlayRequest?>(null) }
    RefreshAfterPlaying(playing, lists)
    // The language the player's track names are shown in, and the word a track with no name shows.
    val viewer = LocalConfiguration.current.locales[0]
    val unknownLanguage = stringResource(SharedR.string.info_unknown)
    val player = remember(playing) {
        playing?.let {
            PlayerControls(
                startedAtMs = it.positionMs ?: 0L,
                viewer = viewer,
                unknownLanguage = unknownLanguage,
                matchFrameRate = { latestChoices().matchFrameRate },
                soundNotSent = { latestChoices().soundNotSent },
                soundChosen = { latestChoices().soundChosen },
            ) { latestChoices().skipMs }
        }
    }
    // The server said, during playback, that the TV must sign in again.
    var playbackSignedOut by remember { mutableStateOf(false) }

    // Presses wait until the player, or the page it closes to, has its opening focus. A library that plays nothing
    // leaves the page as it is.
    fun play(ask: PlayAsk) {
        playing = ask.request(library.plays) ?: return
        gate.close()
    }

    fun stopPlaying() {
        playing = null
        gate.close()
    }

    // A film's or show's page, over everything else. The screen it was opened from keeps its place underneath.
    // A page shows Resume where Continue watching has its title, as it stands when the page is drawn.
    val continuing: (String) -> SampleCard? = { lists.continuing.placeIn(it) }
    var page by rememberSaveable(stateSaver = titlePageSaver(library, gate, ::play, continuing)) {
        mutableStateOf<TitlePageState?>(null)
    }

    // Shows the title's page for a play: the page underneath it stays where it was, updated for `choice` when Choose
    // another version asked for it; otherwise a fresh page opens for the play's title.
    fun showTitleOf(request: PlayRequest, choice: VersionChoice? = null) {
        val titleId = if (request.kind == KIND_EPISODE) request.showId else request.titleId
        if (titleId == null) {
            gate.close()
            return
        }
        val titleName = if (request.kind == KIND_EPISODE) request.showName ?: request.title else request.title
        val titleKind = if (request.kind == KIND_EPISODE) TitleKind.Show else TitleKind.Film
        val shown = page
        if (shown != null && shown.id == titleId && (choice == null || shown.openVersionChoice(choice))) {
            gate.close()
            return
        }
        page = openingPage(titleId, titleName, titleKind, library, gate, ::play, choice, continuing)
        gate.close()
    }

    fun leavePlayerToTitle(request: PlayRequest) {
        playing = null
        showTitleOf(request)
    }

    fun chooseAnotherVersion(request: PlayRequest, choice: Unplayable.TooSlow) {
        val versionChoice = VersionChoice(choice.triedVersionIds, choice.otherVersionId, choice.currentVersionId)
        playing = null
        showTitleOf(request, versionChoice)
    }

    // Back in the player closes a menu or hides the band first; with nothing on screen it leaves the film.
    fun playerBack(): Boolean {
        val shown = player ?: return false
        if (!shown.back()) stopPlaying()
        return true
    }

    // Presses wait until the page has its opening focus, or the screen left has its place back.
    fun openPage(id: String, name: String, kind: TitleKind?) {
        page = openingPage(id, name, kind, library, gate, ::play, continuing = continuing)
        gate.close()
    }

    // A page waiting for the server is filled once it answers. Back meanwhile closes it, and the answer is dropped.
    val waiting = page as? LoadingPage
    LaunchedEffect(waiting) {
        val opening = waiting ?: return@LaunchedEffect
        val loaded = withContext(Dispatchers.IO) { library.title(opening.id) }
        page = loadedPage(opening.id, opening.name, opening.kind, loaded, gate, ::play, opening.versionChoice, continuing)
        // Under a film, as when Android rebuilds Octave mid-film, the page takes no focus: presses stay the player's.
        if (playing == null) gate.close()
    }

    fun retryPage() {
        val shown = page as? MessagePage ?: return
        page = LoadingPage(shown.id, shown.name, shown.kind)
        gate.close()
    }

    fun closePage() {
        page = null
        gate.close()
    }

    fun closeShownPage(): Boolean {
        if (page == null) return false
        closePage()
        return true
    }

    // Back on a page steps out a part at a time, then closes it.
    fun pageBack(): Boolean {
        val shown = page ?: return false
        if (!shown.back()) closePage()
        return true
    }

    // Settings, a page in place of the screen, opened from the side menu. Each opening starts on its first section.
    // Left from its sections goes to the menu, on Settings.
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    val settings = remember(settingsOpen) {
        if (!settingsOpen) return@remember null
        val shown = account?.account
        SettingsState(
            store,
            scope,
            latestChoices,
            shown,
            readReported = { ServerPlaying.tvSound(context.applicationContext).reported },
            soundOutputChanges = soundOutputChanges(context),
            openTvSoundSettings = { openTvSoundSettings(context) },
            holdPresses = gate::close,
            onLeft = { rail.focus(MenuRow.Settings) },
            onSignInEnded = { signInEnded?.invoke() },
        )
    }

    // The account menu beside the side menu's Account row: the account, Use another server and Sign out.
    var accountMenuOpen by rememberSaveable { mutableStateOf(false) }

    // The account menu, closing, returns focus to the account's row; `swallowBackOnReturn` keeps the Back that arrived
    // meanwhile from leaving the screen a second time.
    var returnedToAccount by remember { mutableStateOf(false) }
    var swallowBackOnReturn by remember { mutableStateOf(false) }

    // Back to Home keeps focus on the menu: the screen drawn next leaves it there (`railHolds`), unless Right was
    // pressed before it was drawn (`rightWaiting`).
    var railHolds by remember { mutableStateOf(false) }
    var rightWaiting by remember { mutableStateOf(false) }
    var enterWhenUncovered by remember { mutableStateOf(false) }

    // Settings in place of the screen, closing a title's page over it. From the menu beside Settings already open,
    // focus goes back to where it was on the page.
    fun openSettings() {
        settings?.let { shown ->
            shown.focusHere()
            return
        }
        accountMenuOpen = false
        searchOpen = false
        rightWaiting = false
        railHolds = false
        if (page != null) closePage()
        settingsOpen = true
        gate.close()
    }

    // Back on the menu beside Settings opens Home, with focus kept on Home's row.
    fun closeSettings(): Boolean {
        if (!settingsOpen) return false
        settingsOpen = false
        rightWaiting = false
        // Home drawn under Settings already stays as it is; drawn afresh, it leaves focus on the menu.
        railHolds = tab != Tab.Home
        tab = Tab.Home
        rail.focus(Tab.Home)
        return true
    }

    // Back in Settings steps out a pane; from the sections it opens the menu, on Settings.
    fun settingsBack(): Boolean {
        val shown = settings ?: return false
        if (!shown.back()) rail.focus(MenuRow.Settings)
        return true
    }

    // Back from the account menu's choices closes it, with focus on the Account row.
    fun closeAccountMenu(): Boolean {
        if (!accountMenuOpen) return false
        accountMenuOpen = false
        returnedToAccount = true
        swallowBackOnReturn = true
        gate.close()
        return true
    }

    val accountMenu = remember(accountMenuOpen) {
        if (!accountMenuOpen || account == null) return@remember null
        AccountMenuState(account, holdPresses = gate::close, onClose = ::closeAccountMenu)
    }

    // From the side menu beside Settings, the account menu takes Settings' place, which opens afresh from its row.
    fun openAccountMenu() {
        if (accountMenuOpen) return
        account?.account?.clearEndFailure()
        settingsOpen = false
        accountMenuOpen = true
        gate.close()
    }

    fun accountMenuBack(): Boolean = accountMenu?.back() == true

    // A Back that arrived while the account menu was closing, held until focus reached the Account row, stops there.
    fun swallowReturnedBack(): Boolean {
        if (!swallowBackOnReturn) return false
        swallowBackOnReturn = false
        return true
    }

    fun gridOn(shown: Tab): GridState? = when (shown) {
        Tab.Films -> films
        Tab.Shows -> shows
        Tab.Home -> null
    }

    // What a tab's titles are while it has no screen of them: loading, a problem, or none.
    fun listOn(shown: Tab): Loaded<*> = when (shown) {
        Tab.Home -> lists.home
        Tab.Films -> lists.films
        Tab.Shows -> lists.shows
    }

    fun retry(shown: Tab) = when (shown) {
        Tab.Home -> lists.loadHome()
        Tab.Films -> lists.loadFilms()
        Tab.Shows -> lists.loadShows()
    }

    // What tells one tab's screen from another's, and a Home opened afresh from the one before.
    fun screenOn(shown: Tab): Any {
        if (shown == Tab.Home) return home ?: lists.home
        return gridOn(shown) ?: listOn(shown)
    }

    // The screen last composed. Presses can arrive after a tab is chosen and before its screen replaces this.
    val composed = remember { AtomicReference<Any>() }
    val screen = playing ?: page ?: search.takeIf { searchOpen } ?: screenOn(tab)
    SideEffect { composed.set(screen) }

    fun isComposed(shown: Tab) = composed.get() === screenOn(shown)

    // Settings', the screen's or the page's last focus, or a failed list's Try again. While titles load, or where there
    // are none, focus stays on the rail.
    fun focusScreen() {
        settings?.let { shown ->
            shown.focusHere()
            return
        }
        val shownPage = page
        if (shownPage != null) {
            if (composed.get() === shownPage) shownPage.focusLast()
            return
        }
        if (searchOpen) {
            search.focusLast()
            return
        }
        if (tab == Tab.Home && home != null) {
            home.focusTopRow()
            return
        }
        if (screenOn(tab) is Loaded.Problem) {
            messageButton.requestFocus()
            return
        }
        gridOn(tab)?.focusLast()
    }

    // Right from the rail, to what the screen or the page had focused last. It waits for the chosen screen: moving
    // before then would enter the one before, and change its place.
    fun goRight() {
        if (settings == null && page == null && !searchOpen && !isComposed(tab)) {
            rightWaiting = true
            return
        }
        focusScreen()
        // The next presses wait a frame, so a Back right after Right is judged where focus landed.
        holdGateForFrame(gate, scope, openGate)
    }


    // Choosing a screen closes a page, Settings or Search over it and opens the screen; focus moves into it once it is
    // ready, if the viewer is still on its row then. A screen drawn afresh takes focus as it is drawn (`takesFocus`);
    // one already drawn under Settings, once Settings has gone, or still drawn because the screen chosen meanwhile
    // never was (`enterWhenUncovered`). The screen already showing is entered at once, with no reload.
    fun choose(selected: Tab) {
        val drawnAlready = selected == tab && page == null && !searchOpen
        if (drawnAlready && !settingsOpen) return goRight()
        val stillDrawn = page == null && !searchOpen && isComposed(selected)
        settingsOpen = false
        accountMenuOpen = false
        searchOpen = false
        rightWaiting = false
        railHolds = false
        if (page != null) closePage()
        tab = selected
        enterWhenUncovered = drawnAlready || stillDrawn
    }

    fun backToHome(): Boolean {
        if (tab == Tab.Home) return false
        rightWaiting = false
        railHolds = true
        tab = Tab.Home
        // From a screen that hides the menu, Home's row takes focus once the menu is drawn again.
        if (rail.hasFocus) rail.focus(Tab.Home)
        return true
    }

    // Search in place of the screen or page, with focus on the key last used, else the first. The side menu's Search
    // row opens it.
    fun openSearch() {
        settingsOpen = false
        accountMenuOpen = false
        rightWaiting = false
        railHolds = false
        search.leaveResults()
        // Search already drawn, under Settings or the menu at most, takes focus at once: it is not drawn again.
        if (searchOpen && page == null) {
            search.focusLast()
            return
        }
        if (page != null) closePage()
        searchOpen = true
        gate.close()
    }

    // Back on the menu beside Search opens Home, with focus kept on Home's row.
    fun closeSearch(): Boolean {
        if (!searchOpen) return false
        searchOpen = false
        rightWaiting = false
        railHolds = true
        tab = Tab.Home
        rail.focus(Tab.Home)
        return true
    }

    // Select on a row of the side menu.
    fun select(row: MenuRow) = when (row) {
        MenuRow.Account -> openAccountMenu()
        MenuRow.Search -> openSearch()
        MenuRow.Home -> choose(Tab.Home)
        MenuRow.Films -> choose(Tab.Films)
        MenuRow.Shows -> choose(Tab.Shows)
        MenuRow.Settings -> openSettings()
    }

    // Search's, or a grid's, own steps back.
    fun screenBack(): Boolean = if (searchOpen) search.back() else gridOn(tab)?.back() == true

    // Whether a screen takes focus as it is drawn: from a page or the player, where Right was pressed before it was
    // drawn, or where its titles arrive while the viewer waits on its button; never otherwise after it was chosen,
    // when focus stays on the rail, taken back there if a page closing took it away.
    fun takesFocus(shown: Tab): Boolean {
        if (rightWaiting) {
            rightWaiting = false
            railHolds = false
            return true
        }
        if (railHolds) {
            railHolds = false
            if (!rail.hasFocus) rail.focus(shown)
            return false
        }
        return !rail.hasFocus || rail.isOn(shown)
    }

    // While nothing on the screen can take focus, it rests on the rail's current button.
    fun restOnRail() {
        rail.focus(tab)
    }

    // Settings or the account menu, open or closing, keeps focus from everything drawn under it.
    fun away() = accountMenuOpen || settingsOpen || returnedToAccount

    // A list loading, or with nothing in it, leaves focus on the menu: on the row the viewer is on, else on the current
    // one, never taken from Settings or the account menu. Back to Home has left it there already.
    fun restListOnRail() {
        railHolds = false
        if (away() || rail.hasFocus) return
        restOnRail()
    }

    // Settings, then a page's sheets and parts, then a grid's sheet, controls and letters take Back first; then Back
    // opens the menu on the current row, the page where it is. From the menu, Back closes a page, or beside Films,
    // Shows, Settings or Search opens Home.
    BackToRail(
        gate,
        rail,
        stays = {
            swallowReturnedBack() || playerBack() || accountMenuBack() || settingsBack() || pageBack() || screenBack()
        },
        leavesRail = {
            swallowReturnedBack() || closeAccountMenu() || closeSettings() || closeShownPage() || closeSearch() ||
                backToHome()
        },
    ) {
        // A ring kept on a card while the page glides is let go, so the menu's is the only one.
        if (tab == Tab.Home) home?.releaseRing()
        rail.focusCurrent()
        true
    }

    val shownGrid = gridOn(tab)?.takeIf { !searchOpen }
    val shownPage = page
    val ended = signInEnded != null && (playbackSignedOut || hasSignInEnded(lists, shownPage) || search.endedSignIn())
    if (ended) LaunchedEffect(Unit) { signInEnded?.invoke() }
    OpenGateOnReturn(playing ?: shownPage)
    BackOnTheAccountButton(returnedToAccount, rail) { returnedToAccount = false; swallowBackOnReturn = false }
    val shownFilm = playing
    // The menu's current row: Settings or Search where either is open, else the tab's.
    val currentRow = when {
        settingsOpen -> MenuRow.Settings
        searchOpen -> MenuRow.Search
        else -> tab.row
    }
    val opening = menuOpening(rail)
    // A screen already drawn, under Settings or chosen again, is entered once Settings has gone, if the viewer is still
    // on its row.
    if (enterWhenUncovered && settings == null) {
        LaunchedEffect(Unit) {
            withFrameNanos {}
            enterWhenUncovered = false
            if (rail.isOn(tab)) focusScreen()
        }
    }
    // Left from a screen's leftmost item reaches the menu on the current row.
    CompositionLocalProvider(LocalRailEntry provides rail.requester(currentRow)) {
        Box(Modifier.fillMaxSize().background(OctaveColors.ground)) {
            // Nothing more shows from a server that has signed this TV out.
            if (ended) return@Box
            if (shownFilm != null && player != null) {
                key(shownFilm) {
                    PlayerScreen(
                        shownFilm,
                        player,
                        ::stopPlaying,
                        onSignInEnded = { playbackSignedOut = true },
                        onBackToTitle = { request -> leavePlayerToTitle(request) },
                        onChooseAnotherVersion = { request, choice -> chooseAnotherVersion(request, choice) },
                    )
                }
                return@Box
            }
            // The side menu on every screen but the player's, the current screen marked.
            val shownRail: @Composable () -> Unit = {
                Rail(
                    rail,
                    current = currentRow,
                    accountOpen = accountMenuOpen,
                    account = account?.account,
                    opening = { opening.value },
                    onSelect = ::select,
                    onRight = ::goRight,
                )
            }
            // The whole screen moves aside while the menu is open; the menus opened over it don't.
            Box(Modifier.fillMaxSize().pushedBy { opening.value }) {
                // A title's page, unless Settings is open over it, which it gives way to.
                if (shownPage != null && settings == null) {
                    val pageRail = PageRail(hasFocus = { rail.hasFocus }, enter = rail::focusCurrent, draw = shownRail)
                    key(shownPage) { TitlePage(shownPage, onRetry = ::retryPage, onBack = ::closePage, rail = pageRail) }
                } else {
                    // A grid's screen takes the color of the title its plate shows; the rail lies on it too. Settings is a
                    // page on the neutral ground, over the tab's screen, which keeps its place underneath, unread.
                    val subject = shownGrid?.resting?.takeIf { settings == null }?.let {
                        TitleSubject(it.title, SampleArt(poster = it.poster, wide = it.wide))
                    }
                    val shownHome = home?.takeIf { tab == Tab.Home }
                    // Home's placeholders stand in Home's own shapes, so that nothing moves as its rows and lead arrive.
                    val choosingLead = homeRows != null && home == null
                    val listsLoading = lists.home == Loaded.Loading || lists.continuing == Loaded.Loading
                    val homeLoading = tab == Tab.Home && (choosingLead || home == null && listsLoading)
                    val covered = if (settings != null) Modifier.clearAndSetSemantics {} else Modifier
                    // While Settings or the account menu is open or closing, focus falling from it as it changes or
                    // closes never lands on the screen, which would take that for where the viewer left it; the account
                    // button takes it.
                    val keptFromAway = Modifier.focusProperties {
                        onEnter = { if (away()) cancelFocusChange() }
                    }
                    TitleColored(subject) {
                        if (shownPage == null) Box(Modifier.fillMaxSize().then(covered)) {
                            when {
                                searchOpen -> Box(Modifier.fillMaxSize().then(keptFromAway).focusGroup()) {
                                    SearchScreen(
                                        search,
                                        server,
                                        onLeft = { rail.focus(MenuRow.Search) },
                                        onOpen = { openPage(it.id, it.title, it.titleKind()) },
                                        onFocused = openGate,
                                    )
                                }
                                // Home, and its placeholders while it chooses its lead, never take focus from Settings or
                                // the account menu, open or closing, nor from the rail where it was rebuilt under it.
                                shownHome != null || homeLoading -> homeFocus.Shown {
                                    val mayTake = { !away() && homeFocus.mayTake() }
                                    if (shownHome != null) {
                                        val takes = { mayTake() && takesFocus(Tab.Home) }
                                        HomeScreen(shownHome, ::openPage, ::play, takes, lists.continueRetry())
                                    } else {
                                        // Focus rests on the rail while Home's rows load, as it does while any list loads,
                                        // and on Play's place while its lead is chosen.
                                        LaunchedEffect(tab) { if (mayTake()) restOnRail() }
                                        HomeLoading(loading = true, choosingLead) { mayTake() && takesFocus(Tab.Home) }
                                    }
                                }
                                else -> Box(
                                    Modifier
                                        .fillMaxSize()
                                        .padding(top = Tokens.sysSpaceInsetY.tvDp)
                                        .then(keptFromAway)
                                        .focusGroup(),
                                ) {
                                    TabScreen(
                                        tab,
                                        shownGrid,
                                        listOn(tab),
                                        messageButton,
                                        server,
                                        ::openPage,
                                        onRetry = { retry(tab) },
                                        takesFocus = { takesFocus(tab) },
                                        onRest = ::restListOnRail,
                                        tryAgainTakesFocus = { chosen.value == tab && !away() && takesFocus(tab) },
                                    )
                                }
                            }
                        }
                        settings?.let { SettingsPage(it, latestChoices, account?.account) }
                        shownRail()
                    }
                    if (shownGrid != null && shownPage == null && settings == null) key(shownGrid) { SortMenu(shownGrid) }
                }
            }
            val shownMenu = accountMenu
            val shownAccount = account
            if (shownMenu != null && shownAccount != null) AccountMenuLayer(shownMenu, shownAccount)
        }
    }
}

// A grid, or where a tab has none, its titles loading, a problem, or none. `onRest` puts focus on the rail while
// nothing on the screen can take it; `takesFocus` says whether the grid takes focus as it is drawn, and
// `tryAgainTakesFocus` whether a problem's Try again does as it lands.
@Composable
private fun TabScreen(
    tab: Tab,
    grid: GridState?,
    list: Loaded<*>,
    messageButton: FocusRequester,
    server: String?,
    onOpen: (id: String, name: String, kind: TitleKind?) -> Unit,
    onRetry: () -> Unit,
    takesFocus: () -> Boolean,
    onRest: () -> Unit,
    tryAgainTakesFocus: () -> Boolean,
) {
    if (grid == null) {
        ListState(tab, list, messageButton, server, onRetry, onRest, tryAgainTakesFocus)
        return
    }
    key(grid) { GridScreen(grid, onOpen, takesFocus) }
}
