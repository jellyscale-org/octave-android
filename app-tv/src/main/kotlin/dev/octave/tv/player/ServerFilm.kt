package dev.octave.tv.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleStartEffect
import dev.octave.contract.Action
import dev.octave.contract.DeviceStatement
import dev.octave.contract.Track
import dev.octave.playback.PickedSubtitle
import dev.octave.playback.PictureLimit
import dev.octave.playback.PlaybackState
import dev.octave.playback.StartedPlayback
import dev.octave.playback.PlayerPoint
import dev.octave.player.PlayerFailure
import dev.octave.player.PlayerPhase
import dev.octave.player.PlayerState
import dev.octave.player.SubtitleChoice
import dev.octave.player.SubtitleText
import dev.octave.session.serverClient
import dev.octave.tv.library.GENERAL_REASON
import dev.octave.tv.library.Loaded
import dev.octave.tv.settings.KeptSettings
import dev.octave.tv.signin.shownAddress
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

// How often the session is asked whether a report is due; a bad Play answer cannot ask for faster than this
// deliberate one-second engineering minimum. Playback sends reports at the cadence Play asks for.
private const val TICK_MS = 1_000L

// How long a picture subtitle whose playback has ended waits for the new one: as long as for any missing answer.
private const val RESTART_WAIT_MS = 10_000L

