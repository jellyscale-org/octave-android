package dev.octave.tv.player

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import dev.octave.player.SubtitlePictures
import dev.octave.player.SubtitleText
import dev.octave.player.readSubtitleText
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

// Why a picture subtitle stopped being read.
internal enum class PicturesEnd { Failed, Unavailable, PlaybackEnded }

// The row says a wait once the pictures for where the film is are this late, and one notice says it after this long.
private const val LATE_MS = 2_000L
private const val SLOW_MS = 10_000L

// The whole wait for the pictures where the film is: while the server answers that it is reading them, this long with
// no more of the film read; with no answer, or any other, this long.
private const val NOTHING_NEW_MS = 60_000L
private const val NO_ANSWER_MS = 10_000L

// The pause after a request that failed: short where the film waits for it, long for a part still ahead.
private const val AGAIN_MS = 1_000L
private const val AGAIN_AHEAD_MS = 15_000L

// Reads one subtitle delivered beside the film. Pictures come a part at a time as the film plays: the part the film is
// in, the one before while a cue from it still shows, then the one after. Text comes whole. Nothing of the film ever
// waits for either. `positionMs` is the player's place, read as snapshot state, and `shiftMs` where the cues' own zero
// is on its clock. What is read is kept between calls of `follow`, so a film put away and back goes on from it.
internal class PictureReading(
    private val from: PictureSource,
    private val shiftMs: Long,
    // Text already read whole for this track, which then is not asked for.
    readBefore: SubtitleText? = null,
    private val positionMs: () -> Long,
) {
    private var cues by mutableStateOf<PictureCues?>(null)

    // At most three parts' pictures, as the server sent them. The same arrays are handed to the player each time, so
    // that it draws none of them again.
    private var packs by mutableStateOf(emptyMap<Int, ByteArray>())

    // The part whose pictures never came, though the next one's did: its cues are lost, and the film goes on.
    private var lost by mutableStateOf<Int?>(null)

    // What the player draws; none until the list has come.
    val drawn: SubtitlePictures? by derivedStateOf { cues?.drawn(packs, shiftMs) }

    // A text subtitle, once it has come.
    var text by mutableStateOf(readBefore?.placedAt(shiftMs))
        private set

    // The whole text has arrived and is being read: the server is no longer waited for, so no limit counts meanwhile.
    private var arrived by mutableStateOf(false)

    // The pictures for where the film is are late.
    var late by mutableStateOf(false)
        private set

    // They have been late long enough to say so over the film, and the server is still reading them.
    val slow: Boolean by derivedStateOf { longLate && serverIsReading() }
    private var longLate by mutableStateOf(false)

    // Counts the answers that show the server at work on what the film needs, and those that listed more of the film.
    private val answers = MutableStateFlow(0)
    private val news = MutableStateFlow(0)

    // What the server last said that it is still reading, until it answers otherwise or the film no longer needs it.
    private var stillReading by mutableStateOf<StillReading?>(null)

    // Reads until the track fails or its playback ends; cancelled when it is no longer wanted.
    suspend fun follow(): PicturesEnd = try {
        coroutineScope {
            val end = CompletableDeferred<PicturesEnd>()
            launch { end.complete(readParts()) }
            launch { giveUp(end) }
            launch { sayLate() }
            launch { snapshotFlow { windowNow() }.collect { if (it != lost) lost = null } }
            launch { snapshotFlow { missing() }.collect { if (stillReading?.part !in it) stillReading = null } }
            end.await().also { coroutineContext.cancelChildren() }
        }
    } finally {
        // Nothing is late while nothing is read, as with the film put away.
        notLate()
        stillReading = null
    }

    private suspend fun readParts(): PicturesEnd {
        var tried: Part? = null
        while (true) {
            snapshotFlow { missing() }.first { it.isNotEmpty() }
            // After one the film needs that failed, the next one gets its turn.
            val part = missing().firstOrNull { it != tried } ?: missing().firstOrNull() ?: continue
            val needed = needed()
            tried = null
            val answer = askWhileNeeded(part, needed) ?: continue
            if (answer is PictureAnswer.Text) {
                // The same text would come again, so one that can't be read ends the track.
                if (!keepText(answer.body)) return PicturesEnd.Failed
                continue
            }
            val end = endOf(answer)
            if (end != null) return end
            val failed = !take(part, answer) && answer !is PictureAnswer.Reading
            restAfter(part, needed, answer, failed)
            tried = part.takeIf { failed && it in needed && it in needed() }
        }
    }

    // The answer, or none if the film moved to where this part is no longer needed, or needs another first.
    private suspend fun askWhileNeeded(part: Part, needed: List<Part>): PictureAnswer? = merge<PictureAnswer?>(
        flow { emit(ask(part)) },
        snapshotFlow { movedOn(part, needed + part) }.filter { moved -> moved }.map { null },
    ).first()

    // Whether the film no longer needs this part, or needs one now that isn't among `before`.
    private fun movedOn(part: Part, before: List<Part>): Boolean = part !in missing() || !before.containsAll(needed())

    private suspend fun ask(part: Part): PictureAnswer = when (part) {
        Part.List -> from.cues()
        is Part.Pack -> from.pack(part.window)
    }

    private fun endOf(answer: PictureAnswer): PicturesEnd? = when (answer) {
        PictureAnswer.Unavailable -> PicturesEnd.Unavailable
        PictureAnswer.Missing -> PicturesEnd.Failed
        PictureAnswer.Ended -> PicturesEnd.PlaybackEnded
        else -> null
    }

    // Keeps what came, and says whether anything sound did. Only what the film needs now counts towards its wait.
    private fun take(part: Part, answer: PictureAnswer): Boolean {
        val needed = part == missingNow()
        val sound = when (answer) {
            is PictureAnswer.Cues -> keepList(answer.cues)
            is PictureAnswer.Pack -> keepPack(answer.window, answer.bytes)
            else -> false
        }
        if (answer is PictureAnswer.Reading) {
            stillReading = StillReading(part, answer.afterMs)
        } else if (stillReading?.part == part) {
            stillReading = null
        }
        if (needed && (sound || answer is PictureAnswer.Reading)) answers.update { it + 1 }
        return sound
    }

    // shortcut: a read under way runs to its end even once the track is left, which holds the next track's request back
    // for as long. Read it apart from this coroutine if a track long enough to notice is found.
    private suspend fun keepText(body: ByteArray): Boolean {
        arrived = true
        stillReading = null
        try {
            text = withContext(Dispatchers.Default) { readSubtitleText(body.decodeToString(), shiftMs) }
        } finally {
            arrived = false
        }
        return text != null
    }

    private fun keepList(list: PictureCues): Boolean {
        if (list.readyCount > (cues?.readyCount ?: -1)) news.update { it + 1 }
        cues = list
        val fitting = packs.filter { (window, pack) -> list.fits(window, pack) }
        val allFit = fitting.size == packs.size
        packs = fitting
        return allFit
    }

    private fun keepPack(window: Int, pack: ByteArray): Boolean {
        val list = cues ?: return false
        if (!list.fits(window, pack)) return false
        val here = windowNow()
        packs = (packs + (window to pack)).filterKeys { it in here - 1..here + 1 }
        return true
    }

    // Ended early by the film needing something it didn't as `part` was asked for. A part that failed while ahead is
    // asked for again as the film comes to need it; one the server is still reading keeps the server's time.
    private suspend fun restAfter(part: Part, needed: List<Part>, answer: PictureAnswer, failed: Boolean) {
        val before = if (answer is PictureAnswer.Reading) needed + part else needed
        withTimeoutOrNull(restMs(answer, failed)) { snapshotFlow { movedOn(part, before) }.first { it } }
    }

    // Short after a sound answer too: the list may have come without the part whose pictures came, and is asked for again.
    private fun restMs(answer: PictureAnswer, failed: Boolean): Long = when {
        answer is PictureAnswer.Reading -> answer.afterMs
        failed && needed().isEmpty() -> AGAIN_AHEAD_MS
        else -> AGAIN_MS
    }

    // The film waits no longer than this for what it needs. Each limit starts again as the film moves to another part
    // that isn't read. Trouble with a part ahead counts only once the film reaches it.
    private suspend fun giveUp(end: CompletableDeferred<PicturesEnd>) = snapshotFlow { waitedFor() }.collectLatest { needed ->
        if (needed == null) return@collectLatest
        merge(flow { emit(quiet(answers, ::noAnswerMs)) }, flow { emit(quiet(news) { NOTHING_NEW_MS }) }).first()
        val here = windowNow()
        if (cues != null && came(here + 1)) lost = here else end.complete(PicturesEnd.Failed)
    }

    private fun waitedFor(): Part? = missingNow().takeUnless { arrived }

    private suspend fun quiet(count: StateFlow<Int>, ms: () -> Long) {
        while (withTimeoutOrNull(ms()) { count.drop(1).first() } != null) Unit
    }

    // A server that said when to ask again isn't silent before that time and one more request are over.
    private fun noAnswerMs(): Long {
        val reading = stillReading?.takeIf { serverIsReading() } ?: return NO_ANSWER_MS
        return maxOf(NO_ANSWER_MS, reading.afterMs + REQUEST_MS)
    }

    private fun serverIsReading(): Boolean = stillReading.let { it != null && it.part == missingNow() }

    private suspend fun sayLate() = snapshotFlow { missingNow() != null }.collectLatest { waiting ->
        if (!waiting) return@collectLatest notLate()
        delay(LATE_MS)
        // A part that is read and has no line here isn't late yet.
        snapshotFlow { lineIsDue() }.first { it }
        late = true
        delay(SLOW_MS - LATE_MS)
        longLate = true
    }

    private fun notLate() {
        late = false
        longLate = false
    }

    private fun clockMs(): Long = positionMs() - shiftMs

    // The part the film is in; one outside the film's own before its first or after its last.
    private fun windowNow(): Int = cues?.windowAt(clockMs()) ?: 0

    private fun lineIsDue(): Boolean {
        val list = cues ?: return true
        val here = windowNow()
        return !list.isRead(here) || list.showsAt(here, clockMs())
    }

    private fun came(window: Int): Boolean {
        val list = cues ?: return false
        return list.has(window) && list.isRead(window) && partFor(window, list) == null
    }

    // What is still to be read for where the film is; null once it has all it needs there.
    private fun missingNow(): Part? {
        if (text != null) return null
        val list = cues ?: return Part.List
        return partFor(windowNow(), list)
    }

    // What is still to be read of what the film needs now: the part before while a cue from it shows, and its own.
    private fun needed(): List<Part> {
        if (text != null) return emptyList()
        val list = cues ?: return listOf(Part.List)
        val here = windowNow()
        val before = (here - 1).takeIf { list.isRead(it) && list.showsAt(it, clockMs()) }
        return listOfNotNull(before, here).mapNotNull { partFor(it, list) }.distinct()
    }

    // What is still to be read, the most pressing first: what the film needs now, then the part after.
    private fun missing(): List<Part> {
        if (text != null) return emptyList()
        val list = cues ?: return listOf(Part.List)
        return (needed() + listOfNotNull(partFor(windowNow() + 1, list))).distinct()
    }

    private fun partFor(window: Int, list: PictureCues): Part? = when {
        !list.has(window) || window == lost -> null
        list.isRead(window) -> Part.Pack(window).takeIf { list.hasPictures(window) && window !in packs }
        window in packs -> Part.List
        else -> Part.Pack(window)
    }

    private class StillReading(val part: Part, val afterMs: Long)

    private sealed interface Part {
        data object List : Part

        data class Pack(val window: Int) : Part
    }
}
