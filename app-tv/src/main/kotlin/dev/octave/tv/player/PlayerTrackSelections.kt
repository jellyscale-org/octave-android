package dev.octave.tv.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import dev.octave.contract.Track
import dev.octave.player.AudioTrack
import dev.octave.player.PlayerState
import dev.octave.player.SoundOutput
import dev.octave.player.SubtitleChoice
import dev.octave.player.VideoPlayer
import java.util.Locale

private val DIRECTIONS = setOf(Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight)

// Audio and subtitle column state, row focus, and reconciliation between player tracks and server tracks.
internal class PlayerTrackSelections(
    private val viewer: Locale,
    private val unknownLanguage: String,
) {
    // The server's audio tracks for the Audio column; none for the test film, or before they come, when the column
    // lists the player's own tracks.
    var serverAudio by mutableStateOf<ServerAudio?>(null)
        private set

    // The server's subtitle tracks for the Subtitles column; none for the test film, or before they come, when the
    // column lists the player's own tracks.
    var serverSubtitles by mutableStateOf<ServerSubtitles?>(null)
        private set

    // The profile's languages the film playing has nothing in, each said under its column's heading.
    var unmetLanguages by mutableStateOf(UnmetLanguages())

    // The server's tracks didn't load: the message and Try again stand where the rows would be, until they do.
    var tracksUnloaded by mutableStateOf(false)
        private set

    // Counts each Try again, for the title's tracks to be asked for again.
    var tracksTries by mutableIntStateOf(0)
        private set

    // Counts each time the rows and Try again replace each other under focus, for focus to go to the row in use, or to
    // Try again, once they show.
    var rowsReplaced by mutableIntStateOf(0)
        private set

    // The server's audio track picked for this viewing, as it plays: switched to in the file, or the one the playback
    // was asked for. None until a pick plays, and none once the server plays its own choice again.
    var pickedAudio: String? = null

    // The pick a new player switches to in the file once it lists its tracks.
    private var wantedAudio: String? = null

    // A track the viewer picked for a new Play to bring, until a file that the player can't be switched to it in has
    // been answered with and it has been asked for once more.
    private var pickForNewPlay: String? = null

    // One of the player's own tracks, picked before the title's tracks came to say which of the server's it is.
    private var playersAudio: String? = null

    // The server's subtitle track in the file that shows for this viewing, which a new player switches to once it lists
    // its tracks.
    var pickedSubtitles: String? = null
    private var wantedSubtitles: String? = null

    // The subtitle that shows beside the film, text or pictures; none while no such track does.
    var pictures by mutableStateOf<ShownPictures?>(null)

    var column by mutableStateOf(TrackColumn.Subtitles)
        private set
    var row by mutableIntStateOf(0)
        private set

    // The viewer has pressed a direction since the panel opened, so focus is where they put it.
    private var viewerMoved = false

    private val rowRequesters = mutableMapOf<String, FocusRequester>()

    fun rowRequester(target: TrackRow): FocusRequester = rowRequesters.getOrPut(target.key) { FocusRequester() }

    fun setServerAudio(
        value: ServerAudio?,
        heard: PlayerState,
        playerLink: String?,
        player: VideoPlayer?,
        callbacks: PlayerControlCallbacks,
        onFellBack: (FellBack?) -> Unit,
    ) {
        serverAudio = value
        // Tracks that come after the player opened: the pick waiting for them is switched to now, before the viewer
        // can switch, never by the state that follows their switch.
        keepPlayersAudio(heard, playerLink, callbacks, onFellBack)
        selectWantedAudio(heard, playerLink, player, callbacks)
    }

    fun setServerSubtitles(value: ServerSubtitles?, heard: PlayerState, player: VideoPlayer?) {
        serverSubtitles = value
        // As for sound: tracks that come after the player opened switch it to the ones waiting for them.
        selectWantedSubtitles(heard, player)
    }

    fun onOpened() {
        // A track picked from the player's own list, before the title's say which it is, outranks the one asked for.
        wantedAudio = pickedAudio.takeIf { playersAudio == null }
        wantedSubtitles = pickedSubtitles
    }

    fun keepsTracksOnOpen(putAway: Boolean, shown: Shown): Boolean {
        val serverColumn = if (column == TrackColumn.Audio) serverAudio else serverSubtitles
        return !putAway && shown == Shown.Tracks && (serverColumn != null || tracksUnloaded)
    }

    fun onStateChanged(
        heard: PlayerState,
        playerLink: String?,
        player: VideoPlayer?,
        callbacks: PlayerControlCallbacks,
        onFellBack: (FellBack?) -> Unit,
    ) {
        leavePlayersAudio(heard)
        keepPlayersAudio(heard, playerLink, callbacks, onFellBack)
        selectWantedAudio(heard, playerLink, player, callbacks)
        selectWantedSubtitles(heard, player)
        pickLeft(heard, playerLink, callbacks, onFellBack)
    }

    fun showPictures(shown: ShownPictures, playerLink: String?, player: VideoPlayer?) {
        pictures = shown
        pickedSubtitles = null
        wantedSubtitles = null
        if (playerLink == shown.link) player?.selectSubtitles(shown.choice)
    }

    fun showInFile(trackId: String?, player: VideoPlayer?, state: PlayerState) {
        pickedSubtitles = trackId
        wantedSubtitles = trackId
        if (trackId == null) player?.selectSubtitles(SubtitleChoice.Off) else selectWantedSubtitles(state, player)
    }

    fun rows(of: TrackColumn, state: PlayerState, playerLink: String?): List<TrackRow> {
        if (tracksUnloaded) return listOf(TrackRow.TryAgain)
        return when (of) {
            TrackColumn.Subtitles -> serverSubtitles
                ?.let { serverSubtitleRows(it, playerLink, state.subtitleTracks, viewer, unknownLanguage) }
                ?: subtitleRows(state, viewer, unknownLanguage)
            TrackColumn.Audio -> serverAudio?.let { audio ->
                serverAudioRows(
                    audio,
                    playingTrackId(audio, playerLink, state.audioTracks),
                    bitstream = state.sound?.output == SoundOutput.PASSED_THROUGH,
                )
            } ?: audioRows(state)
        }
    }

    // Focus stays on the row the viewer moved to, where it is still listed, and otherwise goes to the row in use.
    fun tracksLoaded(unloaded: Boolean, shown: Shown, state: PlayerState, playerLink: String?, show: () -> Unit) {
        val focusedKey = rows(column, state, playerLink).getOrNull(row)?.key
        val wantedBefore = wantedSubtitles
        show()
        tracksUnloaded = unloaded
        if (shown != Shown.Tracks) return
        val listed = rows(column, state, playerLink)
        val kept = listed.indexOfFirst { viewerMoved && it.key == focusedKey }.takeIf { it >= 0 }
        if (kept == row) return
        // The player was told to switch to these as the tracks came, and only says so later.
        val switchedTo = wantedBefore.takeIf { wantedSubtitles == null }
        val comingIntoUse = listed.indexOfFirst { it is TrackRow.ServerSubtitles && it.track.id == switchedTo }
        row = kept ?: comingIntoUse.takeIf { it >= 0 } ?: listed.indexOfFirst { it.inUse }.coerceAtLeast(0)
        rowsReplaced++
    }

    fun focusReplacedRow(shown: Shown, state: PlayerState, playerLink: String?) {
        if (shown == Shown.Tracks) focusRow(column, row, state, playerLink)
    }

    fun focusedOn(of: TrackColumn, index: Int): Boolean = column == of && row == index

    fun focusedRow(of: TrackColumn, index: Int) {
        column = of
        row = index
    }

    fun open(state: PlayerState, playerLink: String?) {
        viewerMoved = false
        openColumn(TrackColumn.Subtitles, state, playerLink)
    }

    private fun openColumn(of: TrackColumn, state: PlayerState, playerLink: String?) {
        val listed = rows(of, state, playerLink)
        if (listed.isEmpty()) return
        focusRow(of, listed.indexOfFirst { it.inUse }.coerceAtLeast(0), state, playerLink)
    }

    fun focusRow(of: TrackColumn, index: Int, state: PlayerState, playerLink: String?) {
        val target = rows(of, state, playerLink).getOrNull(index) ?: return
        column = of
        row = index
        rowRequester(target).requestFocus()
    }

    fun pressInTracks(
        key: Key,
        state: PlayerState,
        playerLink: String?,
        player: VideoPlayer?,
        callbacks: PlayerControlCallbacks,
    ): Boolean {
        val listed = rows(column, state, playerLink)
        val oneColumn = tracksUnloaded
        if (key in DIRECTIONS) viewerMoved = true
        when (key) {
            Key.DirectionUp -> focusRow(column, (row - 1).coerceAtLeast(0), state, playerLink)
            Key.DirectionDown -> focusRow(column, (row + 1).coerceAtMost(listed.lastIndex), state, playerLink)
            Key.DirectionRight -> if (column == TrackColumn.Subtitles && !oneColumn) {
                openColumn(TrackColumn.Audio, state, playerLink)
            }
            Key.DirectionLeft -> if (column == TrackColumn.Audio && !oneColumn) {
                openColumn(TrackColumn.Subtitles, state, playerLink)
            }
            Key.DirectionCenter, Key.Enter, Key.NumPadEnter ->
                listed.getOrNull(row)?.let { choose(it, player, state, playerLink, callbacks) }
            else -> return false
        }
        return true
    }

    fun choose(
        choice: TrackRow,
        player: VideoPlayer?,
        state: PlayerState,
        playerLink: String?,
        callbacks: PlayerControlCallbacks,
    ) {
        if (choice == TrackRow.TryAgain) {
            tracksTries++
            return
        }
        val open = player ?: return
        when (choice) {
            is TrackRow.SubtitlesOff -> subtitlesOff(open, callbacks)
            is TrackRow.Subtitles -> pickPlayersSubtitles(open, choice.track.id)
            is TrackRow.Audio -> pickPlayersAudio(open, choice.track.id)
            is TrackRow.ServerAudio -> pickAudio(open, choice, state, playerLink, callbacks)
            is TrackRow.ServerSubtitles -> pickSubtitles(open, choice, state, callbacks)
            TrackRow.TryAgain -> Unit
        }
    }

    // Only the player of this playback's link says which of its tracks is which.
    private fun playerTracks(audio: ServerAudio, state: PlayerState, playerLink: String?): List<AudioTrack> =
        state.audioTracks.takeIf { playerLink == audio.playback.link.url }.orEmpty()

    private fun pickPlayersSubtitles(open: VideoPlayer, id: String) {
        wantedSubtitles = null
        open.selectSubtitles(SubtitleChoice.Track(id))
    }

    private fun pickPlayersAudio(open: VideoPlayer, id: String) {
        wantedAudio = null
        playersAudio = id
        open.selectAudio(id)
    }

    private fun leavePlayersAudio(heard: PlayerState) {
        if (playersAudio == null || !heard.trackSwitchFailed || heard.switchingTrack) return
        val playing = heard.audioTracks.firstOrNull { it.selected }?.id ?: return
        // The player says it went back before its tracks say which plays.
        if (playing != heard.failedAudioId) playersAudio = playing
    }

    private fun keepPlayersAudio(
        heard: PlayerState,
        playerLink: String?,
        callbacks: PlayerControlCallbacks,
        onFellBack: (FellBack?) -> Unit,
    ) {
        val id = playersAudio ?: return
        val audio = serverAudio ?: return
        val tracks = playerTracks(audio, heard, playerLink)
        if (tracks.isEmpty()) return
        playersAudio = null
        val picked = audio.trackOf(id, tracks)?.id ?: return
        val failed = heard.failedAudioId?.let { audio.trackOf(it, tracks) }
        if (failed != null && failed.id != picked) return wentBack(audio, failed, picked, callbacks, onFellBack)
        if (failed == null && audio.selectedInFile(tracks) != picked) wantedAudio = picked
        pickedAudio = picked
        callbacks.onKeepAudio(picked)
    }

    private fun subtitlesOff(open: VideoPlayer, callbacks: PlayerControlCallbacks) {
        open.selectSubtitles(SubtitleChoice.Off)
        pickedSubtitles = null
        wantedSubtitles = null
        callbacks.onSubtitlesOff()
    }

    private fun pickSubtitles(
        open: VideoPlayer,
        choice: TrackRow.ServerSubtitles,
        state: PlayerState,
        callbacks: PlayerControlCallbacks,
    ) {
        val subtitles = serverSubtitles ?: return
        val trackId = choice.track.id
        if (!choice.choosable || choice.inUse || subtitles.pendingId == trackId) return
        val inFile = subtitles.playerTrack(trackId, state.subtitleTracks) ?: return callbacks.onPickSubtitles(trackId)
        open.selectSubtitles(SubtitleChoice.Track(inFile.id))
        pickedSubtitles = trackId
        callbacks.onKeepSubtitles(trackId)
    }

    private fun selectWantedSubtitles(heard: PlayerState, player: VideoPlayer?) {
        val wanted = wantedSubtitles?.let { serverSubtitles?.playerTrack(it, heard.subtitleTracks) } ?: return
        wantedSubtitles = null
        player?.selectSubtitles(SubtitleChoice.Track(wanted.id))
    }

    private fun pickAudio(
        open: VideoPlayer,
        choice: TrackRow.ServerAudio,
        state: PlayerState,
        playerLink: String?,
        callbacks: PlayerControlCallbacks,
    ) {
        if (choice.inUse) return
        val trackId = choice.track.id
        val audio = serverAudio ?: return
        if (!audio.inFile(trackId)) {
            pickForNewPlay = trackId
            return callbacks.onPickAudio(trackId)
        }
        val tracks = playerTracks(audio, state, playerLink)
        // Before the player lists its tracks, nothing is known either way.
        if (tracks.isEmpty()) return
        val inFile = audio.switchableTrack(trackId, tracks) ?: return callbacks.onPickAudio(trackId)
        open.selectAudio(inFile.id)
        pickedAudio = trackId
        callbacks.onKeepAudio(trackId)
    }

    private fun pickLeft(
        heard: PlayerState,
        playerLink: String?,
        callbacks: PlayerControlCallbacks,
        onFellBack: (FellBack?) -> Unit,
    ) {
        if (!heard.trackSwitchFailed || heard.switchingTrack) return
        val left = pickedAudio ?: return
        val audio = serverAudio ?: return
        val tracks = playerTracks(audio, heard, playerLink)
        if (!audio.inFile(left) || tracks.none { it.selected }) return
        val playing = audio.selectedInFile(tracks)
        if (playing == left) return
        val failed = heard.failedAudioId?.let { audio.trackOf(it, tracks) }
        // A pick made over another can leave the failed track still showing as playing until the tracks say it went back.
        if (failed?.id == playing) return
        wentBack(audio, failed, playing, callbacks, onFellBack)
    }

    private fun wentBack(
        audio: ServerAudio,
        failed: Track?,
        playing: String?,
        callbacks: PlayerControlCallbacks,
        onFellBack: (FellBack?) -> Unit,
    ) {
        pickedAudio = playing
        onFellBack(audioFallback(audio, failed, playing))
        callbacks.onAudioLeft(failed?.id, playing)
    }

    private fun selectWantedAudio(
        heard: PlayerState,
        playerLink: String?,
        player: VideoPlayer?,
        callbacks: PlayerControlCallbacks,
    ) {
        val wanted = wantedAudio ?: return
        val audio = serverAudio ?: return
        if (playerTracks(audio, heard, playerLink).isEmpty()) return
        wantedAudio = null
        if (!audio.inFile(wanted)) return
        val switchable = audio.switchableTrack(wanted, heard.audioTracks)
        if (switchable != null) {
            player?.selectAudio(switchable.id)
            return
        }
        if (wanted != pickForNewPlay) return
        pickForNewPlay = null
        callbacks.onPickAudio(wanted)
    }
}