// A title's own film from the signed-in server, as the Playback library says it plays: its link loaded into the
// player, and reports as the binding gate asks. The library is asked about once a second, in front and hidden,
// whether a report is due; it reports at once when the viewer pauses, plays or moves, when Octave is put away and
// when it comes back; and a last time as the viewer leaves, before the playback ends.
internal class ServerFeed(
    private val request: PlayRequest,
    private val source: PlaySource.Server,
    private val controls: PlayerControls,
    private val device: () -> DeviceStatement,
    private val readTvSound: () -> TvSound,
    private val failed: FailedPaths,
    pictureLimit: () -> PictureLimit? = { null },
) : FilmFeed {
    override var link by mutableStateOf<FilmLink?>(null)
        private set

    // The server said the TV must sign in again.
    var signInEnded by mutableStateOf(false)
        private set

    // What failed on this TV is kept for the server the viewing is with, and every Play of the viewing states it.
    private val serverUrl = source.signIns.active.value?.server?.url

    private val viewing = ServerViewing(
        source,
        request.positionMs,
        request.subtitleTrackId,
        request.subtitlesOff,
        request.limitOff,
        pictureLimit,
    ) { failed.stated(serverUrl, device()) }

    override val address: String? = viewing.server?.let(::shownAddress)

    // The film waited past its bound and stopped: what the server says is not for the screen until Try again.
    private var halted = false

    // Where a change of limit was made from, until the film it asked for plays.
    private var relimitedAt: PlayerPoint? = null

    // Session's client for the server's media links: it sends no credential, reaches only the server's origin and
    // follows no redirect.
    private val client: OkHttpClient? = viewing.server?.let(::serverClient)

    // Whether the viewer has seen the film start, whether Octave is in front, and whether it has been before.
    private var begun = false
    private var front by mutableStateOf(false)
    private var inFrontBefore = false

    // For the Audio column: the title's audio tracks, where Play takes a pick, the playback playing, and the track last
    // picked that the server couldn't send. The title's subtitle tracks are kept with them, where Play takes a pick.
    private var titleTracks by mutableStateOf<TitleTracks?>(null)
    private var playing: StartedPlayback? = null
    private var refusedAudio: String? = null

    // The tracks switched to in the file that couldn't play on this TV. A new Play doesn't change that: each stays until
    // the viewer leaves the film, or chooses it again.
    private var failedAudio = emptySet<String>()

    // The viewer switched tracks inside the file of the playback playing, so its Play answer no longer says what plays.
    private var switchedAudio = false

    // For the Subtitles column: the pick a new Play is on its way with, the last pick the server didn't play, the last
    // whose text didn't load, and the pick whose text the player of the playback playing was handed.
    private var pendingSubtitles by mutableStateOf<String?>(null)
    private var refusedSubtitles: String? = null
    private var notLoadedSubtitles: String? = null
    private var textSubtitles: String? = null

    // Picture subtitles delivered beside the film, and the ones the server said it can't deliver in this play.
    private val pictures = PictureSubtitles(controls, client)
    private var unavailableSubtitles = emptySet<String>()
    private val notices = SubtitleNotices(controls)

    // The profile's languages this viewing has asked for, kept once a pick of the viewer's replaces them.
    private var askedAudioLanguage: String? = null
    private var askedSubtitleLanguage: String? = null

    // The viewer picked subtitles or turned them off.
    private val subtitlesChosen get() = request.subtitlesOff || request.subtitleTrackId != null

    // The text loaded for a playback before it took over, by its link, so it is asked for once.
    private var readyText: Pair<String, LoadedText>? = null

    // The server ended the playback and a new one is asked: no track is known to play until it comes.
    private var restarting by mutableStateOf(false)

    // How this TV handles each sound format, for the notes before choosing; none until it is read.
    private var tvSound: TvSound? = null

    fun start() = viewing.start()

    // The title's audio tracks are asked once, beside the first Play, never before it. What this TV does with sound is
    // asked with them, for the notes that say how a track plays before it is chosen.
    suspend fun lookUpSound() {
        lookUpTracks()
        tvSound = withContext(Dispatchers.IO) { readTvSound() }
        showAudio()
    }

    // The title's tracks, asked again at Try again. Until the answer comes, what shows stays as it is.
    suspend fun lookUpTracks() {
        val found = withContext(Dispatchers.IO) { titleTracks(source.signIns, source.titleId) }
        controls.tracksLoaded(found.unloaded) {
            titleTracks = found
            showAudio()
            showSubtitles()
            showUnmetLanguages()
        }
    }

    // A sound system switched on or off: what this TV does with sound is read again, and the notes with it, as they
    // follow what the player actually does.
    suspend fun followSoundOutput() {
        snapshotFlow { controls.state.soundOutputChanges }.drop(1).collect {
            tvSound = withContext(Dispatchers.IO) { readTvSound() }
            showAudio()
        }
    }

    // The viewer picked a track the player can't switch to itself: it plays in a new playback, from where they are.
    fun pickAudio(trackId: String) {
        refusedAudio = null
        failedAudio -= trackId
        showAudio()
        viewing.chooseAudio(trackId, point(controls.paused))
    }

    // The viewer switched to a track inside the file playing.
    fun keepAudio(trackId: String) {
        refusedAudio = null
        // Choosing it again tries it again.
        failedAudio -= trackId
        switchedAudio = true
        showAudio()
        viewing.keepAudio(trackId)
    }

    // The player went back from a track switched to in the file to `playing`, which later Plays of this viewing ask
    // for: none where which track plays isn't known for sure. `failedId`: the track left, where it couldn't play here.
    fun audioLeft(failedId: String?, playing: String?) {
        if (failedId != null) failedAudio += failedId
        // The Play answer no longer says what plays.
        switchedAudio = true
        showAudio()
        viewing.keepAudio(playing)
    }

    // The viewer picked a subtitle track that isn't in the file. One this playback delivers as pictures shows at once;
    // any other comes with a new Play, from where they are, and the film plays on meanwhile.
    fun pickSubtitles(trackId: String) {
        val offered = playing.takeUnless { restarting }?.let { pictures.of(it, trackId) }
        if (offered != null) {
            keepSubtitles(trackId)
            controls.showPictures(offered)
            return showSubtitles()
        }
        pendingSubtitles = trackId
        refusedSubtitles = null
        notLoadedSubtitles = null
        showSubtitles()
        viewing.chooseSubtitles(trackId, point(controls.paused))
    }

    // The viewer switched to a subtitle track inside the file playing.
    fun keepSubtitles(trackId: String) {
        chosen(trackId)
        viewing.keepSubtitles(trackId)
    }

    // The viewer turned subtitles off: no Play, and none on a later Play of this viewing.
    fun subtitlesOff() {
        chosen(null)
        viewing.clearSubtitles()
    }

    // The choice that shows now is kept with the player entry; a pick on its way and any note go.
    private fun chosen(trackId: String?) {
        request.subtitleTrackId = trackId
        request.subtitlesOff = trackId == null
        pendingSubtitles = null
        refusedSubtitles = null
        notLoadedSubtitles = null
        controls.pictures = null
        showSubtitles()
    }

    // Hands the player the picture subtitle that shows, as it is read.
    suspend fun drawPictures() = pictures.draw()

    // Says over the film that a track has long been loading, unless it is one for signs that shows by itself. Whether it
    // is one isn't known before the title's tracks come, so until then nothing is said.
    suspend fun tellOfPictures() = pictures.tell(lines = notices::shows, slow = notices::stillLoading) { trackId ->
        request.subtitleTrackId == trackId || subtitleTrack(trackId)?.forced == false
    }

    // Reads it while the film is in front and nothing is on its way to replace it.
    suspend fun readPictures() =
        pictures.read({ front && !restarting && pendingSubtitles == null }) { shown, end -> picturesEnded(shown.trackId, end) }

    // The film plays on with subtitles off, and the row says why. Where the playback has ended, the session is told to
    // ask, and the new playback brings the subtitle; only if none comes has the track failed.
    private suspend fun picturesEnded(trackId: String, end: PicturesEnd) {
        if (end == PicturesEnd.PlaybackEnded) {
            changed(controls.paused)
            delay(RESTART_WAIT_MS)
        }
        if (end == PicturesEnd.Unavailable) unavailableSubtitles += trackId
        viewing.clearSubtitles()
        nothingShows(notLoaded = trackId)
    }

    // Follows what the server says plays, on the screen's own thread. A playback still loading its subtitle before
    // the player opens is overtaken by whatever the server says next, so one it has since ended never reaches the
    // player. Every other state is heard to its end, in order.
    suspend fun follow() = coroutineScope {
        var starting: Job? = null
        for (state in viewing.states) {
            // A warning changes nothing about the film, so it never overtakes one still opening.
            if (state !is PlaybackState.EndsSoon) starting?.cancel()
            // Undispatched, so a state that doesn't wait is heard before the next one is taken.
            if (state is PlaybackState.Playing) {
                starting = launch(start = CoroutineStart.UNDISPATCHED) { heard(state) }
            } else {
                heard(state)
            }
        }
    }

    fun stop() {
        val last = point(paused = true)
        viewing.stop(last.positionMs, last.link)
    }

    // Hidden, the player is gone, so the place is the last one the session was given; the report still says paused.
    // While a change of limit is on its way there is no player, so whether the film is paused is what was read before.
    fun tick() = viewing.tick(point(paused = !front || relimitedAt?.paused ?: controls.paused))

    // The viewer paused, played or moved: `paused` is what they asked for, which the player's state may not show yet.
    fun changed(paused: Boolean) = viewing.changed(point(paused))

    // Put away, the player is let go, so the film is paused where it was.
    fun putAway() {
        front = false
        viewing.putAway()
        viewing.changed(point(paused = true))
    }

    // Back in front, the film waits paused; the server hears at once, and says if it ended the playback meanwhile.
    fun inFront() {
        viewing.comeBack()
        if (inFrontBefore) viewing.changed(point(paused = true))
        inFrontBefore = true
        front = true
        // A playback taken while Octave was put away asked for no new one then.
        playing.takeUnless { restarting }?.let(::askForTrackLeftInFile)
    }

    // The player stopped with an error; the session says whether it was a confirmed failure of the picture's decoder.
    fun playerFailed() =
        viewing.playerFailed(point(paused = true), onPicture = controls.state.failure == PlayerFailure.PICTURE_DECODER_FAILED)

    // The picture of the playback playing showed its first frame, so the way it was sent works: a failure kept for that
    // version and way is forgotten. The player may still hold the playback before, so its link has to be this one's.
    fun picturePlays() {
        val started = playing ?: return
        val url = serverUrl ?: return
        if (controls.playerLink != started.link.url) return
        failed.played(url, started.versionId, started.how.picture.sent)
    }

    // A sample bound to the link of the player it was read from, so the session drops it once a new playback has
    // replaced that player's. A new link can be heard before the screen replaces the player, so it is never the
    // link heard last.
    private fun point(paused: Boolean) = PlayerPoint(positionMs(), paused, controls.playerLink)

    override fun tryAgain() {
        halted = false
        drop()
        viewing.retry(paused = false)
    }

    override fun playWithoutLimit() {
        request.limitOff = true
        viewing.playWithoutLimit()
    }

    // The film starts again under the limit just saved, from where it was, unless it already plays under it.
    override fun relimit(limit: PictureLimit?) {
        val current = playing
        if (current != null && current.limit == limit) return
        request.limitOff = false
        halted = false
        // A change made while the last one is on its way starts from the same place.
        val at = relimitedAt ?: point(paused = current != null && controls.paused)
        relimitedAt = at
        controls.startsAgainPaused = at.paused
        drop()
        viewing.relimit(at)
    }

    override fun stopHere() {
        val last = point(paused = true)
        halted = true
        drop()
        viewing.stopHere(last)
    }

    private fun positionMs(): Long? = controls.player?.positionMs() ?: request.positionMs

    private suspend fun heard(state: PlaybackState) {
        if (halted) return
        when (state) {
            PlaybackState.Starting -> drop()
            PlaybackState.Restarting -> {
                restarting = true
                showAudio()
                showSubtitles()
            }
            is PlaybackState.Playing -> {
                relimitedAt = null
                play(state)
            }
            is PlaybackState.Refused -> refused(state)
            is PlaybackState.LimitNotMet -> {
                drop()
                controls.unplayable = Unplayable.OverLimit(state.limit, state.largerPicked, state.filmWidth)
            }
            is PlaybackState.EndsSoon -> controls.endsSoon = state.coming
            is PlaybackState.ConversionStopped -> {
                drop()
                controls.unplayable = Unplayable.ConversionStopped(address, state.placeMs)
            }
            // What plays goes on; the picked row says the track isn't available.
            is PlaybackState.AudioRefused -> {
                refusedAudio = state.trackId
                showAudio()
            }
            is PlaybackState.SubtitlesRefused -> subtitlesRefused(state)
            is PlaybackState.SubtitlesReady -> subtitlesReady(state.playback)
            // A delivery this release does not know: the general words, with Back, and no claim about this device.
            PlaybackState.UnknownDelivery -> {
                drop()
                controls.unplayable = Unplayable.Refused(Loaded.Problem(GENERAL_REASON, Action.CHOOSE_ANOTHER))
            }
            PlaybackState.Failed -> couldNotPlay()
            is PlaybackState.PictureFailed -> {
                holdAgainstDevice(state)
                couldNotPlay()
            }
        }
    }

    // What plays goes on with subtitles off; the picked row says the track isn't available. The viewer wants the pick on its
    // way, else the one kept, which a film starting again asks for too. The refusal of any other track, one they have
    // since left, changes nothing that shows.
    private fun subtitlesRefused(refusal: PlaybackState.SubtitlesRefused) {
        if (refusal.unavailable && isPictures(refusal.trackId)) unavailableSubtitles += refusal.trackId
        val wanted = pendingSubtitles ?: request.subtitleTrackId
        if (refusal.trackId != wanted) return showSubtitles()
        nothingShows(refused = refusal.trackId)
    }

    private fun isPictures(trackId: String): Boolean = subtitleTrack(trackId)?.text == false

    private fun subtitleTrack(trackId: String): Track? =
        titleTracks?.allSubtitles?.values?.firstNotNullOfOrNull { tracks -> tracks.firstOrNull { it.id == trackId } }

    private fun couldNotPlay() {
        drop()
        controls.unplayable = Unplayable.OnThisDevice
    }

    // Kept before Try again can show, so the Play it sends already states it. Reading the entry may ask the server and
    // reading the device is slow, so both are off the main thread.
    private suspend fun holdAgainstDevice(failure: PlaybackState.PictureFailed) {
        val url = serverUrl ?: return
        withContext(Dispatchers.IO) {
            val entry = failedPictureEntry(source.signIns, failure.versionId, failure.picture) ?: return@withContext
            failed.failed(url, entry, device())
        }
    }

    // A new playback with a subtitle to load, after a subtitle pick, an audio pick or the server ending the one before:
    // its text loads while the player showing goes on, then it takes over from where the film is then, so what shows
    // stays until the new one is ready. One that Off or another pick has overtaken since, the session doesn't take.
    private suspend fun subtitlesReady(next: StartedPlayback) {
        val trackId = next.selectedSubtitleTrackId ?: return
        val text = loadText(next)
        if (halted) return
        // A subtitle pick is undone when its text doesn't load, with subtitles off. The session then drops a playback
        // asked for the pick alone, so the one playing goes on; one held for anything else still takes over.
        if (text == null && next.subtitle is PickedSubtitle.Text && pendingSubtitles == trackId) {
            viewing.clearSubtitles()
            nothingShows(notLoaded = trackId)
        }
        readyText = text?.let { next.link.url to it }
        // A change of limit has let the player go, so whether the film was paused is what was read before it did.
        viewing.takeOver(next.link.url, point(relimitedAt?.paused ?: controls.paused))
    }

    // The picked subtitle's text, read off the main thread; none for a pick in the file, or text that didn't load.
    private suspend fun loadText(playback: StartedPlayback): LoadedText? {
        val subtitle = playback.subtitle as? PickedSubtitle.Text ?: return null
        val reader = client ?: return null
        val text = withContext(Dispatchers.IO) { subtitleText(reader, subtitle, ServerPlaying.subtitleWaitMs) } ?: return null
        return LoadedText(subtitle.trackId, SubtitleText(text, subtitle.shiftMs))
    }

    // The film isn't given up on while only the subtitle's text is awaited: its load has a bound of its own.
    private suspend fun awaitingSubtitle(load: suspend () -> LoadedText?): LoadedText? {
        controls.subtitleLoads += 1
        try {
            return load()
        } finally {
            controls.subtitleLoads -= 1
        }
    }

    // Nothing shows now, so the check is on Off, and the pick's row says why: the server didn't play it, or its text
    // didn't load. Choosing it again asks again.
    private fun nothingShows(refused: String? = null, notLoaded: String? = null) {
        chosen(null)
        refusedSubtitles = refused
        notLoadedSubtitles = notLoaded
        controls.pickedSubtitles = null
        controls.player?.selectSubtitles(SubtitleChoice.Off)
        showSubtitles()
        (refused ?: notLoaded)?.let(notices::notLoaded)
    }

    // What the new playback shows of the pick, or of the profile's language: its text, or its track in the file, which
    // the controls switch to. Only a pick is kept with the player entry.
    private fun subtitlesPlaying(started: StartedPlayback, text: LoadedText?) {
        val named = started.selectedSubtitleTrackId
        // The session hadn't yet heard the viewer's newer choice when it took this answer. A pick still on its way is left
        // to its own playback.
        val overtaken = started.subtitlePicked && pendingSubtitles == null && named != request.subtitleTrackId
        if (pendingSubtitles == named) pendingSubtitles = null
        textSubtitles = text?.trackId
        text?.let { notices.shows(it.trackId) }
        val chosenSince = subtitlesChosen
        // A track picked since Play was asked outranks the one its answer names.
        val wanted = if (chosenSince && (overtaken || !started.subtitlePicked)) request.subtitleTrackId else named
        val before = controls.pictures?.trackId
        controls.pictures = null
        pictures.of(started, wanted)?.let(controls::showPictures)
        // A newer pick is on its way, so nothing about this one is given up or said.
        if (pendingSubtitles != null) return
        // Pictures picked on the playback before, which this one doesn't deliver.
        if (wanted != null && wanted == before && wanted != named && controls.pictures == null) {
            viewing.clearSubtitles()
            return nothingShows(notLoaded = wanted)
        }
        if (named == null) {
            // What the profile's language showed in the playback before isn't this one's.
            if (!chosenSince) controls.pickedSubtitles = null
            return
        }
        if (overtaken) return
        val subtitle = started.subtitle
        if (subtitle == null || (subtitle is PickedSubtitle.Text && text == null)) {
            viewing.clearSubtitles()
            return nothingShows(notLoaded = named)
        }
        if (!started.subtitlePicked && chosenSince) return
        if (started.subtitlePicked) {
            request.subtitleTrackId = named
            request.subtitlesOff = false
        }
        controls.pickedSubtitles = (subtitle as? PickedSubtitle.InFile)?.trackId
    }

    // A new playback replaces the one before it, as after the server ended one while the viewer watched.
    private suspend fun play(state: PlaybackState.Playing) {
        val reader = client ?: return
        val started = state.playback
        val ready = readyText?.takeIf { it.first == started.link.url }?.second
        readyText = null
        // A playback that shows no subtitle, as one the viewer turned off while it loaded, takes no text.
        val text = (ready ?: awaitingSubtitle { loadText(started) }).takeIf { started.subtitle is PickedSubtitle.Text }
        if (halted) return
        subtitlesPlaying(started, text)
        if (!begun) controls.positionMs = started.playerStartMs
        begun = true
        playing = started
        restarting = false
        switchedAudio = false
        askedAudioLanguage = started.askedAudioLanguage ?: askedAudioLanguage
        // None asked for, with no choice of the viewer's in its place: the audio playing needs no subtitles.
        askedSubtitleLanguage = started.askedSubtitleLanguage ?: askedSubtitleLanguage.takeIf { subtitlesChosen }
        // Every Play of this viewing asks for the pick the session holds, and the answer names it.
        controls.pickedAudio = started.selectedAudioTrackId
        showAudio()
        showSubtitles()
        showUnmetLanguages()
        // With no player open, the new playback's start is the place, on its own clock. An open player keeps the place
        // until the screen replaces it.
        if (controls.player == null) {
            request.positionMs = started.playerStartMs
            controls.playerLink = started.link.url
        }
        link = FilmLink(started.link.url, reader, started.playerStartMs, state.startPaused, text)
        askForTrackLeftInFile(started)
    }

    // Chosen inside the file while this playback was asked for, which has no such file: a new Play brings it.
    private fun askForTrackLeftInFile(started: StartedPlayback) {
        if (!front || pendingSubtitles != null) return
        val chosen = controls.pickedSubtitles ?: return
        if (chosen != request.subtitleTrackId || chosen == started.selectedSubtitleTrackId) return
        if (ServerSubtitles(emptyList(), started).inFile(chosen)) return
        pickSubtitles(chosen)
    }

    private suspend fun refused(state: PlaybackState.Refused) {
        drop()
        if (state.action == Action.SIGN_IN) {
            signInEnded = true
            return
        }
        if (state.reason == MACHINES_TOO_SLOW) {
            val ready = request.readyVersionIds ?: if (request.versionChoiceOffered) {
                withContext(Dispatchers.IO) { titleReadyVersionIds(source.signIns, source.titleId) }
            } else {
                null
            }
            val tried = triedVersions(ready.orEmpty(), request.askedVersionId, request.triedVersionIds)
            val other = if (request.versionChoiceOffered) untriedVersion(ready.orEmpty(), tried) else null
            val current = request.askedVersionId ?: ready?.firstOrNull()
            controls.unplayable = Unplayable.TooSlow(address, tried, other, current)
            return
        }
        controls.unplayable = Unplayable.Refused(Loaded.Problem(state.reason, state.action), address)
    }

    // The picture stops: nothing plays until the server says what does.
    private fun drop() {
        link = null
        playing = null
        controls.pictures = null
        controls.endsSoon = false
        showAudio()
        showSubtitles()
        controls.state = PlayerState()
    }

    private fun showAudio() {
        val started = playing
        if (started == null) {
            controls.serverAudio = null
            showPlaybackInfo()
            return
        }
        val tracks = titleTracks?.audio?.get(started.versionId).orEmpty()
        controls.serverAudio = if (tracks.isEmpty()) {
            null
        } else {
            ServerAudio(tracks, started, refusedAudio, restarting, tvSound, switchedAudio, failedAudio)
        }
        showPlaybackInfo()
    }

    private fun showSubtitles() {
        val started = playing
        val tracks = started?.let { titleTracks?.subtitles?.get(it.versionId) }.orEmpty()
        if (started == null || tracks.isEmpty()) {
            controls.serverSubtitles = null
            showPlaybackInfo()
            return
        }
        controls.serverSubtitles = ServerSubtitles(
            tracks,
            started,
            pendingId = pendingSubtitles,
            refusedId = refusedSubtitles,
            notLoadedId = notLoadedSubtitles,
            textId = textSubtitles,
            pictures = controls.pictures,
            unavailableIds = unavailableSubtitles,
            restarting = restarting,
        )
        showPlaybackInfo()
    }

    private fun showUnmetLanguages() {
        val started = playing ?: return
        val tracks = titleTracks ?: return
        controls.unmetLanguages =
            unmetLanguages(started, tracks, askedAudioLanguage, askedSubtitleLanguage).copy(kind = request.kind)
    }

    private fun showPlaybackInfo() {
        val started = playing
        if (started == null) {
            controls.serverPlayback = null
            return
        }
        controls.serverPlayback = ServerPlaybackInfo(
            playback = started,
            tvSound = tvSound,
            audioTracks = titleTracks?.allAudio?.get(started.versionId).orEmpty(),
            subtitleTracks = titleTracks?.allSubtitles?.get(started.versionId).orEmpty(),
            versionPictures = titleTracks?.pictures.orEmpty(),
            switchedAudio = switchedAudio,
            textSubtitleId = textSubtitles,
            pictureSubtitleId = controls.pictures?.trackId,
            restarting = restarting,
            tracksPending = titleTracks == null,
            tracksFailed = titleTracks?.unloaded != null,
        )
    }
}

