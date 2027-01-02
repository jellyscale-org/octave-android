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
import dev.octave.tv.grid.Collection
import dev.octave.tv.grid.GridScreen
import dev.octave.tv.grid.GridState
import dev.octave.tv.grid.rememberGrid
import dev.octave.tv.grid.PillMenus
import dev.octave.tv.home.ContinueCardActions
import dev.octave.tv.home.HomeLoading
import dev.octave.tv.home.HomeScreen
import dev.octave.tv.home.HomeState
import dev.octave.tv.home.ON_TRY_AGAIN
import dev.octave.tv.library.Library
import dev.octave.tv.library.LibraryLists
import dev.octave.tv.library.LocalPictureMarks
import dev.octave.tv.library.LocalPictureMarksProvider
import dev.octave.tv.library.PictureMarks
import dev.octave.tv.library.RefreshAfterPlaying
import dev.octave.tv.library.continueRetry
import dev.octave.tv.library.homeRows
import dev.octave.tv.library.pictureMarkIdOf
import dev.octave.tv.library.rememberHomeLead
import dev.octave.tv.library.reportsSent
import dev.octave.tv.library.Loaded
import dev.octave.tv.library.readyValue
import dev.octave.playback.PictureLimit
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.player.PlayerControls
import dev.octave.tv.player.PlayerScreen
import dev.octave.tv.player.ServerPlaying
import dev.octave.tv.sample.SampleArt
import dev.octave.tv.sample.SampleVersion
import dev.octave.tv.settings.KeptChoices
import dev.octave.tv.settings.KeptSettings
import dev.octave.tv.settings.LocalPictureLimit
import dev.octave.tv.settings.LocalSettingsReadsProvider
import dev.octave.tv.settings.SettingsReads
import dev.octave.tv.settings.SettingsPage
import dev.octave.tv.settings.SettingsState
import dev.octave.tv.settings.openTvSoundSettings
import dev.octave.tv.settings.soundOutputChanges
import dev.octave.tv.search.SearchScreen
import dev.octave.tv.search.SearchState
import dev.octave.tv.title.PageRail
import dev.octave.tv.title.LocalEpisodeVersions
import dev.octave.tv.title.LocalRefreshShow
import dev.octave.tv.title.LocalSetTitleWatched
import dev.octave.tv.title.LocalSideMenuDim
import dev.octave.tv.title.SideMenuDim
import dev.octave.tv.title.TitleColored
import dev.octave.tv.title.TitleKind
import dev.octave.tv.title.titleKind
import dev.octave.tv.title.TitlePage
import dev.octave.tv.title.TitleSubject
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.tvDp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicReference
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

