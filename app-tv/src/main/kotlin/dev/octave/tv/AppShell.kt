package dev.octave.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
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
import dev.octave.tv.library.homeRows
import dev.octave.tv.library.rememberHomeLead
import dev.octave.tv.library.Loaded
import dev.octave.tv.library.readyValue
import dev.octave.tv.player.PlayerControls
import dev.octave.tv.player.PlayerScreen
import dev.octave.tv.player.ServerPlaying
import dev.octave.tv.sample.SampleArt
import dev.octave.tv.settings.KeptChoices
import dev.octave.tv.settings.KeptSettings
import dev.octave.tv.settings.SettingsPage
import dev.octave.tv.settings.SettingsState
import dev.octave.tv.settings.openTvSoundSettings
import dev.octave.tv.settings.soundOutputChanges
import dev.octave.tv.search.SearchScreen
import dev.octave.tv.search.SearchState
import dev.octave.tv.title.PageRail
import dev.octave.tv.title.TitleColored
import dev.octave.tv.title.TitleKind
import dev.octave.tv.title.titleKind
import dev.octave.tv.title.TitlePage
import dev.octave.tv.title.TitleSubject
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.tvDp
import java.util.concurrent.atomic.AtomicReference
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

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
    val menu = rememberSaveable(saver = MenuScreens.saver) { MenuScreens() }
    // The tab chosen now, for a screen's focus to read when an answer lands late.
    val chosen = rememberUpdatedState(menu.tab)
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
    val tabs = TabStates(lists, home, films, shows)
    // The button of whichever list's refusal shows.
    val messageButton = remember { FocusRequester() }
    val rail = remember(account != null) { RailState(withAccount = account != null) }
    // Search, in place of the tab's screen: its query, results and focus stay while Octave runs, and go with the
    // shell on a sign-out or a change of account.
    val search = remember(library) { SearchState(library, scope) }
    val homeFocus = remember { HomeFocus() }
    homeFocus.built(home) { rail.hasFocus }
    val gate = LocalKeyGate.current
    val openGate = rememberOpenGate()
    val layers = rememberShellLayers(library, gate, lists)
    RefreshAfterPlaying(layers.playing, lists)
    // The language the player's track names are shown in, and the word a track with no name shows.
    val viewer = LocalConfiguration.current.locales[0]
    val unknownLanguage = stringResource(SharedR.string.info_unknown)
    val player = remember(layers.playing) {
        layers.playing?.let {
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
    layers.FillWaitingPage()

    val focus = remember(rail, menu) { ShellFocus(rail, menu) }
    // Settings, a page in place of the screen, opened from the side menu. Each opening starts on its first section.
    // Left from its sections goes to the menu, on Settings.
    val settings = remember(menu.settingsOpen) {
        if (!menu.settingsOpen) return@remember null
        val shown = account?.account
        SettingsState(
            store,
            scope,
            latestChoices,
            shown,
            viewer,
            readReported = { ServerPlaying.tvSound(context.applicationContext).reported },
            soundOutputChanges = soundOutputChanges(context),
            openTvSoundSettings = { openTvSoundSettings(context) },
            holdPresses = gate::close,
            onLeft = { rail.focus(MenuRow.Settings) },
            onSignInEnded = { signInEnded?.invoke() },
        )
    }
    // The screen last composed. Presses can arrive after a tab is chosen and before its screen replaces this.
    val composed = remember { AtomicReference<Any>() }
    val navigation = ShellNavigation(
        menu, layers, focus, rail, tabs, search, settings, account, composed, messageButton, gate, scope, openGate,
    )
    // The account menu beside the side menu's Account row: the account, Use another server and Sign out.
    val accountMenu = remember(menu.accountMenuOpen) {
        if (!menu.accountMenuOpen || account == null) return@remember null
        AccountMenuState(account, holdPresses = gate::close, onClose = navigation::closeAccountMenu)
    }
    val screen = layers.playing ?: layers.page ?: search.takeIf { menu.searchOpen } ?: tabs.screenOn(menu.tab)
    SideEffect { composed.set(screen) }

    val back = ShellBack(menu, layers, focus, navigation, rail, tabs, search, settings, accountMenu, player)
    BackToRail(gate, rail, stays = back::stays, leavesRail = back::leavesRail) {
        // A ring kept on a card while the page glides is let go, so the menu's is the only one.
        if (menu.tab == Tab.Home) tabs.home?.releaseRing()
        rail.focusCurrent()
        true
    }

    val shownGrid = tabs.gridOn(menu.tab)?.takeIf { !menu.searchOpen }
    val shownPage = layers.page
    val ended = signInEnded != null && (playbackSignedOut || hasSignInEnded(lists, shownPage) || search.endedSignIn())
    if (ended) LaunchedEffect(Unit) { signInEnded?.invoke() }
    OpenGateOnReturn(layers.playing ?: shownPage)
    BackOnTheAccountButton(focus.returnedToAccount, rail, focus::accountRowFocused)
    val shownFilm = layers.playing
    // The menu's current row: Settings or Search where either is open, else the tab's.
    val currentRow = when {
        menu.settingsOpen -> MenuRow.Settings
        menu.searchOpen -> MenuRow.Search
        else -> menu.tab.row
    }
    val opening = menuOpening(rail)
    // A screen already drawn, under Settings or chosen again, is entered once Settings has gone, if the viewer is still
    // on its row.
    if (focus.enterWhenUncovered && settings == null) {
        LaunchedEffect(Unit) {
            withFrameNanos {}
            focus.enterWhenUncovered = false
            if (rail.isOn(menu.tab)) navigation.focusScreen()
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
                        layers::stopPlaying,
                        onSignInEnded = { playbackSignedOut = true },
                        onBackToTitle = { request -> layers.leavePlayerToTitle(request) },
                        onChooseAnotherVersion = { request, choice -> layers.chooseAnotherVersion(request, choice) },
                    )
                }
                return@Box
            }
            // The side menu on every screen but the player's, the current screen marked.
            val shownRail: @Composable () -> Unit = {
                Rail(
                    rail,
                    current = currentRow,
                    accountOpen = menu.accountMenuOpen,
                    account = account?.account,
                    opening = { opening.value },
                    onSelect = navigation::select,
                    onRight = navigation::goRight,
                )
            }
            // The whole screen moves aside while the menu is open; the menus opened over it don't.
            Box(Modifier.fillMaxSize().pushedBy { opening.value }) {
                // A title's page, unless Settings is open over it, which it gives way to.
                if (shownPage != null && settings == null) {
                    val pageRail = PageRail(hasFocus = { rail.hasFocus }, enter = rail::focusCurrent, draw = shownRail)
                    key(shownPage) {
                        TitlePage(shownPage, onRetry = layers::retryPage, onBack = layers::closePage, rail = pageRail)
                    }
                } else {
                    // A grid's screen takes the color of the title its plate shows; the rail lies on it too. Settings is a
                    // page on the neutral ground, over the tab's screen, which keeps its place underneath, unread.
                    val subject = shownGrid?.resting?.takeIf { settings == null }?.let {
                        TitleSubject(it.title, SampleArt(poster = it.poster, wide = it.wide))
                    }
                    val shownHome = tabs.home?.takeIf { menu.tab == Tab.Home }
                    // Home's placeholders stand in Home's own shapes, so that nothing moves as its rows and lead arrive.
                    val choosingLead = homeRows != null && home == null
                    val listsLoading = lists.home == Loaded.Loading || lists.continuing == Loaded.Loading
                    val homeLoading = menu.tab == Tab.Home && (choosingLead || home == null && listsLoading)
                    val covered = if (settings != null) Modifier.clearAndSetSemantics {} else Modifier
                    // While Settings or the account menu is open or closing, focus falling from it as it changes or
                    // closes never lands on the screen, which would take that for where the viewer left it; the account
                    // button takes it.
                    val keptFromAway = Modifier.focusProperties {
                        onEnter = { if (focus.away()) cancelFocusChange() }
                    }
                    TitleColored(subject) {
                        if (shownPage == null) Box(Modifier.fillMaxSize().then(covered)) {
                            when {
                                menu.searchOpen -> Box(Modifier.fillMaxSize().then(keptFromAway).focusGroup()) {
                                    SearchScreen(
                                        search,
                                        server,
                                        onLeft = { rail.focus(MenuRow.Search) },
                                        onOpen = { layers.openPage(it.id, it.title, it.titleKind()) },
                                        onFocused = openGate,
                                    )
                                }
                                // Home, and its placeholders while it chooses its lead, never take focus from Settings or
                                // the account menu, open or closing, nor from the rail where it was rebuilt under it.
                                shownHome != null || homeLoading -> homeFocus.Shown {
                                    val mayTake = { !focus.away() && homeFocus.mayTake() }
                                    if (shownHome != null) {
                                        val takes = { mayTake() && focus.takesFocus(Tab.Home) }
                                        HomeScreen(shownHome, layers::openPage, layers::play, takes, lists.continueRetry())
                                    } else {
                                        // Focus rests on the rail while Home's rows load, as it does while any list loads,
                                        // and on Play's place while its lead is chosen.
                                        LaunchedEffect(menu.tab) { if (mayTake()) focus.restOnRail() }
                                        HomeLoading(loading = true, choosingLead) { mayTake() && focus.takesFocus(Tab.Home) }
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
                                        menu.tab,
                                        shownGrid,
                                        tabs.listOn(menu.tab),
                                        messageButton,
                                        server,
                                        layers::openPage,
                                        onRetry = { tabs.retry(menu.tab) },
                                        takesFocus = { focus.takesFocus(menu.tab) },
                                        onRest = focus::restListOnRail,
                                        tryAgainTakesFocus = {
                                            chosen.value == menu.tab && !focus.away() && focus.takesFocus(menu.tab)
                                        },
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
