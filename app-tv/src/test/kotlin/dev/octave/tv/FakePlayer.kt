package dev.octave.tv

import android.os.Handler
import android.os.Looper
import android.view.SurfaceView
import android.view.ViewGroup
import dev.octave.player.AudioTrack
import dev.octave.player.DynamicRange
import dev.octave.player.LoadTrouble
import dev.octave.player.Media
import dev.octave.player.PlayerFailure
import dev.octave.player.PlayerPhase
import dev.octave.player.PlayerState
import dev.octave.player.SubtitleChoice
import dev.octave.player.SubtitleLook
import dev.octave.player.SubtitlePictures
import dev.octave.player.SubtitleText
import dev.octave.player.SubtitleTextBounds
import dev.octave.player.SubtitleTrack
import dev.octave.player.VideoPlayer
import dev.octave.tv.player.testPictureFacts

// The test film's length and tracks, as the Player library reports them.
internal const val FILM_MS = 90_000L

// Each sound track carries its number in the file, as Media3 reports it.
private val AUDIO = listOf(audio("1", "en", selected = true, fileId = "1"), audio("2", "fr", fileId = "2"))
private val SUBTITLES = listOf(subtitleTrack("3", "en"), subtitleTrack("4", "fr"), subtitleTrack("5", "en", forced = true))