// The app's screens. `signInEnded` is called once the server says the TV's sign-in has ended; null in a build that
// can't sign in. `account` gives Settings its Account section and the menu its profile, where the build signs in, and
// `server` is the address of the account in use, which the screens' empty states name; null where the library is not a
// server's. `kept` is what this TV kept of the viewer's choices as Octave opened.
@Composable
internal fun AppShell(
    library: Library,
    signInEnded: (() -> Unit)?,
    account: AccountChoices? = null,
    server: String? = null,
    kept: KeptChoices = KeptChoices(),
    profileKey: String = "",
) {
    val menu = rememberSaveable(saver = MenuScreens.saver) { MenuScreens() }
    val scope = rememberCoroutineScope()
    val lists = remember(library, profileKey) { LibraryLists(library, scope, profileKey) }
    LaunchedEffect(lists, menu.tab) {
        when (menu.tab) {
            Tab.Films -> lists.films.ensure()
            Tab.Shows -> lists.shows.ensure()
            Tab.Home -> Unit
        }
    }
    // Home and each grid exist once their titles have come, and there are some; Home once its lead is chosen too, from
    // Continue watching or its newest titles' pages, so that its Play or Resume says and does what it will.
    val homeRows = lists.homeRows()
    val lead = homeRows?.let { rememberHomeLead(library, lists, it) }
    val continueFailed = lists.continuing is Loaded.Problem
    val home = homeRows?.let { rows ->
        (lead as? Loaded.Ready)?.let { chosen ->
            val created = rememberSaveable(
                library,
                saver = HomeState.saver(rows, chosen.value, continueFailed),
            ) {
                HomeState.of(rows, chosen.value, continueFailed = continueFailed, onRows = lists.takeOpensOnRows())
            }
            var seenFailures by remember(library) { mutableStateOf(lists.continuingFailures) }
            LaunchedEffect(rows, chosen.value, continueFailed, lists.continuingFailures) {
                val retryFailed = lists.continuingFailures > seenFailures
                seenFailures = lists.continuingFailures
                created.update(
                    newRows = rows,
                    newLead = chosen.value,
                    newContinueFailed = continueFailed,
                    tryAgainHadFocus = lists.takeTryAgainHadFocus(),
                    retryAttempted = retryFailed,
                    answeredByRetry = lists.takeAnsweredByRetry(),
                )
            }
            created
        }
    }
    // The choices kept on this device, as read when Octave opened until they are read again; the grids open in the
    // order the viewer left them. Read only where they are used: a choice kept redraws nothing else.
    val context = LocalContext.current
    val store = remember(context) { KeptSettings.of(context) }
    val keptState = store.choices.collectAsStateWithLifecycle(kept)
    val latestChoices: () -> KeptChoices = { keptState.value }
    val pictureLimit: () -> PictureLimit? = remember { { latestChoices().pictureLimit } }
    val marksProvider = LocalPictureMarksProvider.current
    val pictureMarks = remember(library, profileKey, marksProvider) {
        marksProvider?.invoke(library, profileKey, pictureLimit)
            ?: PictureMarks(library, pictureLimit, scope = scope)
    }
    val films = rememberGrid(Collection.Films, lists.films, latestChoices, store)
    val shows = rememberGrid(Collection.Shows, lists.shows, latestChoices, store)
    val tabs = TabStates(lists, home, films, shows)
    // What takes focus where a tab has no titles to: the placeholder of what will, or a refusal's button.
    val standIn = remember { FocusRequester() }
    val rail = remember(account != null) { RailState(withAccount = account != null) }
    // Search, in place of the tab's screen: its query, results and focus stay while Octave runs, and go with the
    // shell on a sign-out or a change of account.
    val search = remember(library) { SearchState(library, scope) }
    val gate = LocalKeyGate.current
    val openGate = rememberOpenGate()
    val layers = rememberShellLayers(library, gate, lists)
    RefreshAfterPlaying(layers.playing, lists, onReturned = {
        home?.noteReturnedFromPlay()
        layers.page?.id?.let { id -> layers.refreshShowPage(id, scope, context, after = reportsSent) }
    })
    account?.let { RecheckAroundPlaying(layers.playing, it.profiles) }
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
                pictureLimit = { latestChoices().pictureLimit },
                episodesWithoutPress = it.episodesWithoutPress,
            ) { latestChoices().skipMs }
        }
    }
    // The server said, during playback, that the TV must sign in again.
    var playbackSignedOut by remember { mutableStateOf(false) }
    layers.FillWaitingPage()

    val focus = remember(rail, menu) { ShellFocus(rail, menu) }
    // What Settings shows from the server is read once Home's own pictures are in, before Settings is opened.
    val readsProvider = LocalSettingsReadsProvider.current
    val reads = remember(profileKey, readsProvider) { readsProvider?.invoke(profileKey) ?: SettingsReads(scope) }
    SideEffect { reads.onSignInEnded = { signInEnded?.invoke() } }
    val activeAccount = account?.account?.active?.collectAsStateWithLifecycle()?.value
    LaunchedEffect(reads, lists.backgroundReleased, activeAccount) {
        if (lists.backgroundReleased) account?.let { reads.read(activeAccount, it) }
    }
    // Settings, a page in place of the screen, opened from the side menu. Each opening starts on its first section.
    // Left from its sections goes to the menu, on Settings.
    val settings = remember(menu.settingsOpen) {
        if (!menu.settingsOpen) return@remember null
        SettingsState(
            store,
            scope,
            latestChoices,
            account,
            reads,
            viewer,
            readReported = { ServerPlaying.tvSound(context.applicationContext).reported },
            soundOutputChanges = soundOutputChanges(context),
            openTvSoundSettings = { openTvSoundSettings(context) },
            holdPresses = gate::close,
            onLeft = { rail.focus(MenuRow.Settings) },
        )
    }
    // The screen last composed. Presses can arrive after a tab is chosen and before its screen replaces this.
    val composed = remember { AtomicReference<Any>() }
    val navigation = ShellNavigation(
        menu, layers, focus, rail, tabs, search, settings, account, composed, standIn, gate, scope, openGate,
    )
    val screen = layers.playing ?: layers.page ?: search.takeIf { menu.searchOpen } ?: tabs.screenOn(menu.tab)
    SideEffect { composed.set(screen) }

    val back = ShellBack(menu, layers, focus, navigation, rail, tabs, search, settings, player)
    BackToRail(gate, rail, stays = back::stays, leavesRail = back::leavesRail) {
        rail.focusCurrent()
        true
    }

    val shownGrid = tabs.gridOn(menu.tab)?.takeIf { !menu.searchOpen }
    val shownPage = layers.page
    val ended = signInEnded != null && (playbackSignedOut || hasSignInEnded(lists, shownPage) || search.endedSignIn())
    if (ended) LaunchedEffect(Unit) { signInEnded() }
    OpenGateOnReturn(layers.playing ?: shownPage)
    BackOnTheProfileRow(focus.returnedToAccount, rail, focus::accountRowFocused)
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
    val setTitleWatched: suspend (String, Boolean) -> Loaded<Unit> = remember(lists) {
        { id, watched -> lists.setTitleWatched(id, watched) }
    }
    val sideMenuDim = remember { SideMenuDim() }
    LaunchedEffect(pictureMarks, settings != null, layers.playing != null, pictureLimit()) {
        if (settings == null && layers.playing == null && pictureLimit() == null) {
            pictureMarks.refreshContext()
        }
    }
    if (menu.tab == Tab.Home && !menu.searchOpen && shownPage == null && settings == null && shownFilm == null) {
        RequestHomePictureMarks(pictureMarks, lists, tabs.home?.headCard, pictureLimit())
    }
    // Left from a screen's leftmost item reaches the menu on the current row.
    CompositionLocalProvider(
        LocalRailEntry provides rail.requester(currentRow),
        LocalSetTitleWatched provides setTitleWatched,
        LocalSideMenuDim provides sideMenuDim,
        LocalPictureLimit provides pictureLimit,
        LocalPictureMarks provides pictureMarks,
    ) {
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
                        onBackToTitle = { request, reload -> layers.leavePlayerToTitle(request, reload) },
                        onChooseAnotherVersion = { request, choice -> layers.chooseAnotherVersion(request, choice) },
                        onPlayNext = layers::playNext,
                    )
                }
                return@Box
            }
            // The side menu on every screen but the player's, the current screen marked.
            val overPicture = shownPage == null && settings == null && !menu.searchOpen && when (menu.tab) {
                Tab.Home -> tabs.home?.showsPicture == true
                Tab.Films -> films?.showsPicture == true
                Tab.Shows -> shows?.showsPicture == true
            }
            val shownRail: @Composable (drawnWhenClosed: Boolean) -> Unit = { drawnWhenClosed ->
                Rail(
                    rail,
                    current = currentRow,
                    accountOpen = menu.whosWatchingOpen,
                    profile = account?.profiles?.railProfile(),
                    opening = { opening.value },
                    onSelect = navigation::select,
                    onRight = navigation::goRight,
                    drawnWhenClosed = drawnWhenClosed,
                    overPicture = overPicture,
                    dimmed = { drawnWhenClosed && sideMenuDim.active },
                )
            }
            // The whole screen moves aside while the menu is open. Who's watching? covers it, unread.
            val under = if (menu.whosWatchingOpen) Modifier.clearAndSetSemantics {} else Modifier
            Box(Modifier.fillMaxSize().then(under).pushedBy { opening.value }) {
                // A title's page, unless Settings is open over it, which it gives way to.
                if (shownPage != null && settings == null) {
                    val pageRail = PageRail(
                        hasFocus = { rail.hasFocus },
                        enter = rail::focusCurrent,
                        draw = { shownRail(false) },
                    )
                    val refreshShow: (String) -> Unit = remember(layers, scope, context) {
                        { id -> layers.refreshShowPage(id, scope, context) }
                    }
                    val episodeVersions: suspend (String) -> List<SampleVersion>? = remember(library) {
                        { episodeId -> withContext(Dispatchers.IO) { library.episodeVersions(episodeId) } }
                    }
                    CompositionLocalProvider(
                        LocalRefreshShow provides refreshShow,
                        LocalEpisodeVersions provides episodeVersions,
                    ) {
                        key(shownPage) {
                            TitlePage(shownPage, onRetry = layers::retryPage, onBack = layers::closePage, rail = pageRail)
                        }
                    }
                } else {
                    // Home and the grids each wrap themselves in TitleColoredFor synchronized with their own backdrop
                    // rest clock, so AppShell stays neutral here. Settings keeps the neutral ground too.
                    val subject: TitleSubject? = null
                    val shownHome = tabs.home?.takeIf { menu.tab == Tab.Home }
                    val covered = if (settings != null) Modifier.clearAndSetSemantics {} else Modifier
                    // While Settings or Who's watching? is open or closing, focus falling from it as it changes or
                    // closes never lands on the screen, which would take that for where the viewer left it; the profile's
                    // row takes it.
                    val keptFromAway = Modifier.focusProperties {
                        onEnter = { if (focus.away()) cancelFocusChange() }
                    }
                    TitleColored(subject) {
                        if (shownPage == null) Box(Modifier.fillMaxSize().then(covered)) {
                            if (menu.searchOpen) {
                                Box(Modifier.fillMaxSize().then(keptFromAway).focusGroup()) {
                                    SearchScreen(
                                        search,
                                        server,
                                        onLeft = { rail.focus(MenuRow.Search) },
                                        onOpen = { layers.openPage(it.id, it.title, it.titleKind()) },
                                        onFocused = openGate,
                                    )
                                }
                                return@Box
                            }
                            val tab = menu.tab
                            key(tab) {
                                val shown = remember { ShownScreen() }
                                val takesFocus = { focus.takesFocus(tab, shown) }
                                val loading = tabs.isLoading(tab)
                                val takesOver = loading != shown.hadPlaceholders && !rail.hasFocus && !focus.away()
                                LaunchedEffect(loading) { shown.loadingChanged(loading) }
                                CompositionLocalProvider(LocalTakesOver provides takesOver) {
                                    if (shownHome != null) {
                                        val continueActions = remember(lists) {
                                            ContinueCardActions(
                                                onMarkWatched = { titleId -> lists.setTitleWatched(titleId, watched = true) },
                                                onRemove = { titleId -> lists.removeFromContinueWatching(titleId) },
                                            )
                                        }
                                        HomeScreen(
                                            shownHome,
                                            layers::openPage,
                                            layers::play,
                                            takesFocus,
                                            lists.continueRetry(),
                                            continueActions,
                                            onVisiblePicturesReady = lists::releaseBackground,
                                        )
                                        return@CompositionLocalProvider
                                    }
                                    if (tab == Tab.Home && loading) {
                                        HomeLoading(standIn, takesFocus)
                                        return@CompositionLocalProvider
                                    }
                                    val gridEdgeToEdge = (tab == Tab.Films || tab == Tab.Shows) && (loading || shownGrid != null)
                                    Box(
                                        Modifier
                                            .fillMaxSize()
                                            .then(if (gridEdgeToEdge) Modifier else Modifier.padding(top = Tokens.sysSpaceInsetY.tvDp))
                                            .then(keptFromAway)
                                            .focusGroup(),
                                    ) {
                                        TabScreen(
                                            tab,
                                            shownGrid,
                                            tabs.listOn(tab),
                                            standIn,
                                            server,
                                            layers::openPage,
                                            onRetry = { tabs.retry(tab) },
                                            takesFocus = takesFocus,
                                            onRest = focus::restOnRail,
                                            hasGenres = tabs.hasGenres(tab),
                                        )
                                    }
                                }
                            }
                        }
                        settings?.let { SettingsPage(it, latestChoices, account) }
                        shownRail(true)
                    }
                    if (shownGrid != null && shownPage == null && settings == null) key(shownGrid) { PillMenus(shownGrid) }
                }
            }
            if (menu.whosWatchingOpen) account?.whosWatching?.invoke()
        }
    }
}

