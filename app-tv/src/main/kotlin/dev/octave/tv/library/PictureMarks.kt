package dev.octave.tv.library

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.setValue
import dev.octave.catalog.PictureMark
import dev.octave.catalog.UNCONVERTED_PICTURES_LIMIT
import dev.octave.playback.PictureLimit
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleKind
import dev.octave.tv.sample.SampleTitle
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Shared session store for server-decided 4K, HDR, and Dolby Vision marks. */
internal val LocalPictureMarks = compositionLocalOf<PictureMarks?> { null }

/** Activity-recreation-surviving provider for the per-profile [PictureMarks] store. */
internal val LocalPictureMarksProvider =
    compositionLocalOf<((Library, String, () -> PictureLimit?) -> PictureMarks)?> { null }

/**
 * Fetches and caches unconverted picture marks for the active account/profile while the app is open.
 *
 * - Never blocks lists; callers invoke [request] asynchronously.
 * - Never asks when any [PictureLimit] is set, and [markOf] returns null whenever one is set.
 * - Re-asks when the device statement or language hints change.
 * - Remembers answered titles (including empty answers) so each is asked once per context.
 * - Tracks failed or omitted titles only in the caller's per-visit set, so they aren't retried in a loop
 *   on the same visit and are asked again the next time a list is shown.
 */
internal class PictureMarks(
    private val library: Library,
    private val pictureLimit: () -> PictureLimit?,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val scope: CoroutineScope? = null,
) {
    private var generation = 0
    private var currentContext: PictureContext? = null
    private val contextMutex = Mutex()
    private val answered = mutableStateMapOf<String, PictureMark?>()
    private val inFlight = mutableSetOf<String>()

    /** Bumped whenever a context change invalidates earlier cached marks. */
    var contextVersion by mutableIntStateOf(0)
        private set

    /** The mark to show for [id], or null when unknown, unsupported, or any picture limit is set. */
    fun markOf(id: String?): PictureMark? {
        if (id == null || pictureLimit() != null) return null
        return answered[id]
    }

    /** Re-reads device capabilities and language preferences; clears cached marks if either changed. */
    suspend fun refreshContext(): PictureContext? {
        if (pictureLimit() != null) return null
        return contextMutex.withLock {
            if (pictureLimit() != null) return@withLock null
            val next = withContext(io) { library.pictureContext() } ?: return@withLock null
            val previous = currentContext
            if (previous != null && previous != next) {
                generation++
                answered.clear()
                inFlight.clear()
                currentContext = next
                contextVersion++
            } else if (previous == null) {
                currentContext = next
            }
            next
        }
    }

    /** Requests marks for un-asked IDs in [ids], at most 50 per request. */
    suspend fun request(ids: List<String>, visitTried: MutableSet<String>) {
        if (pictureLimit() != null) return
        val distinct = ids.distinct()
        if (distinct.isEmpty()) return
        val context = currentContext ?: refreshContext() ?: return
        val askGen = generation
        val wanted = distinct.filter { it !in answered && it !in inFlight && it !in visitTried }
        if (wanted.isEmpty()) return
        for (batch in wanted.chunked(UNCONVERTED_PICTURES_LIMIT)) {
            if (pictureLimit() != null || askGen != generation) return
            val fresh = batch.filter { it !in answered && it !in inFlight && it !in visitTried }
            if (fresh.isEmpty()) continue
            inFlight.addAll(fresh)
            val ownerScope = scope
            if (ownerScope != null) {
                // Run on the store's scope so restarting a caller's LaunchedEffect never cancels or drops the answer.
                ownerScope.launch { runBatch(fresh, context, askGen, visitTried) }.join()
            } else {
                runBatch(fresh, context, askGen, visitTried)
            }
        }
    }

    private suspend fun runBatch(
        fresh: List<String>,
        context: PictureContext,
        askGen: Int,
        visitTried: MutableSet<String>,
    ) {
        val reply = try {
            withContext(io) { library.unconvertedPictures(fresh, context) }
        } finally {
            if (askGen == generation) inFlight.removeAll(fresh.toSet())
        }
        if (askGen != generation) return
        if (reply == null) {
            visitTried.addAll(fresh)
            return
        }
        for (id in fresh) {
            if (reply.containsKey(id)) {
                answered[id] = reply[id]
            } else {
                visitTried.add(id)
            }
        }
    }

    /** True when [id] has already been answered, is in flight, or failed/was omitted in [visitTried]. */
    fun shouldSkip(id: String, visitTried: Set<String>): Boolean =
        id in answered || id in inFlight || id in visitTried
}

/**
 * The playable title ID whose picture mark applies to [card]: a film's own ID, or a Continue watching / lead
 * episode's ID. Returns null for whole shows (which never carry a mark).
 */
internal fun pictureMarkIdOf(card: SampleCard): String? = when (card.kind) {
    is SampleKind.Film -> card.id
    is SampleKind.Show, is SampleKind.Episode -> card.firstEpisode?.id
}

/**
 * Selects up to 50 un-asked film IDs around [place] so long Films lists stay smooth and never flood the server
 * with off-screen batches.
 */
internal fun nextFilmMarkBatch(
    titles: List<SampleTitle>,
    place: Int,
    leadCount: Int = 6,
    shouldSkip: (String) -> Boolean,
): List<String> {
    if (titles.isEmpty()) return emptyList()
    val start = (place - leadCount).coerceIn(0, titles.lastIndex)
    val end = (start + UNCONVERTED_PICTURES_LIMIT).coerceAtMost(titles.size)
    return titles.subList(start, end)
        .filterIsInstance<SampleTitle.Film>()
        .map { it.id }
        .filterNot(shouldSkip)
        .distinct()
        .take(UNCONVERTED_PICTURES_LIMIT)
}