@Composable
internal fun serverFeed(
    request: PlayRequest,
    source: PlaySource.Server,
    controls: PlayerControls,
    onSignInEnded: () -> Unit,
): FilmFeed {
    val context = LocalContext.current.applicationContext
    val feed = remember(request) {
        ServerFeed(
            request,
            source,
            controls,
            { ServerPlaying.device(context) },
            { ServerPlaying.tvSound(context).decodingFor(controls.soundNotSent(), controls.soundChosen()) },
            ServerPlaying.failed,
            { KeptSettings.of(context).pictureLimitNow() },
        )
    }
    val signInEnded by rememberUpdatedState(onSignInEnded)
    DisposableEffect(feed) {
        controls.serverJudges = true
        controls.onMoved = feed::changed
        controls.onPickAudio = feed::pickAudio
        controls.onKeepAudio = feed::keepAudio
        controls.onAudioLeft = feed::audioLeft
        controls.onPickSubtitles = feed::pickSubtitles
        controls.onKeepSubtitles = feed::keepSubtitles
        controls.onSubtitlesOff = feed::subtitlesOff
        feed.start()
        onDispose { feed.stop() }
    }
    LaunchedEffect(feed) { feed.follow() }
    LaunchedEffect(feed) { feed.lookUpSound() }
    LaunchedEffect(feed, controls.tracksTries) {
        if (controls.tracksTries > 0) feed.lookUpTracks()
    }
    LaunchedEffect(feed) { feed.followSoundOutput() }
    LaunchedEffect(feed) { feed.drawPictures() }
    LaunchedEffect(feed) { feed.readPictures() }
    LaunchedEffect(feed) { feed.tellOfPictures() }
    LifecycleStartEffect(feed) {
        feed.inFront()
        onStopOrDispose {
            if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) feed.putAway()
        }
    }
    LaunchedEffect(feed) {
        while (true) {
            delay(TICK_MS)
            feed.tick()
        }
    }
    LaunchedEffect(feed, controls.state.phase) {
        if (controls.state.phase == PlayerPhase.FAILED) feed.playerFailed()
    }
    LaunchedEffect(feed, controls.state.firstFrameShown) {
        if (controls.state.firstFrameShown) feed.picturePlays()
    }
    LaunchedEffect(feed.signInEnded) {
        if (feed.signInEnded) signInEnded()
    }
    return feed
}