// A grid, or where a tab has none, its titles loading, a problem, or none. `standIn` is what takes focus in place of
// titles; `takesFocus` says whether what is drawn takes focus as it comes, and `onRest` puts it on the rail where
// nothing on the screen can.
@Composable
private fun TabScreen(
    tab: Tab,
    grid: GridState?,
    list: Loaded<*>,
    standIn: FocusRequester,
    server: String?,
    onOpen: (id: String, name: String, kind: TitleKind?) -> Unit,
    onRetry: () -> Unit,
    takesFocus: () -> Boolean,
    onRest: () -> Unit,
    hasGenres: Boolean,
) {
    if (grid == null) {
        ListState(tab, list, standIn, server, onRetry, onRest, takesFocus, hasGenres)
        return
    }
    key(grid) { GridScreen(grid, onOpen, takesFocus, server) }
}

// Requests Home's unconverted picture marks in priority order: Continue watching first, then Recently added and
// the fallback lead, then any genre rows loaded beneath.
@Composable
private fun RequestHomePictureMarks(
    marks: PictureMarks,
    lists: LibraryLists,
    headCard: SampleCard?,
    limit: PictureLimit?,
) {
    val visitTried = remember(marks) { mutableSetOf<String>() }
    LaunchedEffect(marks, lists.continuing, lists.home, lists.genreRows, headCard, marks.contextVersion, limit) {
        if (limit != null) return@LaunchedEffect
        val cwIds = lists.continuing.readyValue().orEmpty().mapNotNull(::pictureMarkIdOf)
        if (cwIds.isNotEmpty()) marks.request(cwIds, visitTried)
        val homeIds = buildList {
            headCard?.let(::pictureMarkIdOf)?.let(::add)
            lists.home.readyValue().orEmpty().flatMap { it.cards }.mapNotNull(::pictureMarkIdOf).let(::addAll)
        }
        if (homeIds.isNotEmpty()) marks.request(homeIds, visitTried)
        val genreIds = lists.genreRows.flatMap { it.cards }.mapNotNull(::pictureMarkIdOf)
        if (genreIds.isNotEmpty()) marks.request(genreIds, visitTried)
    }
}