// A player that plays at once and moves only when told to, standing for the Player library behind its interface.
// `settlesLater` has play and pause reach its state on the main thread's next turn, as the Player library's do.
// `firstFrameLater` has it wait for the film after a load, until `showFirstFrame`. `settlesWhenTold` keeps play and
// pause from its state until `settle`.
// `audio` and `subtitles` are the sound and subtitles the file offers, as the Player library lists them. `tracksLater` has
// a load show no tracks until
// `tracksArrive`, as the Player library does until it has read the film. `lengthLater` has a load show no length until
// `lengthArrives`, for the same reason. `screenShowsHdr`: the TV reports that it can show HDR. `range`: what it shows of
// the picture, reported from `pictureKnown` or the first frame on; none reports no picture.
internal class FakePlayer(
    private val settlesLater: Boolean = false,
    private val firstFrameLater: Boolean = false,
    private val settlesWhenTold: Boolean = false,
    private val audio: List<AudioTrack> = AUDIO,
    private val subtitles: List<SubtitleTrack> = SUBTITLES,
    private val tracksLater: Boolean = false,
    private val lengthLater: Boolean = false,
    private val screenShowsHdr: Boolean = false,
    private val range: DynamicRange? = null,
) : VideoPlayer {
    override var state = PlayerState()
        private set

    private var listener: ((PlayerState) -> Unit)? = null
    private var textBoundsListener: ((List<SubtitleTextBounds>) -> Unit)? = null
    var subtitleTextBounds: List<SubtitleTextBounds> = emptyList()
        private set
    var media: Media? = null
    var released = false
    var shownOn: SurfaceView? = null
    var subtitlesOn: ViewGroup? = null
    var position = 0L
    var buffered = 0L

    // Whether the film has only just begun with its sound, as the Player library judges it.
    var onTrial = true

    // How many times the film was moved to another place.
    var seeks = 0
        private set
    // The picture subtitles handed in last; a load forgets them, as the Player library's does.
    var subtitlePictures: SubtitlePictures? = null
        private set
    val subtitleChoices = mutableListOf<SubtitleChoice>()
    val audioChoices = mutableListOf<String>()

    // How much of the picture, from its foot, subtitles were last told is covered.
    var subtitlesCovered = 0f
        private set

    fun publish(next: PlayerState) {
        state = next
        listener?.invoke(next)
    }

    fun fail(failure: PlayerFailure = PlayerFailure.DECODER_FAILED) =
        publish(state.copy(phase = PlayerPhase.FAILED, failure = failure, playWhenReady = false))

    // The film stopped because its sound can't play here.
    fun failOnSound() = publish(
        state.copy(
            phase = PlayerPhase.FAILED,
            failure = PlayerFailure.AUDIO_OUTPUT_FAILED,
            soundFailed = true,
            playWhenReady = false,
        ),
    )

    fun end() = publish(state.copy(phase = PlayerPhase.ENDED))

    // Waiting for more of the film, still meant to play: `loading` while still fetching it, with what a failed load
    // showed, if anything.
    fun buffer(loading: Boolean = false, trouble: LoadTrouble? = null) =
        publish(state.copy(phase = PlayerPhase.BUFFERING, loading = loading, loadTrouble = trouble))

    // The wait is over.
    fun ready() = publish(state.copy(phase = PlayerPhase.READY))

    // The Player library paused the film itself, as when a sound system is switched off.
    fun pauseForSound() = publish(state.copy(playWhenReady = false, pausedForSound = true))

    // Held back a moment, as while another app has the sound, and let go.
    fun suppress(held: Boolean) = publish(state.copy(suppressed = held))

    fun showFirstFrame() = publish(state.copy(phase = PlayerPhase.READY, firstFrameShown = true, picture = pictureFacts()))

    // The picture's decoder has started, before its first frame.
    fun pictureKnown() = publish(state.copy(picture = pictureFacts()))

    private fun pictureFacts() = range?.let { testPictureFacts(it) }

    override fun setListener(listener: ((PlayerState) -> Unit)?) {
        this.listener = listener
    }

    override fun show(view: SurfaceView?) {
        shownOn = view
    }

    override fun showSubtitles(container: ViewGroup?) {
        subtitlesOn = container
    }

    override fun setSubtitleTextBoundsListener(listener: ((List<SubtitleTextBounds>) -> Unit)?) {
        textBoundsListener = listener
        listener?.invoke(subtitleTextBounds)
    }

    fun showTextBounds(bounds: List<SubtitleTextBounds>) {
        subtitleTextBounds = bounds
        textBoundsListener?.invoke(bounds)
    }

    // The subtitle text handed in last; a load forgets it, as the Player library's does.
    var subtitleText: SubtitleText? = null
        private set

    // Whether that text is on the picture, as the Player library draws it: held, and chosen.
    val showsText: Boolean
        get() = subtitleText != null && (subtitleChoices.lastOrNull() ?: media?.subtitles) == SubtitleChoice.Text

    override fun setSubtitleText(text: SubtitleText?) {
        subtitleText = text
    }

    override fun setSubtitlePictures(pictures: SubtitlePictures?) {
        subtitlePictures = pictures
    }

    override fun setSubtitleLook(look: SubtitleLook) = Unit

    override fun setSubtitlesCovered(share: Float) {
        subtitlesCovered = share
    }

    override fun selectAudio(id: String) {
        audioChoices += id
        // As the player does, asking for a sound track forgets the one that last failed, and that a switch was undone.
        val tracks = state.audioTracks.map { it.copy(selected = it.id == id) }
        publish(state.copy(audioTracks = tracks, failedAudioId = null, trackSwitchFailed = false))
    }

    // The sound track switched to couldn't play here, and the player went back to [backTo]: as Media3 does, it says
    // so before its tracks do.
    fun soundFailed(backTo: String) {
        val failed = state.audioTracks.single { it.selected }.id
        publish(state.copy(trackSwitchFailed = true, failedAudioId = failed))
        publish(state.copy(audioTracks = state.audioTracks.map { it.copy(selected = it.id == backTo) }))
    }

    // The player went back to [backTo] for a failure that wasn't the sound's, saying so before its tracks do.
    fun switchUndone(backTo: String) {
        publish(state.copy(trackSwitchFailed = true))
        publish(state.copy(audioTracks = state.audioTracks.map { it.copy(selected = it.id == backTo) }))
    }

    override fun selectSubtitles(choice: SubtitleChoice) {
        subtitleChoices += choice
        publish(state.copy(subtitleTracks = state.subtitleTracks.map { it.copy(selected = it.id == chosenId(choice)) }))
    }

    private fun chosenId(choice: SubtitleChoice): String? = when (choice) {
        is SubtitleChoice.Track -> choice.id
        SubtitleChoice.Off, SubtitleChoice.Automatic, SubtitleChoice.Pictures, SubtitleChoice.Text -> null
    }

    override fun setSpeed(speed: Float) = error("The player screen offers no speed yet")

    override fun load(media: Media) {
        this.media = media
        subtitlePictures = null
        subtitleText = null
        position = media.startPositionMs
        publish(
            PlayerState(
                phase = if (firstFrameLater) PlayerPhase.BUFFERING else PlayerPhase.READY,
                playWhenReady = true,
                firstFrameShown = !firstFrameLater,
                durationMs = FILM_MS.takeUnless { lengthLater },
                pictureAspectRatio = 16f / 9,
                audioTracks = if (tracksLater) emptyList() else audio,
                subtitleTracks = if (tracksLater) emptyList() else selectedSubtitles(media),
                tracksKnown = !tracksLater,
                screenShowsHdr = screenShowsHdr,
            ),
        )
    }

    private fun selectedSubtitles(media: Media) = subtitles.map { it.copy(selected = it.id == chosenId(media.subtitles)) }

    fun lengthArrives() = publish(state.copy(durationMs = FILM_MS))

    // The film's tracks are read.
    fun tracksArrive() = publish(
        state.copy(audioTracks = audio, subtitleTracks = selectedSubtitles(checkNotNull(media)), tracksKnown = true),
    )

    // How many times it was asked to play, after its load.
    var plays = 0
        private set

    override fun play() {
        plays++
        settle { publish(state.copy(playWhenReady = true, pausedForSound = false)) }
    }

    override fun pause() = settle { publish(state.copy(playWhenReady = false, pausedForSound = false)) }

    private val unsettled = mutableListOf<() -> Unit>()

    // Play and pause, as asked, reach the state.
    fun settle() {
        unsettled.forEach { it() }
        unsettled.clear()
    }

    private fun settle(change: () -> Unit) {
        if (settlesWhenTold) {
            unsettled += change
            return
        }
        if (!settlesLater) return change()
        Handler(Looper.getMainLooper()).post(change)
    }

    override fun seekTo(positionMs: Long) {
        position = positionMs
        seeks++
    }

    override fun positionMs(): Long = position

    override fun soundOnTrial(): Boolean = onTrial

    override fun bufferedMs(): Long = buffered

    override fun release() {
        released = true
        listener = null
    }
}

internal fun audio(
    id: String,
    language: String,
    selected: Boolean = false,
    fileId: String? = null,
    supported: Boolean = true,
) = AudioTrack(
    id = id,
    language = language,
    name = null,
    channels = 2,
    isDefault = selected,
    audioDescription = false,
    commentary = false,
    selected = selected,
    supported = supported,
    fileId = fileId,
)

internal fun subtitleTrack(id: String, language: String, forced: Boolean = false, fileId: String? = null) = SubtitleTrack(
    id = id,
    language = language,
    name = null,
    isDefault = false,
    forced = forced,
    forDeaf = false,
    commentary = false,
    isPictures = false,
    hasOwnStyle = false,
    selected = false,
    supported = true,
    fileId = fileId,
)
