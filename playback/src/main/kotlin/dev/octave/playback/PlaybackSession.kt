package dev.octave.playback

import dev.octave.contract.Action
import dev.octave.contract.DeviceStatement
import dev.octave.contract.How
import dev.octave.contract.PlayRequest
import dev.octave.contract.PlayabilityRequest
import dev.octave.contract.Playback
import dev.octave.contract.PlaybackReport
import dev.octave.contract.Track
import dev.octave.contract.encodePlayabilityRequest
import dev.octave.session.ServerAddress
import kotlinx.serialization.json.Json
import java.util.concurrent.atomic.AtomicReference

// The binding gate: report as often as the Play answer asks, playing and paused alike, hidden included. A 40 s
// ceiling leaves room under the 45 s gate. The one-second floor is a deliberate engineering minimum against bad
// values: no report can be faster than the caller's tick.
private const val shortestEveryMs = 1_000L
private const val longestEveryMs = 40_000L

// How often the caller ticks: a report is given up this long before the next one is due, so the next tick sends it on
// time however slowly the server answers. Reports never overlap, so the server hears them in the order they were sent.
private const val tickMs = 1_000L

// Play again silently at most this many times before a playback is steady, then say why it ended.
private const val quickRestartLimit = 2

// A playback is steady once the server takes a report this long after it started.
private const val steadyMs = 30_000L

private const val invalidRequest = "invalid-request"
private const val trackUnavailable = "track-unavailable"
private const val accountStreamLimit = "account-stream-limit"
private const val dataCapNotMet = "data-cap-not-met"

/**
 * One viewing from Play to stop: Play, reports while it plays and while paused, Play again from the viewer's place
 * after the server ends it, and its end when the viewer leaves. The media link reaches only [onState]'s
 * [PlaybackState.Playing], for the player.
 *
 * Every call blocks on the server, so call each from a background thread; they run one at a time. [onState] runs on
 * the calling thread. Call [tick] about once a second while the app is in front, with where the player is. A call that
 * waits on the server while a film plays keeps that playback reported, as [callWait] lets it, from where [sample]
 * says the player is.
 *
 * [device] states what this device plays; it is asked afresh for each Play. [languages] go with every Play as hints,
 * for the tracks the viewer hasn't picked. [limit] is the viewer's picture limit, asked afresh for each Play.
 *
 * [onAnswered] hears how each Play's answer sends the film, on the calling thread and at once: [PlaybackState.Playing]
 * may wait for the title's tracks, or for another Play.
 */
