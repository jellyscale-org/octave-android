package dev.octave.tv.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import dev.octave.contract.KEPT_NOT_DELIVERED
import dev.octave.contract.KEPT_USED
import dev.octave.contract.Track
import dev.octave.contract.WISH_NOT_NEEDED
import dev.octave.contract.WISH_SHOWN
import dev.octave.playback.PickedSubtitle
import dev.octave.playback.PlaybackState
import dev.octave.playback.PlayerPoint
import dev.octave.playback.StartedPlayback
import dev.octave.playback.TrackPick
import dev.octave.playback.placed
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.player.SubtitleChoice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

// How long a picture subtitle whose playback has ended waits for the new one: as long as for any missing answer.
private const val RESTART_WAIT_MS = 10_000L

// Audio, subtitle, signs, and picture-subtitle coordination for one ServerFeed viewing.
internal class ServerFeedTracks(
    private val request: PlayRequest,
    private val controls: PlayerControls,
    private val viewing: ServerViewing,
    private val keeper: ChoiceKeeper,
    client: OkHttpClient?,
    private val readTvSound: () -> TvSound,
    private val isFront: () -> Boolean,
    private val isRestarting: () -> Boolean,
    private val currentPlaying: () -> StartedPlayback?,
    private val point: (paused: Boolean) -> PlayerPoint,
    private val onChanged: (paused: Boolean) -> Unit,
) {
    // For the Audio column: the title's audio tracks, the pick a new Play is on its way with, whether it has waited
    // long enough to say "Loading", and the track last picked that the server couldn't send. The title's subtitle
    // tracks are kept with them.
    private var titleTracks by mutableStateOf<TitleTracks?>(null)
    private var pendingAudio by mutableStateOf<String?>(null)
    private var pendingAudioLate = false
    private var audioPicksInFlight = 0
    private var refusedAudio: String? = null

    // The tracks picked, now or for an earlier play, that couldn't play on this TV. A new Play doesn't change that: each
    // stays until the viewer leaves the film, or chooses it again.
    private var failedAudio = emptySet<String>()

    // The track that played when the viewer picked another for a new Play: the film goes back to it, once, if the pick
    // can't play. A new Play that no pick asked for forgets it. Then the pick it goes back from, or the kept sound
    // that wasn't sent, said once the film plays.
    private var audioBefore: String? = null
    private var leftAudio: String? = null

    // The track picked for a new Play, kept for the next play of the film or show once it plays.
    private var audioToKeep: String? = null

    // The viewer switched tracks inside the file of the playback playing, so its Play answer no longer says what plays.
    private var switchedAudio = false

    // For the Subtitles column: the pick a new Play is on its way with, the last pick the server didn't play, and the
    // last that didn't load.
    private var pendingSubtitles by mutableStateOf<String?>(null)
    private var refusedSubtitles: String? = null
    private var notLoadedSubtitles: String? = null

    // Subtitles delivered beside the film, and the ones the server said it can't deliver in this play.
    private val pictures = PictureSubtitles(controls, client)
    private var unavailableSubtitles = emptySet<String>()
    private val notices = SubtitleNotices(controls)

    // The profile's languages this viewing has asked for, kept once a pick of the viewer's replaces them.
    private var askedAudioLanguage: String? = null
    private var askedSubtitleLanguage: String? = null
    private var subtitleNotNeeded: Boolean = false

    // The viewer picked subtitles or turned them off.
    private val subtitlesChosen get() = request.subtitlesOff || request.subtitleTrackId != null

    // What shows is the viewer's to say: a choice made, or one still on its way.
    private val viewerDecides get() = subtitlesChosen || pendingSubtitles != null

    // How this TV handles each sound format, for the notes before choosing; none until it is read.
    private var tvSound: TvSound? = null

    val unloaded: Boolean get() = titleTracks?.unloaded == true

    // The title's audio tracks are asked once, beside the first Play, never before it. What this TV does with sound is
    // asked with them, for the notes that say how a track plays before it is chosen.
    suspend fun lookUpSound() {
        lookUpTracks()
        tvSound = withContext(Dispatchers.IO) { readTvSound() }
        showAudio()
    }

    // The title's tracks, asked again at Try again. Until the answer comes, what shows stays as it is.
    suspend fun lookUpTracks(again: Boolean = false) {
        val found = titleTracks(viewing.title(again))
        controls.tracksLoaded(found.unloaded) {
            titleTracks = found
            showAudio()
            showSubtitles()
            showUnmetLanguages()
            sayWhatPlaysInstead(currentPlaying()?.selectedAudioTrackId)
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

    // Shows "Loading" on a picked audio track only after the patience wait, so quick answers never flash.
    suspend fun timePendingAudio() {
        snapshotFlow { pendingAudio }.collectLatest { id ->
            pendingAudioLate = false
            if (id == null) return@collectLatest
            delay(Tokens.sysMotionDurationPatience.toLong())
            pendingAudioLate = true
            showAudio()
        }
    }

    fun clearPendingAudio() {
        pendingAudio = null
        pendingAudioLate = false
        audioPicksInFlight = 0
    }

    // The viewer picked a track the player can't switch to itself: it plays in a new playback, from where they are.
    fun pickAudio(trackId: String) {
        if (pendingAudio != trackId) {
            pendingAudio = trackId
            pendingAudioLate = false
        }
        // A pick still on trial may never have played, so the track before it stays the one to go back to.
        if (audioBefore == null || !soundOnTrial()) audioBefore = playingAudio() ?: audioBefore
        refusedAudio = null
        failedAudio -= trackId
        audioToKeep = trackId
        askForAudio(trackId, point(controls.paused))
    }

    // The sound of the playback playing can't play on this TV. False where no pick of the viewer's brought it, no track
    // is known to have played before it, or it has played a while, so that the track is not to blame.
    fun goBackToSoundBefore(at: PlayerPoint): Boolean {
        if (!soundOnTrial()) return false
        // The track asked for, as the player lists none playing where it can't play it. After a switch inside the file the
        // player goes back itself.
        val failed = currentPlaying()?.takeIf { it.link.url == controls.playerLink && !switchedAudio }
            ?.selectedAudioTrackId ?: return false
        val before = audioBefore.takeIf { it != failed } ?: return false
        audioBefore = null
        audioToKeep = null
        keeper.takeBackSound()
        leftAudio = failed
        failedAudio += failed
        pendingAudio = before
        askForAudio(before, at)
        return true
    }

    private fun askForAudio(trackId: String, at: PlayerPoint) {
        audioPicksInFlight++
        showAudio()
        viewing.chooseAudio(trackId, at)
    }

    private fun soundOnTrial(): Boolean = controls.player?.soundOnTrial() == true

    private fun playingAudio(): String? =
        controls.serverAudio?.let { playingTrackId(it, controls.playerLink, controls.state.audioTracks) }

    // The viewer switched to a track inside the file playing.
    fun keepAudio(trackId: String) {
        clearPendingAudio()
        refusedAudio = null
        // Choosing it again tries it again.
        failedAudio -= trackId
        switchedAudio = true
        audioToKeep = null
        keeper.keep(TrackPick.Sound(trackId))
        showAudio()
        viewing.keepAudio(trackId, point(controls.paused))
    }

    // The player went back from a track switched to in the file to `playing`, which later Plays of this viewing ask
    // for: none where which track plays isn't known for sure. `failedId`: the track left, where it couldn't play here.
    fun audioLeft(failedId: String?, playing: String?) {
        if (failedId != null) {
            failedAudio += failedId
            keeper.takeBackSound()
            if (pendingAudio == failedId) clearPendingAudio()
        }
        // The Play answer no longer says what plays.
        switchedAudio = true
        showAudio()
        viewing.keepAudio(playing, point(controls.paused))
    }

    // The viewer picked a subtitle track that isn't in the file. One this playback delivers beside the film is read at
    // once; any other comes with a new Play, from where they are, and the film plays on meanwhile.
    fun pickSubtitles(trackId: String) {
        pictures.keepOnly(trackId)
        val offered = currentPlaying().takeUnless { isRestarting() }?.let { pictures.of(it, trackId) }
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
        keeper.keep(TrackPick.Subtitles(trackId))
        viewing.keepSubtitles(trackId)
    }

    // The viewer turned subtitles off: no Play, and none on a later Play of this viewing.
    fun subtitlesOff() {
        chosen(null)
        keeper.keep(TrackPick.SubtitlesOff)
        viewing.clearSubtitles()
    }

    // Hands the player the subtitle that shows beside the film, as it is read.
    suspend fun drawPictures() = pictures.draw()

    // Says over the film that a track has long been loading, unless it is one for signs that shows by itself. Whether it
    // is one isn't known before the title's tracks come, so until then nothing is said.
    suspend fun tellOfPictures() = pictures.tell(lines = notices::shows, slow = notices::stillLoading) { trackId ->
        request.subtitleTrackId == trackId || subtitleTrack(trackId)?.forced == false
    }

    // Reads it while the film is in front and nothing is on its way to replace it.
    suspend fun readPictures() = pictures.read(
        { isFront() && !isRestarting() && pendingSubtitles == null },
    ) { shown, end -> picturesEnded(shown.trackId, end) }

    fun audioRefused(trackId: String) {
        if (audioPicksInFlight > 0) audioPicksInFlight--
        if (pendingAudio == trackId || audioPicksInFlight == 0) clearPendingAudio()
        leftAudio = null
        if (audioToKeep == trackId) audioToKeep = null
        refusedAudio = trackId
        showAudio()
    }

    // What plays goes on with subtitles off; the picked row says the track isn't available. The viewer wants the pick
    // on its way, else the one kept, which a film starting again asks for too.
    fun subtitlesRefused(refusal: PlaybackState.SubtitlesRefused) {
        if (refusal.unavailable && isPictures(refusal.trackId)) unavailableSubtitles += refusal.trackId
        val wanted = pendingSubtitles ?: request.subtitleTrackId
        if (refusal.trackId != wanted) return showSubtitles()
        nothingShows(refused = refusal.trackId)
    }

    fun signsNotShown(refusal: PlaybackState.SignsNotShown) {
        if (viewerDecides) return
        if (refusal.unavailable && isPictures(refusal.trackId)) unavailableSubtitles += refusal.trackId
        refusedSubtitles = refusal.trackId
        showSubtitles()
        notices.notLoaded(refusal.trackId)
    }

    // Signs (or another automatic subtitle) that change with no new player: the sound changed inside the file. The
    // viewer may have chosen since this was said.
    fun signsChanged(signs: PickedSubtitle?) {
        val started = currentPlaying() ?: return
        if (viewerDecides) return
        controls.pictures = null
        controls.showInFile((signs as? PickedSubtitle.InFile)?.trackId)
        pictures.of(started, signs?.trackId)?.let(controls::showPictures)
        showSubtitles()
    }

    // A stream move changed what the server delivers: follow its subtitle when the viewer has not chosen or turned off.
    fun deliverySubtitleChanged(delivered: StartedPlayback, subtitleChanged: Boolean) {
        if (!subtitlesChosen && delivered.subtitleWishes?.language != null) {
            subtitleNotNeeded = delivered.subtitleWishes?.language == WISH_NOT_NEEDED
        }
        if (!subtitleChanged || viewerDecides) return
        val named = delivered.selectedSubtitleTrackId
        controls.pictures = null
        if (named == null) {
            controls.showInFile(null)
            return
        }
        controls.showInFile((delivered.subtitle as? PickedSubtitle.InFile)?.trackId)
        pictures.of(delivered, named)?.let(controls::showPictures)
    }

    // What the new playback shows of the pick, or of the profile's language: one read beside the film, or its track in
    // the file, which the controls switch to. Only a pick is kept with the player entry.
    fun subtitlesPlaying(started: StartedPlayback) {
        val named = started.selectedSubtitleTrackId
        val overtaken = started.subtitlePicked && pendingSubtitles == null && named != request.subtitleTrackId
        val arrived = named != null && pendingSubtitles == named
        if (pendingSubtitles == named) pendingSubtitles = null
        val chosenSince = subtitlesChosen
        val wanted = if (chosenSince && (overtaken || !started.subtitlePicked)) request.subtitleTrackId else named
        val before = controls.pictures?.trackId
        controls.pictures = null
        pictures.of(started, wanted)?.let(controls::showPictures)
        if (pendingSubtitles != null) return
        if (wanted != null && wanted == before && wanted != named && controls.pictures == null) {
            viewing.clearSubtitles()
            return nothingShows(notLoaded = wanted)
        }
        if (named == null) {
            if (!chosenSince) controls.pickedSubtitles = null
            return
        }
        if (overtaken) return
        val subtitle = started.subtitle
        if (subtitle == null) {
            if (!started.subtitlePicked && (started.subtitleWishes?.signs == WISH_SHOWN || isSigns(named))) {
                return signsNotLoaded(named)
            }
            viewing.clearSubtitles()
            return nothingShows(notLoaded = named)
        }
        if (!started.subtitlePicked && chosenSince) return
        if (started.subtitlePicked) {
            request.subtitleTrackId = named
            request.subtitlesOff = false
            if (arrived) keeper.keep(TrackPick.Subtitles(named))
        }
        controls.pickedSubtitles = (subtitle as? PickedSubtitle.InFile)?.trackId
    }

    fun onPlay(started: StartedPlayback) {
        switchedAudio = false
        noteKeptSound(started)
        if (audioPicksInFlight == 0) audioBefore = null
        if (audioPicksInFlight > 0) audioPicksInFlight--
        if (pendingAudio == started.selectedAudioTrackId || audioPicksInFlight == 0) clearPendingAudio()
        askedAudioLanguage = started.askedAudioLanguage ?: askedAudioLanguage
        if (started.askedSubtitleLanguage != null) {
            askedSubtitleLanguage = started.askedSubtitleLanguage
            subtitleNotNeeded = started.subtitleWishes?.language == WISH_NOT_NEEDED
        } else if (!subtitlesChosen) {
            askedSubtitleLanguage = null
            subtitleNotNeeded = false
        }
        // Every Play of this viewing asks for the pick the session holds, and the answer names it.
        controls.pickedAudio = started.selectedAudioTrackId
        audioToKeep?.takeIf { it == started.selectedAudioTrackId }?.let {
            audioToKeep = null
            keeper.keep(TrackPick.Sound(it))
        }
        showAudio()
        sayWhatPlaysInstead(started.selectedAudioTrackId)
        controls.keptInUse.played(started.keptChoice)
        sayKeptSubtitlesAreMissing(started)
        showSubtitles()
        showUnmetLanguages()
    }

    // The film has the kept sound, and the server can't send it in this play: said once, and on its row. It stays kept.
    private fun noteKeptSound(started: StartedPlayback) {
        val kept = started.keptChoice ?: return
        if (kept.audio == KEPT_USED) started.selectedAudioTrackId?.let { failedAudio -= it }
        if (kept.audio != KEPT_NOT_DELIVERED || pendingAudio != null) return
        val missing = kept.audioTrackId?.takeUnless { it in failedAudio } ?: return
        failedAudio += missing
        leftAudio = missing
    }

    // It names the tracks, so it waits for the title's.
    private fun sayWhatPlaysInstead(playing: String?) {
        val audio = controls.serverAudio ?: return
        val left = leftAudio ?: return
        leftAudio = null
        controls.fellBack = audioFallback(audio, audio.tracks.firstOrNull { it.id == left }, playing)
    }

    // The film has the kept subtitles, and the server can't send them now. They stay kept, and what shows in their place
    // goes on.
    private fun sayKeptSubtitlesAreMissing(started: StartedPlayback) {
        val shows = started.subtitle?.trackId
        if (shows != null && shows == notLoadedSubtitles) notLoadedSubtitles = null
        val kept = started.keptChoice?.takeIf { it.subtitles == KEPT_NOT_DELIVERED }?.subtitleTrackId ?: return
        if (viewerDecides) return
        notLoadedSubtitles = kept
        notices.notLoaded(kept, insteadId = shows)
    }

    // Chosen inside the file while this playback was asked for, which has no such file: a new Play brings it.
    fun askForTrackLeftInFile(started: StartedPlayback) {
        if (!isFront() || pendingSubtitles != null) return
        val chosen = controls.pickedSubtitles ?: return
        if (chosen != request.subtitleTrackId || chosen == started.selectedSubtitleTrackId) return
        if (ServerSubtitles(emptyList(), started).inFile(chosen)) return
        pickSubtitles(chosen)
    }

    fun showAudio() {
        controls.serverAudio = projectServerAudio(
            started = currentPlaying(),
            titleTracks = titleTracks,
            refusedAudio = refusedAudio,
            restarting = isRestarting(),
            tvSound = tvSound,
            switchedAudio = switchedAudio,
            failedAudio = failedAudio,
            loadingAudio = if (pendingAudioLate) pendingAudio else null,
        )
        showPlaybackInfo()
    }

    fun showSubtitles() {
        controls.serverSubtitles = projectServerSubtitles(
            started = currentPlaying(),
            titleTracks = titleTracks,
            pendingSubtitles = pendingSubtitles,
            refusedSubtitles = refusedSubtitles,
            notLoadedSubtitles = notLoadedSubtitles,
            pictures = controls.pictures,
            unavailableSubtitles = unavailableSubtitles,
            restarting = isRestarting(),
        )
        showPlaybackInfo()
    }

    fun showUnmetLanguages() {
        val started = currentPlaying() ?: return
        val tracks = titleTracks ?: return
        controls.unmetLanguages =
            unmetLanguages(started, tracks, askedAudioLanguage, askedSubtitleLanguage, subtitleNotNeeded)
                .copy(kind = request.kind)
    }

    private fun showPlaybackInfo() {
        controls.serverPlayback = projectPlaybackInfo(
            started = currentPlaying(),
            titleTracks = titleTracks,
            tvSound = tvSound,
            switchedAudio = switchedAudio,
            pictures = controls.pictures,
            restarting = isRestarting(),
        )
        showChapters()
    }

    // The version playing says which. While a new playback is on its way, the ones before it stay.
    private fun showChapters() {
        val started = currentPlaying() ?: return
        controls.chapters = started.placed(titleTracks?.chapters?.get(started.versionId).orEmpty())
    }

    // The choice that shows now is kept with the player entry; a pick on its way and any note go.
    private fun chosen(trackId: String?) {
        request.subtitleTrackId = trackId
        request.subtitlesOff = trackId == null
        pendingSubtitles = null
        refusedSubtitles = null
        notLoadedSubtitles = null
        controls.pictures = null
        pictures.keepOnly(trackId)
        showSubtitles()
    }

    private suspend fun picturesEnded(trackId: String, end: PicturesEnd) {
        if (end == PicturesEnd.PlaybackEnded) {
            onChanged(controls.paused)
            delay(RESTART_WAIT_MS)
        }
        if (end == PicturesEnd.Unavailable) unavailableSubtitles += trackId
        if (isSigns(trackId)) return signsNotLoaded(trackId)
        viewing.clearSubtitles()
        nothingShows(notLoaded = trackId)
    }

    private fun isSigns(trackId: String): Boolean =
        request.subtitleTrackId != trackId && subtitleTrack(trackId)?.forced == true

    // Signs that show by themselves fail without turning subtitles off: another sound still brings its own.
    private fun signsNotLoaded(trackId: String) {
        viewing.leaveOutSigns(trackId)
        controls.pictures = null
        pictures.keepOnly(null)
        notLoadedSubtitles = trackId
        showSubtitles()
        notices.notLoaded(trackId)
    }

    private fun isPictures(trackId: String): Boolean = subtitleTrack(trackId)?.text == false

    private fun subtitleTrack(trackId: String): Track? =
        titleTracks?.allSubtitles?.values?.firstNotNullOfOrNull { tracks -> tracks.firstOrNull { it.id == trackId } }

    // Nothing shows now, so the check is on Off, and the pick's row says why: the server didn't play it, or it didn't
    // load. Choosing it again asks again.
    private fun nothingShows(refused: String? = null, notLoaded: String? = null) {
        chosen(null)
        refusedSubtitles = refused
        notLoadedSubtitles = notLoaded
        controls.pickedSubtitles = null
        controls.player?.selectSubtitles(SubtitleChoice.Off)
        showSubtitles()
        (refused ?: notLoaded)?.let(notices::notLoaded)
    }
}
