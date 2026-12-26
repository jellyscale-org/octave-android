package dev.octave.tv.player

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import dev.octave.player.SubtitlePictures
import kotlinx.coroutines.CompletableDeferred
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

// Reads one picture subtitle a part at a time as the film plays: the part the film is in, the one before while a cue
// from it still shows, then the one after. Nothing of the film ever waits for it. `positionMs` is the player's place,
// read as snapshot state, and `shiftMs` where the cues' own zero is on its clock. What is read is kept between calls
// of `follow`, so a film put away and back goes on from it.
internal class PictureReading(
    private val from: PictureSource,
    private val shiftMs: Long,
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

    // The pictures for where the film is are late.
    var late by mutableStateOf(false)
        private set

    // They have been late long enough to say so once, and the server is still reading them.
    var slow by mutableStateOf(false)
        private set

    // Counts the answers that show the server at work on what the film needs, and those that listed more of the film.
    private val answers = MutableStateFlow(0)
    private val news = MutableStateFlow(0)

    // Whether the server last said, of what the film needs, that it is still reading it.
    private var stillReading = false

    // Reads until the track fails or its playback ends; cancelled when it is no longer wanted.
    suspend fun follow(): PicturesEnd = coroutineScope {
        val end = CompletableDeferred<PicturesEnd>()
        launch { end.complete(readParts()) }
        launch { giveUp(end) }
        launch { sayLate() }
        launch { snapshotFlow { windowNow() }.collect { if (it != lost) lost = null } }
        end.await().also { coroutineContext.cancelChildren() }
    }

    private suspend fun readParts(): PicturesEnd {
        var tried: Part? = null
        while (true) {
            snapshotFlow { missing() }.first { it.isNotEmpty() }
            // After one that failed, the next one in need gets its turn.
            val part = missing().firstOrNull { it != tried } ?: missing().firstOrNull() ?: continue
            val answer = askWhileNeeded(part) ?: continue
            val end = endOf(answer)
            if (end != null) return end
            val took = take(part, answer)
            tried = part.takeIf { answer !is PictureAnswer.Reading && !took }
            restAfter(part, answer, took)
        }
    }

    // The answer, or none if the film moved to where this part is no longer needed.
    private suspend fun askWhileNeeded(part: Part): PictureAnswer? = merge<PictureAnswer?>(
        flow { emit(ask(part)) },
        snapshotFlow { part in missing() }.filter { needed -> !needed }.map { null },
    ).first()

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
        if (!needed) return sound
        stillReading = answer is PictureAnswer.Reading
        if (sound || stillReading) answers.update { it + 1 }
        return sound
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

    // Ended early by the film needing something else.
    private suspend fun restAfter(part: Part, answer: PictureAnswer, took: Boolean) {
        val before = missing()
        val restMs = when {
            answer is PictureAnswer.Reading -> answer.afterMs
            // The list came without the part whose pictures came: the server is asked for it again shortly.
            took -> if (part in before) AGAIN_MS else return
            missingNow() == null -> AGAIN_AHEAD_MS
            else -> AGAIN_MS
        }
        withTimeoutOrNull(restMs) { snapshotFlow { missing() }.first { it != before } }
    }

    // The film waits no longer than this for what it needs. Each limit starts again as the film moves to another part
    // that isn't read. Trouble with a part ahead counts only once the film reaches it.
    private suspend fun giveUp(end: CompletableDeferred<PicturesEnd>) = snapshotFlow { missingNow() }.collectLatest { needed ->
        if (needed == null) return@collectLatest
        merge(flow { emit(quiet(answers, NO_ANSWER_MS)) }, flow { emit(quiet(news, NOTHING_NEW_MS)) }).first()
        val here = windowNow()
        if (cues != null && came(here + 1)) lost = here else end.complete(PicturesEnd.Failed)
    }

    private suspend fun quiet(count: StateFlow<Int>, ms: Long) {
        while (withTimeoutOrNull(ms) { count.drop(1).first() } != null) Unit
    }

    private suspend fun sayLate() = snapshotFlow { missingNow() != null }.collectLatest { waiting ->
        if (!waiting) {
            late = false
            return@collectLatest
        }
        delay(LATE_MS)
        // A part that is read and has no line here isn't late yet.
        snapshotFlow { lineIsDue() }.first { it }
        late = true
        delay(SLOW_MS - LATE_MS)
        if (stillReading) slow = true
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
        val list = cues ?: return Part.List
        return partFor(windowNow(), list)
    }

    // What is still to be read, the most pressing first.
    private fun missing(): List<Part> {
        val list = cues ?: return listOf(Part.List)
        val here = windowNow()
        val before = (here - 1).takeIf { list.isRead(it) && list.showsAt(it, clockMs()) }
        return listOfNotNull(before, here, here + 1).mapNotNull { partFor(it, list) }.distinct()
    }

    private fun partFor(window: Int, list: PictureCues): Part? = when {
        !list.has(window) || window == lost -> null
        list.isRead(window) -> Part.Pack(window).takeIf { list.hasPictures(window) && window !in packs }
        window in packs -> Part.List
        else -> Part.Pack(window)
    }

    private sealed interface Part {
        data object List : Part

        data class Pack(val window: Int) : Part
    }
}