class PlaybackSession(
    calls: PlaybackCalls,
    private val server: ServerAddress,
    private val clock: Clock,
    private val target: PlaybackTarget,
    private val device: () -> DeviceStatement,
    private val onState: (PlaybackState) -> Unit,
    languages: ViewerLanguages? = null,
    private val limit: () -> PictureLimit? = { null },
    private val callWait: CallWait = CallBeside(),
    private val onAnswered: (How) -> Unit = {},
) {
    private val lock = Any()
    private val calls = reportingBeside(calls)

    private val sampled = AtomicReference<PlayerPoint?>()
    private var viewerPaused = false

    // The end of the playing playback, heard during a call: acted on once that call's answer has been.
    private var endedMeanwhile: ReportAnswer.Refused? = null

    // Set before the lock is taken, so leaving while Play is asked ends whatever its answer brings.
    @Volatile
    private var stopped = false

    // Set as the player gives up on a wait, before the lock is taken: nothing plays again until Try again.
    @Volatile
    private var halted = false
    // Set before the lock is taken, as leaving is: while it holds, the app asks for no Play on its own.
    @Volatile
    private var away = false
    private var begun = false
    private var current: Playback? = null

    // The playback the server ended while the app was away. It isn't reported again until the viewer is back.
    private var endedAway: Playback? = null

    // The version later Plays name: the one picked by hand, or the last that played where no limit chose it.
    private var versionId = target.versionId

    // The version that played last, the limit's choice included: a picked track belongs to it.
    private var playedVersionId: String? = null

    // The viewer asked to play without the limit, which lasts until they choose one.
    private var limitOff = target.limitOff

    // What the last Play held to the limit, for what it brought or why it was refused.
    private var limited: Limited? = null

    // The server holds no cap under this; asked when a Play first needs it, and again until the server says.
    private var smallestCap: Long? = null

    // On the version's own clock.
    private var positionMs: Long? = target.startMs
    private var lastReportAtMs = 0L
    private var startedAtMs = 0L

    // When the last post's answer arrived, which may be before this session's thread gets to it.
    private var answeredPostAtMs = 0L
    private var quickRestarts = 0

    // Whether the server last warned that the conversion may stop.
    private var endsSoon = false
    private val revisions = DeliveryRevisions()
    private var playing = false

    // After a refusal saying what the app holds is out of date, Try again lets the server choose the version.
    private var outOfDate = false

    private val hints = LanguageHints(languages)
    private val signs = Signs(languages, server) { drawsPictures }

    // The signs showing by themselves over the playback playing, and the ones it should say the server didn't play.
    private var signsShown: String? = null
    private var signsNotShown: PlaybackState.SignsNotShown? = null

    // The playback whose sound the player left for one it can't name: which signs fit it isn't known.
    private var soundUnknownIn: String? = null

    // What the last Play asked for, for the playback it brought.
    private var asked = AskedTracks()

    // Whether that Play said this device draws timed pictures.
    private var drawsPictures = false

    // The viewer's audio track, for this viewing only: every Play from it asks for it, restarts included. Until there is
    // one, Play asks by the profile's languages.
    private var pick: String? = null

    // The player couldn't switch to a picked sound inside the file, which a Play asking for it would only send again:
    // every Play of this viewing from then takes a stream only, which carries the sound.
    private var streamOnly = false

    // The viewer's subtitle track, for this viewing only, as the audio pick is: every Play from it asks for it, and Off
    // drops it. The player entry brings one back after Android rebuilt the app.
    private var subtitlePick: String? = target.subtitleTrackId

    // Subtitles are off, as the viewer turned them or a pick that didn't play left them: the profile's languages bring
    // none back.
    private var subtitlesOff = target.subtitlesOff

    // A new playback not yet handed to the app's player: it replaces the one playing at [takeOver].
    private var waiting: Waiting? = null

    /** Asks Play once. */
    fun start() {
        synchronized(lock) {
            if (stopped || begun) return
            begun = true
            hints.load()
            begin(target.startMs, paused = false)
        }
    }

    /** Reports when one is due. A sample from a replaced playback is dropped: it is on that playback's clock. */
    fun tick(point: PlayerPoint) {
        synchronized(lock) {
            val playback = current ?: return
            if (fromElsewhere(playback, point.link)) return
            note(playback, point)
            if (endedMeanwhile == null && clock.nowMs() - lastReportAtMs < reportEvery(playback)) return
            report(playback, point.paused)
        }
    }

    /**
     * Where the player is, for reports made while another call waits on the server. It takes no lock, so it is heard at
     * once from any thread. Only a sample that names its link moves the place.
     */
    fun sample(point: PlayerPoint) {
        sampled.set(point)
    }

    /** Reports now: the viewer paused, played or moved. A sample from a replaced playback is dropped. */
    fun changed(point: PlayerPoint) {
        synchronized(lock) {
            val playback = current ?: return
            if (fromElsewhere(playback, point.link)) return
            note(playback, point)
            report(playback, point.paused)
        }
    }

    /**
     * The app is put away, or the TV is off: until [comeBack], a playback the server ends is not played again. Reports
     * go on until one hears of the end. It takes no lock, so it is heard at once from any thread.
     */
    fun putAway() {
        away = true
    }

    /**
     * The viewer is back: the next report hears of an end again, and Play is asked once. It takes no lock, so it is
     * heard ahead of a report still on the wire.
     */
    fun comeBack() {
        away = false
    }

    /** The viewer's Try again: it starts afresh. */
    fun retry(paused: Boolean) {
        synchronized(lock) {
            // Before Play is asked there is nothing to try again, and start would ask it a second time.
            if (stopped || !begun) return
            halted = false
            quickRestarts = 0
            // Tracks belong to a version, so the pick goes with it.
            if (outOfDate) {
                versionId = null
                playedVersionId = null
                pick = null
                streamOnly = false
                subtitlePick = null
            }
            hints.load()
            restart(paused)
        }
    }

    /** The viewer asked to play what the limit can't: the next Play, asked by [retry], and those after it send none. */
    fun playWithoutLimit() {
        synchronized(lock) { limitOff = true }
    }

    /**
     * The viewer chose another picture limit: the film plays again under it from where they are, with the picks kept.
     * A [halt] before it ends whatever a Play still being asked brings, so the last choice is the one that plays.
     */
    fun relimit(point: PlayerPoint) {
        synchronized(lock) {
            if (stopped || !begun) return
            val playback = current
            if (playback != null && !fromElsewhere(playback, point.link)) note(playback, point)
            limitOff = false
            halted = false
            restart(point.paused)
        }
    }

    /**
     * The viewer picked the audio track [trackId]: it plays from where the viewer is, in a playback of its own. The
     * one playing goes on until the server answers, and plays on if the server can't send the track now, which
     * [PlaybackState.AudioRefused] says. A sound the file playing already holds is asked for as a stream, and the file
     * also plays on where that stream is refused, other than to sign in, or gets no answer the app can use. Where the
     * account is at its limit of live playbacks, the one playing ends first and the pick is asked again, as
     * [PlaybackState.Restarting] says; if that is refused too, the film has ended and [PlaybackState.Refused] says why,
     * with the pick kept for [retry].
     */
    fun chooseAudio(trackId: String, point: PlayerPoint) {
        synchronized(lock) {
            if (stopped) return
            val held = waiting
            if (current == null && held != null) {
                pick = trackId
                return restartHeld(held, point)
            }
            val playback = current ?: return
            // Picked before an earlier pick was answered, so sampled from the player that one's playback replaced.
            val replaced = fromElsewhere(playback, point.link)
            if (replaced && playback.audio.none { it.trackId == trackId }) return refusePick(trackId)
            // The same pick again, already playing: asking it once more would only restart the picture.
            if (replaced && playback.selectedAudioTrackId == trackId) return
            if (!replaced) note(playback, point)
            val loading = waiting?.takeIf { it.onlySubtitles }?.trackId
            dropWaiting()
            val streamedBefore = streamOnly
            // The app asks for a sound the file playing already holds only where its player couldn't switch to it.
            val needsStream = playback.holdsInFile(trackId)
            streamOnly = streamedBefore || needsStream
            val answer = ask(positionMs, trackId, subtitlePick)
            if (stopped || halted) {
                // The next Play asks for the pick.
                pick = trackId
                return endOrphan(answer)
            }
            if (unavailable(answer) || (needsStream && againstTheStream(answer))) {
                streamOnly = streamedBefore
                refusePick(trackId)
                if (loading == null) return
                return chooseSubtitles(loading, PlayerPoint(null, heardPause(playback), point.link))
            }
            if (atAccountLimit(answer)) {
                return replaceAtLimit(playback, point.paused, trackId, subtitlePick) {
                    streamOnly = streamedBefore
                    refusePick(trackId)
                }
            }
            // Any other answer replaces the playback; a refusal keeps the pick for Try again.
            pick = trackId
            if (holdsForText(answer, shown = playback, onlySubtitles = false)) return
            current = null
            answered(answer, heardPause(playback))
            calls.delete(endPath(playback.id))
        }
    }

    /**
     * The audio track [trackId] plays inside the file playing, as the viewer switched to it, or went back to when the
     * one switched to couldn't play: later Plays of this viewing ask for it. None leaves the choice to the server.
     */
    fun keepAudio(trackId: String?) {
        synchronized(lock) {
            pick = trackId
            soundUnknownIn = current?.id.takeIf { trackId == null }
            hints.leaveAudio()
            tellSigns()
        }
    }

    /** The title's tracks have come, perhaps after the film began: signs that need no new Play show now. */
    fun tracksCame() {
        synchronized(lock) {
            current?.let(signs::hear)
            tellSigns()
        }
    }

    /** The signs [trackId] didn't load: the film goes on without them, which is not the viewer's Off. */
    fun leaveOutSigns(trackId: String) {
        synchronized(lock) {
            signs.leaveOut(trackId)
            if (signsShown == trackId) signsShown = null
        }
    }

    /**
     * The viewer picked the subtitle track [trackId]: a new Play asks for it, with the audio pick in force, from where
     * the viewer is. The one playing goes on, and reports, until the app takes the new playback with [takeOver], as
     * [PlaybackState.SubtitlesReady] asks. Any answer that doesn't play the pick, a refusal for any reason included, leaves the one playing as it is and drops the pick, as
     * [PlaybackState.SubtitlesRefused] says. The exception is an account at its limit of live playbacks: the one
     * playing ends first and the pick is asked again, as [PlaybackState.Restarting] says, and a second refusal ends
     * the film, as [PlaybackState.Refused] says.
     */
    fun chooseSubtitles(trackId: String, point: PlayerPoint) {
        synchronized(lock) {
            if (stopped) return
            val held = waiting
            if (current == null && held != null) {
                pickSubtitles(trackId)
                return restartHeld(held, point)
            }
            val playback = current ?: return pickSubtitles(trackId)
            val replaced = fromElsewhere(playback, point.link)
            if (replaced && playback.subtitles.none { it.trackId == trackId }) {
                clearSubtitles()
                return tell(PlaybackState.SubtitlesRefused(trackId, unavailable = true))
            }
            // Already playing: the pick is only kept.
            if (replaced && playback.selectedSubtitleTrackId == trackId) return keepSubtitles(trackId)
            if (!replaced) note(playback, point)
            dropWaiting()
            val answer = ask(positionMs, pick, trackId)
            if (stopped || halted) {
                subtitlePick = trackId
                subtitlesOff = false
                return endOrphan(answer)
            }
            if (atAccountLimit(answer)) {
                return replaceAtLimit(playback, point.paused, pick, trackId) {
                    dropSubtitles()
                    tell(PlaybackState.SubtitlesRefused(trackId, unavailable = false))
                }
            }
            val started = (answer as? StartAnswer.Started)?.playback
            val link = started?.let { linkOf(it, server) }
            val picked = link?.let { pickedSubtitleOf(started, server, it) }
            if (picked?.trackId != trackId) {
                endOrphan(answer)
                dropSubtitles()
                return tell(PlaybackState.SubtitlesRefused(trackId, unavailable(answer)))
            }
            hold(started, link, trackId, shown = playback, onlySubtitles = true)
        }
    }

    /**
     * The app takes the playback whose media link is [link]: it replaces the one playing, which
     * ends, and starts where [point] says the viewer is now. One that another choice, a restart or leaving has
     * overtaken is not taken; it has been ended already.
     */
    fun takeOver(link: String, point: PlayerPoint) {
        synchronized(lock) {
            val next = waiting?.takeIf { it.link.url == link } ?: return
            val playback = current
            // A subtitle pick replaces the one playing, so it needs one; any other waits for no playback.
            if (stopped || halted || (next.onlySubtitles && playback == null)) return dropWaiting()
            waiting = null
            if (!fromElsewhere(next.shown, point.link)) note(next.shown, point)
            current = null
            if (next.onlySubtitles) pickSubtitles(next.trackId)
            // Off since the Play was asked, or another track picked: it shows that where it can, not the track asked for.
            // A pick it can't show is left unnamed, for the app to ask for.
            val shows = (subtitlePick ?: next.trackId.takeUnless { subtitlesOff })
                ?.takeIf { pickedSubtitleOf(next.playback, server, next.link, it) != null }
            val fromMs = positionMs ?: next.playback.startMs.toLong()
            play(next.playback, point.paused, fromMs, next.answeredAtMs, shows)
            if (playback != null) calls.delete(endPath(playback.id))
        }
    }

    /**
     * The viewer turned subtitles off: no later Play of this viewing asks for any, and a subtitle pick on its way is
     * dropped. Any other playback on its way still takes over, with no subtitle.
     */
    fun clearSubtitles() {
        synchronized(lock) {
            dropSubtitlesWaiting()
            dropSubtitles()
        }
    }

    /**
     * The viewer switched to the subtitle track [trackId] the playback playing already has, in its file or as timed
     * pictures: later Plays of this viewing ask for it.
     */
    fun keepSubtitles(trackId: String) {
        synchronized(lock) {
            dropSubtitlesWaiting()
            pickSubtitles(trackId)
        }
    }

    /**
     * The player stopped with an error: the server says whether the playback lives, and it plays again if it ended.
     * [onPicture] says the player's decoder failed on the picture; the server's word that the playback lives makes it
     * [PlaybackState.PictureFailed], which names what to hold against this device, and any other answer leaves it
     * [PlaybackState.Failed].
     */
    fun playerFailed(point: PlayerPoint, onPicture: Boolean = false) {
        synchronized(lock) {
            val playback = current ?: return
            if (fromElsewhere(playback, point.link)) return
            note(playback, point)
            dropWaiting()
            val answer = send(playback, paused = true)
            interrupting(answer)?.let { return refused(it, point.paused) }
            current = null
            calls.delete(endPath(playback.id))
            show(failedAs(playback, live = answer is ReportAnswer.Live, onPicture))
        }
    }

    /**
     * The player gave up waiting for the film: from now on nothing plays again until [retry], so a Play still being
     * asked ends whatever its answer brings. It takes no lock, so it is heard at once from any thread; [stopHere] then
     * says where the viewer was and ends the playback.
     */
    fun halt() {
        halted = true
    }

    /**
     * The film stopped where the viewer was, waiting past its bound: the last report says where, paused, and the
     * playback ends. [retry] plays again from there. A sample from a replaced playback is dropped.
     */
    fun stopHere(point: PlayerPoint) {
        synchronized(lock) {
            playing = false
            dropWaiting()
            val playback = current ?: return
            current = null
            if (!fromElsewhere(playback, point.link)) note(playback, point)
            send(playback, paused = true)
            calls.delete(endPath(playback.id))
        }
    }

    /**
     * The viewer is leaving: from now on nothing plays again, so an answer to a report already on its way can't start
     * a playback no one will watch, and the server keeps the last place it took. It takes no lock, so it is heard at
     * once from any thread; [stop] then says where the viewer was and ends the playback.
     */
    fun leave() {
        stopped = true
    }

    /**
     * The viewer left: the last report says where they were, then the playback ends. Nothing is said after.
     * [fromLink] binds the sample to its playback: a sample from a replaced playback is not used, and the
     * last report says where this session knows the viewer is.
     */
    fun stop(playerPositionMs: Long?, fromLink: String? = null) {
        stopped = true
        synchronized(lock) {
            dropWaiting()
            val playback = current ?: return
            current = null
            if (!fromElsewhere(playback, fromLink)) {
                note(playback, PlayerPoint(playerPositionMs, paused = true))
            }
            send(playback, paused = true)
            calls.delete(endPath(playback.id))
        }
    }

    // `shown`: the playback the server ended, whose player still shows the film while Play is asked again.
    private fun begin(fromMs: Long?, paused: Boolean, shown: Playback? = null) {
        if (stopped || halted) return
        val askedAudio = pick
        val askedSubtitle = subtitlePick
        val answer = ask(fromMs, askedAudio, askedSubtitle)
        if (stopped || halted) return endOrphan(answer)
        // The picks can't be sent now: the film plays again without them, and each picked track says
        // so.
        if ((askedAudio != null || askedSubtitle != null) && unavailable(answer)) {
            pick = null
            streamOnly = false
            if (askedSubtitle != null) dropSubtitles()
            askedAudio?.let(::refusePick)
            askedSubtitle?.let { tell(PlaybackState.SubtitlesRefused(it, unavailable = askedAudio == null)) }
            return begin(fromMs, paused, shown)
        }
        dropPickLeftOut(answer)
        if (shown == null) return answered(answer, paused)
        if (holdsForText(answer, shown, onlySubtitles = false)) return
        // The film plays on while Play is asked, so the viewer may have paused or played since.
        answered(answer, heardPause(shown))
    }

    // Asked for and answered with no subtitle: the pick is dropped, as a refused one is.
    private fun dropPickLeftOut(answer: StartAnswer) {
        val wanted = subtitlePick ?: return
        if (answer !is StartAnswer.Started || answer.playback.selectedSubtitleTrackId != null) return
        dropSubtitles()
        tell(PlaybackState.SubtitlesRefused(wanted, unavailable = false))
    }

    // Which audio plays is known only once Play answers, and may call for other subtitles than were asked for, or for
    // signs that only a Play naming them brings: that playback ends, before anyone hears of it, and Play is asked once
    // more.
    private fun ask(fromMs: Long?, audioTrackId: String?, subtitleTrackId: String?): StartAnswer {
        signsNotShown = null
        val hinted = hints.tracksFor(audioTrackId, subtitleTrackId, subtitlesOff)
        // The viewer's pick, and Off, leave no room for signs.
        if (subtitleTrackId != null || subtitlesOff) return askFor(hinted, fromMs)
        val answer = askNaming(hinted, signsToCarry(hinted), fromMs)
        val playback = (answer as? StartAnswer.Started)?.playback ?: return answer
        if (stopped || halted) return answer
        hints.hear(playback, signs.hear(playback))
        val needed = hints.tracksFor(audioTrackId, null, subtitlesOff = false)
        if (needed == hinted) return withSigns(answer, hinted, fromMs)
        if (stopped || halted) return answer
        // A playback that won't end may hold the account's one stream, so it is the one that plays.
        if (!ended(playback)) return answer
        val again = askNaming(needed, signs.toName(playback, needed), fromMs)
        if (stopped || halted) return again
        (again as? StartAnswer.Started)?.let { signs.hear(it.playback) }
        return withSigns(again, needed, fromMs)
    }

    // The signs a Play can name before it is answered: it names a version heard from before, so its sound and tracks are
    // known. Under a limit another version may play, whose signs aren't these.
    private fun signsToCarry(tracks: AskedTracks): String? {
        val last = signs.lastHeard ?: return null
        // Until an answer says what plays, only a picked track tells the sound.
        if (tracks.audioTrackId == null && soundUnknownIn != null) return null
        val names = if (tracks.audioTrackId != null) playedVersionId ?: versionId else versionId
        if (names != last.versionId || limit.takeUnless { limitOff }?.invoke() != null) return null
        return signs.toName(last, tracks)
    }

    // The answer's playback, ended and asked again naming its signs, where only that brings them.
    private fun withSigns(answer: StartAnswer, tracks: AskedTracks, fromMs: Long?): StartAnswer {
        val playback = (answer as? StartAnswer.Started)?.playback ?: return answer
        // Subtitles the profile's languages asked for come first, and signs named already are here.
        if (stopped || halted || playback.selectedSubtitleTrackId != null) return answer
        // One start tries signs once.
        if (signsNotShown != null) return answer
        val track = signs.over(playback, playback.selectedAudioTrackId) ?: return answer
        if (signs.delivered(playback, track.id) != null) return answer
        if (!ended(playback)) return answer.also { goWithoutSigns(track.id, unavailable = false) }
        return askNaming(tracks, track.id, fromMs)
    }

    // A playback that won't end may hold the account's one stream, so no other is asked for in its place.
    private fun ended(playback: Playback): Boolean =
        reportAnswerOf(calls.delete(endPath(playback.id))) is ReportAnswer.Live

    private fun goWithoutSigns(trackId: String, unavailable: Boolean) {
        signs.leaveOut(trackId)
        signsNotShown = PlaybackState.SignsNotShown(trackId, unavailable)
    }

    // Where the server doesn't play the signs, the film is asked again without them: they are never why it doesn't
    // play. The account's limit is the same with or without them, and is the caller's to answer.
    private fun askNaming(tracks: AskedTracks, signsId: String?, fromMs: Long?): StartAnswer {
        if (signsId == null) return askFor(tracks, fromMs)
        val named = tracks.copy(subtitleTrackId = signsId)
        val answer = askFor(named, fromMs, signsVersion = signs.lastHeard?.versionId)
        if (stopped || halted || atAccountLimit(answer)) return answer
        val playback = (answer as? StartAnswer.Started)?.playback
        if (playback != null && signs.delivered(playback, signsId) != null) return answer
        val plain = if (playback == null || ended(playback)) askFor(tracks, fromMs) else answer
        if (plain !is StartAnswer.Started) return plain
        goWithoutSigns(signsId, unavailable(answer))
        return plain
    }

    // What shows by itself over the playback playing, where that changes with no new Play.
    private fun tellSigns() {
        val playback = current ?: return
        if (waiting != null || subtitlePick != null || subtitlesOff) return
        // Subtitles the profile's languages asked for stay.
        if (playback.selectedSubtitleTrackId != null && signsShown == null) return
        if (signsOverPlaying(playback)?.id == signsShown) return
        val shows = signsUnnamed(playback)
        if (shows == null && signsShown == null) return
        signsShown = shows?.trackId
        tell(PlaybackState.SignsChanged(shows))
    }

    // The signs over `playback` that show with no Play naming them.
    // shortcut: text signs that only a Play brings wait for the next one after the sound changes inside a file; ask for
    // one then if files are seen without their signs' text.
    private fun signsUnnamed(playback: Playback): PickedSubtitle? {
        if (subtitlePick != null || subtitlesOff) return null
        val track = signsOverPlaying(playback) ?: return null
        return signs.delivered(playback, track.id).takeUnless { it is PickedSubtitle.Text }
    }

    // None over a sound the player can't name.
    private fun signsOverPlaying(playback: Playback): Track? {
        if (playback.id == soundUnknownIn) return null
        return signs.over(playback, pick ?: playback.selectedAudioTrackId)
    }

    // `signsVersion`: the version whose signs `tracks` names, which the viewer didn't pick.
    private fun askFor(tracks: AskedTracks, fromMs: Long?, signsVersion: String? = null): StartAnswer {
        asked = tracks
        limited = null
        // A picked track belongs to the version playing, which holds the film to it.
        val picked = tracks.audioTrackId != null || (tracks.subtitleTrackId != null && signsVersion == null)
        val ownVersion = signsVersion ?: if (picked) playedVersionId ?: versionId else versionId
        val request = PlayRequest(
            audioTrackId = tracks.audioTrackId,
            device = if (streamOnly) device().copy(delivery = listOf("hls")) else device(),
            preferredAudioLanguage = tracks.audioLanguage,
            preferredSubtitleLanguage = tracks.subtitleLanguage,
            startMs = fromMs?.let(::contractMs),
            subtitleTrackId = tracks.subtitleTrackId,
            titleId = target.titleId,
            versionId = ownVersion,
        )
        drawsPictures = drawsPictures(request.device)
        val within = limit.takeUnless { limitOff }?.invoke() ?: return post(request)
        return askWithin(within, request, ownVersion.takeIf { picked || target.versionPicked }, signsVersion)
    }

    // Under a limit the Play names a version or a rendition, and a picture larger than the limit is never opened.
    private fun askWithin(within: PictureLimit, request: PlayRequest, held: String?, signsVersion: String?): StartAnswer {
        val body = encodePlayabilityRequest(PlayabilityRequest(request.device))
        val answer = calls.post(playabilityPath(target.titleId), body)
        // The viewer left, or the film stopped, while that was asked: nothing more is.
        if (stopped || halted) return StartAnswer.Failed
        val versions = playableVersions(answer) ?: return startAnswerOf(answer)
        val under = Limited(within, versions, held)
        limited = under
        val cannot = StartAnswer.Refused(dataCapNotMet, Action.CHOOSE_ANOTHER)
        // Named signs are one version's own. The limit may have chosen it, so it isn't held as the viewer's.
        val named = (if (signsVersion == null) under.named() else under.namedHeld(signsVersion)) ?: return cannot
        val capped = request.copy(maxBitrate = maxOf(within.maxBitrate, smallestCap()))
        val first = post(capped.copy(versionId = named.versionId, renditionId = named.renditionId))
        val playback = (first as? StartAnswer.Started)?.playback ?: return first
        val picture = playback.how.picture
        if (stopped || halted || within.holds(picture.width, picture.height)) return first
        // The version asked for couldn't start and a larger one plays: it is asked at the limit's size.
        calls.delete(endPath(playback.id))
        under.fellBackTo = playback.versionId
        val rendition = within.renditionIn(versions.filter { it.id == playback.versionId }) ?: return cannot
        return post(capped.copy(versionId = playback.versionId, renditionId = rendition))
    }

    private fun smallestCap(): Long {
        smallestCap?.let { return it }
        val said = smallestCapOf(calls.get(identityPath))
        smallestCap = said
        return said ?: 0
    }

    private fun post(request: PlayRequest): StartAnswer {
        val answer = startAnswerOf(calls.post(startPath, Json.encodeToString(PlayRequest.serializer(), request)))
        if (answer is StartAnswer.Started && !stopped && !halted) onAnswered(answer.playback.how)
        return answer
    }

    private fun pickSubtitles(trackId: String) {
        subtitlePick = trackId
        subtitlesOff = false
    }

    private fun dropSubtitles() {
        subtitlePick = null
        subtitlesOff = true
    }

    // The account is at its limit of live playbacks, and the one being replaced counts: it ends first, then its
    // replacement is asked once more, as a restart asks it. The server judges a track before the limit, so a pick it
    // can't play is refused as such and the playback goes on; only here does the film wait for the new one. A playback
    // that couldn't be ended stays the one playing, and `refuse` says the pick isn't available; one the server says
    // is signed out follows the sign-in path.
    private fun replaceAtLimit(old: Playback, paused: Boolean, audioTrackId: String?, subtitleTrackId: String?, refuse: () -> Unit) {
        if (stopped || halted) return
        val ended = reportAnswerOf(calls.delete(endPath(old.id)))
        if (ended is ReportAnswer.Refused && ended.action == Action.SIGN_IN) return refused(ended, paused)
        if (ended !is ReportAnswer.Live) return refuse()
        if (stopped || halted) return
        current = null
        tell(PlaybackState.Restarting)
        pick = audioTrackId
        subtitleTrackId?.let(::pickSubtitles)
        begin(positionMs, paused, shown = old)
    }

    private fun answered(answer: StartAnswer, paused: Boolean) {
        when (answer) {
            is StartAnswer.Started -> play(answer.playback, paused)
            is StartAnswer.Refused -> show(refusalState(answer))
            StartAnswer.Failed -> show(PlaybackState.Failed)
        }
    }

    private fun refusalState(answer: StartAnswer.Refused): PlaybackState {
        val under = limited
        if (answer.reason != dataCapNotMet || under == null) return PlaybackState.Refused(answer.reason, answer.action)
        return under.notMet()
    }

    // `fromMs`: where it starts on the version's clock, its own start unless the film has moved on since it was asked.
    // `answeredAtMs`: when Play answered, from which its reports are due. `subtitleTrackId`: the subtitle it shows.
    private fun play(
        playback: Playback,
        paused: Boolean,
        fromMs: Long = playback.startMs.toLong(),
        answeredAtMs: Long = answeredPostAtMs,
        subtitleTrackId: String? = playback.selectedSubtitleTrackId ?: signsUnnamed(playback)?.trackId,
    ) {
        // A delivery this release does not know is the server's to answer for, not this device's: end the
        // playback and say so, rather than failing as a player that could not go on would.
        if (playback.delivery != "file" && playback.delivery != "hls") {
            calls.delete(endPath(playback.id))
            return show(PlaybackState.UnknownDelivery)
        }
        val link = linkOf(playback, server)
        if (link == null) {
            calls.delete(endPath(playback.id))
            return show(PlaybackState.Failed)
        }
        current = playback
        soundUnknownIn = null
        sampled.set(null)
        endedMeanwhile = null
        hearEndsSoon(false)
        playedVersionId = playback.versionId
        // A version the limit chose is not the viewer's, so it is not kept, nor said to be other than asked for.
        val limitChose = limited != null && limited?.held == null
        if (!limitChose) versionId = playback.versionId
        positionMs = fromMs
        startedAtMs = answeredAtMs
        lastReportAtMs = answeredAtMs
        val picked = subtitleTrackId != null && subtitleTrackId == subtitlePick
        // By itself: not the viewer's pick, and either found in the answer unasked or named as signs.
        val byItself = !picked && (playback.selectedSubtitleTrackId == null || asked.subtitleTrackId != null)
        signsShown = subtitleTrackId.takeIf { byItself }
        val chosen = playback.chosen.takeUnless { limitChose }
        val started =
            startedPlayback(playback, link, server, asked, picked, drawsPictures, fromMs, subtitleTrackId, limited?.limit, chosen)
        show(PlaybackState.Playing(started, paused))
        signsNotShown?.let(::tell)
        signsNotShown = null
    }

    // A playback whose subtitle, the viewer's pick or by the profile's languages, is a text file, answering while a
    // player shows `shown`, is taken by the app, as [PlaybackState.SubtitlesReady] says, so it starts where the film is
    // then. Answers whether it is held for that.
    private fun holdsForText(answer: StartAnswer, shown: Playback, onlySubtitles: Boolean): Boolean {
        val started = (answer as? StartAnswer.Started)?.playback ?: return false
        val link = linkOf(started, server) ?: return false
        val text = pickedSubtitleOf(started, server, link) as? PickedSubtitle.Text ?: return false
        if (asked.subtitleLanguage == null && text.trackId != asked.subtitleTrackId) return false
        hold(started, link, text.trackId, shown, onlySubtitles)
        return true
    }

    private fun hold(playback: Playback, link: MediaLink, trackId: String, shown: Playback, onlySubtitles: Boolean) {
        waiting = Waiting(playback, link, trackId, shown, onlySubtitles, answeredPostAtMs)
        val picked = onlySubtitles || trackId == subtitlePick
        val ready = startedPlayback(playback, link, server, asked, picked, drawsPictures, limit = limited?.limit)
        tell(PlaybackState.SubtitlesReady(ready))
    }

    // A playback waiting to take over is no longer wanted: the server hears so at once.
    private fun dropWaiting() {
        val dropped = waiting ?: return
        waiting = null
        // A subtitle pick not yet taken is not given up: the next Play asks for it, unless the server has moved the film
        // to another version, which has no such track.
        if (dropped.onlySubtitles && dropped.playback.versionId == playedVersionId) pickSubtitles(dropped.trackId)
        calls.delete(endPath(dropped.playback.id))
    }

    private fun dropSubtitlesWaiting() {
        if (waiting?.onlySubtitles == true) dropWaiting()
    }

    private fun endOrphan(answer: StartAnswer) {
        if (answer is StartAnswer.Started) calls.delete(endPath(answer.playback.id))
    }

    private fun report(playback: Playback, paused: Boolean) {
        if (away && playback === endedAway) return
        // Nothing more is said of a playback that ended while the one replacing it waits to be taken.
        if (endedMeanwhile != null && waiting != null) return
        val refusal = endedMeanwhile ?: heardFrom(send(playback, paused)) ?: return followDelivery(playback)
        endedMeanwhile = null
        refused(refusal, paused)
    }

    // What a report's answer changes, and the refusal in it that stops the film, if it holds one.
    private fun heardFrom(answer: ReportAnswer): ReportAnswer.Refused? {
        if (answer !is ReportAnswer.Live) return interrupting(answer)
        if (clock.nowMs() - startedAtMs >= steadyMs) quickRestarts = 0
        hearEndsSoon(answer.endsSoon)
        return null
    }

    // A report told of a change to what the server delivers, as after it moved the film: that is read and held as the
    // playback's own, so later Plays name the version and the sound now playing. A failed read is made again after the
    // next report.
    private fun followDelivery(playback: Playback) {
        if (stopped || !revisions.unread(playback.id)) return
        val delivery = deliveryOf(calls.get(deliveryPath(playback.id))) ?: return
        // Reports go on while it is read, and one of them may have heard that this playback ended.
        if (stopped || halted || endedMeanwhile != null) return
        revisions.read(delivery.revision)
        current = playback.delivering(delivery)
        if (versionId == playback.versionId) versionId = delivery.versionId
        playedVersionId = delivery.versionId
        // A subtitle track belongs to its version: the one kept is not in another.
        if (delivery.versionId != playback.versionId) subtitlePick = null
        if (pick != null && pick == playback.selectedAudioTrackId) pick = delivery.selectedAudioTrackId
        tell(PlaybackState.DeliveryChanged(delivery.versionId, delivery.how, delivery.selectedAudioTrackId))
    }

    // Every call but a report itself: while one is out and a film plays, that playback is reported beside it.
    private fun reportingBeside(direct: PlaybackCalls): PlaybackCalls = object : PlaybackCalls by direct {
        override fun post(path: String, body: String) =
            reporting { direct.post(path, body).also { answeredPostAtMs = clock.nowMs() } }

        override fun get(path: String) = reporting { direct.get(path) }

        override fun delete(path: String) = reporting { direct.delete(path) }
    }

    private fun reporting(call: () -> ServerAnswer): ServerAnswer {
        if (current == null) return call()
        return callWait.await(call, ::reportWhileWaiting)
    }

    // An end the server says here starts no Play: one may already be out.
    private fun reportWhileWaiting() {
        val playback = current ?: return
        val paused = heardPause(playback)
        if (stopped || endedMeanwhile != null) return
        if (clock.nowMs() - lastReportAtMs < reportEvery(playback)) return
        endedMeanwhile = heardFrom(send(playback, paused || halted))
    }

    // Whether the viewer last paused, hearing a sample that came after the last report a wait made, or when it made none.
    private fun heardPause(playback: Playback): Boolean {
        sampled.getAndSet(null)?.let { hearSample(playback, it) }
        return viewerPaused
    }

    private fun hearSample(playback: Playback, point: PlayerPoint) {
        viewerPaused = point.paused
        if (point.link != null && !fromElsewhere(playback, point.link)) note(playback, point)
    }

    // The warning is told when it begins or ends, not with every report.
    private fun hearEndsSoon(coming: Boolean) {
        if (coming == endsSoon) return
        endsSoon = coming
        tell(PlaybackState.EndsSoon(coming))
    }

    private fun send(playback: Playback, paused: Boolean): ReportAnswer {
        lastReportAtMs = clock.nowMs()
        val report = PlaybackReport(paused = paused, positionMs = contractMs(positionMs ?: 0L))
        val body = Json.encodeToString(PlaybackReport.serializer(), report)
        val answer = reportAnswerOf(calls.report(reportPath(playback.id), body, reportLimit(playback)))
        if (answer is ReportAnswer.Live) answer.deliveryRevision?.let { revisions.told(playback.id, it) }
        return answer
    }

    // A conversion that stopped is told to the viewer, who plays again from where it did; any other end that asks to
    // play again is tried silently first.
    private fun refused(refusal: ReportAnswer.Refused, paused: Boolean) {
        val stopped = refusal.reason == conversionStopped
        if (refusal.action == Action.PLAY_AGAIN && !stopped && quickRestarts < quickRestartLimit) {
            // Away, nothing plays again: the report made on the viewer's return hears of the end, and plays again then.
            if (away) {
                endedAway = current
                return
            }
            quickRestarts += 1
            return restart(paused)
        }
        dropWaiting()
        current = null
        endsSoon = false
        if (stopped) return show(PlaybackState.ConversionStopped(positionMs ?: 0L))
        show(PlaybackState.Refused(refusal.reason, refusal.action))
    }

    // After any end, Play again from where the viewer was, saying nothing unless Play is refused. `showing`: the
    // playback whose player still shows the film.
    private fun restart(paused: Boolean, showing: Playback? = current) {
        dropWaiting()
        val old = current
        current = null
        if (old != null) calls.delete(endPath(old.id))
        if (!playing) show(PlaybackState.Starting) else tell(PlaybackState.Restarting)
        begin(positionMs, paused, shown = showing.takeIf { playing })
    }

    // A restart's replacement isn't taken yet, and the viewer picked again: it is asked with the pick.
    private fun restartHeld(held: Waiting, point: PlayerPoint) {
        if (!fromElsewhere(held.shown, point.link)) note(held.shown, point)
        restart(point.paused, showing = held.shown)
    }

    private fun note(playback: Playback, point: PlayerPoint) {
        viewerPaused = point.paused
        val playerMs = point.positionMs ?: return
        // The version's clock is the player's zero plus the player's position.
        positionMs = playerZeroMs(playback) + playerMs
    }

    // Whether a sample was taken from a player another playback replaced.
    private fun fromElsewhere(playback: Playback, link: String?): Boolean {
        if (link == null) return false
        return link != mediaLinkOf(playback.link, server)?.url
    }

    // What plays is left as it is.
    private fun refusePick(trackId: String) = tell(PlaybackState.AudioRefused(trackId))

    // Says what happens without changing what plays.
    private fun tell(state: PlaybackState) {
        if (!stopped && !halted) onState(state)
    }

    private fun show(state: PlaybackState) {
        // A report already on its way when the viewer left, or the film stopped, may still answer.
        if (stopped || halted) return
        playing = state is PlaybackState.Playing
        outOfDate = state is PlaybackState.Refused && state.action == Action.RELOAD
        onState(state)
    }
}

private fun unavailable(answer: StartAnswer): Boolean =
    answer is StartAnswer.Refused && answer.reason == trackUnavailable

private fun atAccountLimit(answer: StartAnswer): Boolean =
    answer is StartAnswer.Refused && answer.reason == accountStreamLimit

// A stream asked for only to bring a sound the file playing holds: whatever the server says against it, and where no
// usable answer comes, the file plays on. Signing out and the account's limit are answered as for any Play.
private fun againstTheStream(answer: StartAnswer): Boolean = when (answer) {
    StartAnswer.Failed -> true
    is StartAnswer.Refused -> answer.action != Action.SIGN_IN && answer.reason != accountStreamLimit
    is StartAnswer.Started -> false
}

private fun Playback.holdsInFile(trackId: String): Boolean =
    delivery == "file" && audio.any { it.trackId == trackId && it.delivery == "in-file" }

// A picture's decoder failing is confirmed only on a playback the server says lives: one that ended, or that the server
// didn't answer for, says nothing of this device.
private fun failedAs(playback: Playback, live: Boolean, onPicture: Boolean): PlaybackState {
    if (!live || !onPicture) return PlaybackState.Failed
    return PlaybackState.PictureFailed(playback.versionId, playback.how.picture.sent)
}

// The refusal that stops the film, if the answer is one. A report the server couldn't read changes nothing the viewer
// sees, and one it may take later is sent again when due.
private fun interrupting(answer: ReportAnswer): ReportAnswer.Refused? {
    if (answer !is ReportAnswer.Refused) return null
    if (answer.action == Action.RETRY || answer.reason == invalidRequest) return null
    return answer
}

private fun reportEvery(playback: Playback): Long = maxOf(
    shortestEveryMs,
    minOf(playback.reportEveryMs.toLong(), longestEveryMs, playback.endsAfterSilenceMs / 3L),
)

// A tick before the next report is due, and never under half the cadence.
private fun reportLimit(playback: Playback): Long {
    val every = reportEvery(playback)
    return maxOf(every - tickMs, every / 2)
}

// The contract counts milliseconds from 0 in a 32-bit number.
private fun contractMs(value: Long): Int = value.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
