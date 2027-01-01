package dev.octave.tv.home

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import dev.octave.tv.pictures.FIRST_RETRY_WAIT_MS
import dev.octave.tv.pictures.Fetched
import dev.octave.tv.pictures.KeptColours
import dev.octave.tv.pictures.LONGEST_RETRY_WAIT_MS
import dev.octave.tv.pictures.LocalPictureSource
import dev.octave.tv.pictures.PICTURE_TIER_SMALL
import dev.octave.tv.pictures.PICTURE_WAIT_BEFORE_CARD_MS
import dev.octave.tv.pictures.PicturePriority
import dev.octave.tv.pictures.PictureSource
import dev.octave.tv.pictures.Pictures
import dev.octave.tv.pictures.pictureWidthTier
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.title.stage.STAGE_WIDTH
import dev.octave.tv.title.stage.StagePicture
import dev.octave.tv.title.stage.StagePictures
import dev.octave.tv.title.stage.ToneBounds
import dev.octave.tv.title.stage.decodeStagePicture
import dev.octave.tv.title.stage.standardEasing
import dev.octave.tv.title.stage.toneBounds
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveCorners
import dev.octave.tv.ui.theme.OctaveTokens
import dev.octave.tv.ui.theme.TitleColour
import dev.octave.tv.ui.theme.isHigherContrast
import dev.octave.tv.ui.theme.nameColour
import dev.octave.tv.ui.theme.tvDp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import dev.octave.design.OctaveTokensTvDark as Tokens

// Focus must rest this long before Home's picture, ground, and shade follow. Kept local beside Home rather than
// changing the shared 250 ms dwell token.
internal const val HOME_BACKDROP_REST_MS = 300L

// Lone poster dimensions on Continue watching (matching the title page's lone poster, clear of the words and row).
private const val CW_LONE_POSTER_WIDTH = 290
private const val CW_LONE_POSTER_HEIGHT = 435

internal val LocalHeldDirectionKeys = staticCompositionLocalOf { HeldDirectionKeys() }

// Tracks D-pad direction keys currently held down. Because Android's first key repeat can arrive later than 300 ms,
// a key stays marked held from ACTION_DOWN until ACTION_UP, so the 300 ms rest starts only after release.
// Fed from MainActivity.dispatchKeyEvent so a key whose KeyDown moves focus out of Home (such as Left into the side
// menu) still receives its matching KeyUp and never wedges the backdrop.
internal class HeldDirectionKeys {
    private val held = mutableSetOf<Int>()
    var isHeld by mutableStateOf(false)
        private set

    fun onAndroidKey(event: AndroidKeyEvent) {
        val code = event.keyCode
        if (!isDirectionKey(code)) return
        when (event.action) {
            AndroidKeyEvent.ACTION_DOWN -> held.add(code)
            AndroidKeyEvent.ACTION_UP -> held.remove(code)
            else -> return
        }
        isHeld = held.isNotEmpty()
    }

    fun clear() {
        held.clear()
        isHeld = false
    }

    private fun isDirectionKey(code: Int): Boolean =
        code == AndroidKeyEvent.KEYCODE_DPAD_LEFT ||
            code == AndroidKeyEvent.KEYCODE_DPAD_RIGHT ||
            code == AndroidKeyEvent.KEYCODE_DPAD_UP ||
            code == AndroidKeyEvent.KEYCODE_DPAD_DOWN
}

// One resolved backdrop layer ready to draw: picture, fixed-place shade strengths, ambient color, and lone poster
// all travel together so every crossfade mix stays readable and nothing steps or vanishes.
internal data class HomeBackdropFrame(
    val card: SampleCard?,
    val zone: HomeZone,
    val picture: StagePicture?,
    val color: TitleColour,
    val strengths: HomeShadeStrengths,
    val showLonePoster: Boolean,
)

// Result of preparing a backdrop. When the server answered `Later`, `frame` holds the title's ground immediately so
// the old picture never sticks, and `retryLater` fetches and decodes the wide picture in the background.
internal data class PreparedBackdrop(
    val frame: HomeBackdropFrame,
    val retryLater: (suspend () -> HomeBackdropFrame?)? = null,
)

// Coordinates Home's three-clock backdrop rule:
//   - Words and facts change immediately with focus (outside this controller).
//   - After focus rests `restMs` (paused while any direction key is held), prepare the next frame off the main thread.
//   - Both active loads and crossfades run in `fadeScope` so a key press that leaves focus on the same card never
//     aborts a slow load or `Later` retry, and canceling a pending transition never leaves a fade half-done.
internal class HomeBackdropController(
    private val fadeScope: CoroutineScope,
    initialCard: SampleCard?,
    initialZone: HomeZone = HomeZone.Continue,
    initialColor: TitleColour = initialCard?.let { nameColour(it.title) } ?: TitleColour.Neutral,
    initialPicture: StagePicture? = null,
    initialStrengths: HomeShadeStrengths = HomeShadeStrengths.Safe,
    initialLonePoster: Boolean = false,
    initialComplete: Boolean = initialCard == null || initialPicture != null,
) {
    var shown by mutableStateOf(
        HomeBackdropFrame(
            card = initialCard,
            zone = initialZone,
            picture = initialPicture,
            color = initialColor,
            strengths = initialStrengths,
            showLonePoster = initialLonePoster,
        ),
    )
        private set

    var previous by mutableStateOf<HomeBackdropFrame?>(null)
        private set

    // True only when a crossfade is actively animating (`previous != null`).
    var fading by mutableStateOf(false)
        private set

    // 1f when settled; animates 0f -> 1f during a crossfade.
    val crossfade = Animatable(1f)

    // The `(cardKey, zone)` whose picture load (including any `Later` retries) has fully finished.
    private var completeKey: Pair<CardKey?, HomeZone>? =
        if (initialComplete) (initialCard?.cardKey() to initialZone) else null

    // Tracks an in-flight load for `(cardKey, zone)` so a key press leaving focus on the same card never kills it.
    private var activeLoadKey: Pair<CardKey?, HomeZone>? = null
    private var activeLoadJob: Job? = null

    // Monotonic version counter so a late answer from an older card never overwrites a newer target.
    private var requestId = 0

    // Runs in `fadeScope` so key changes or cancellations never freeze a fade halfway through.
    private var fadeJob: Job? = null

    // Schedules a transition for `(target, zone)`. Returns immediately after launching any needed work in `fadeScope`
    // so callers observing `isKeyHeld` can safely re-emit without aborting a same-target load or running crossfade.
    fun scheduleTransition(
        target: SampleCard?,
        zone: HomeZone,
        isKeyHeld: Boolean,
        reducedMotion: Boolean,
        crossfadeMs: Int,
        prepare: suspend (SampleCard, HomeZone) -> PreparedBackdrop,
        onSettled: (SampleCard?) -> Unit,
        restMs: Long = HOME_BACKDROP_REST_MS,
        forceReload: Boolean = false,
    ) = scheduleScopedTransition(
        target = target,
        zone = zone,
        isKeyHeld = isKeyHeld,
        reducedMotion = reducedMotion,
        crossfadeMs = crossfadeMs,
        prepare = { _, card, nextZone -> prepare(card, nextZone) },
        onSettled = onSettled,
        restMs = restMs,
        forceReload = forceReload,
    )

    // Same as [scheduleTransition], giving `prepare` a child scope cancelled when this transition stops so slow
    // background loads can finish past the 10-second fallback without leaking.
    fun scheduleScopedTransition(
        target: SampleCard?,
        zone: HomeZone,
        isKeyHeld: Boolean,
        reducedMotion: Boolean,
        crossfadeMs: Int,
        prepare: suspend (CoroutineScope, SampleCard, HomeZone) -> PreparedBackdrop,
        onSettled: (SampleCard?) -> Unit,
        restMs: Long = HOME_BACKDROP_REST_MS,
        forceReload: Boolean = false,
    ) {
        val targetKey = target?.cardKey() to zone
        // If this exact card and zone are already loading (for example during a slow first load or `Later` retry),
        // keep the load alive even when a direction key is held or released without changing the target.
        if (!forceReload && targetKey == activeLoadKey && activeLoadJob?.isActive == true) {
            return
        }
        if (isKeyHeld) {
            // Only cancel an in-flight load when focus actually moved to a different card or zone.
            if (targetKey != activeLoadKey) {
                activeLoadJob?.cancel()
                activeLoadJob = null
                activeLoadKey = null
                requestId++
            }
            return
        }
        if (!forceReload && targetKey == completeKey) {
            activeLoadJob?.cancel()
            activeLoadJob = null
            activeLoadKey = null
            requestId++
            return
        }
        activeLoadJob?.cancel()
        val thisRequest = ++requestId
        activeLoadKey = targetKey
        activeLoadJob = fadeScope.launch {
            try {
                runTransition(
                    thisRequest = thisRequest,
                    target = target,
                    targetKey = targetKey,
                    zone = zone,
                    reducedMotion = reducedMotion,
                    crossfadeMs = crossfadeMs,
                    prepare = prepare,
                    onSettled = onSettled,
                    restMs = restMs,
                )
            } finally {
                if (thisRequest == requestId) {
                    activeLoadJob = null
                    activeLoadKey = null
                }
            }
        }
    }

    // Suspend entry point for deterministic unit tests running under a controlled clock.
    suspend fun requestTransition(
        target: SampleCard?,
        zone: HomeZone,
        isKeyHeld: Boolean,
        reducedMotion: Boolean,
        crossfadeMs: Int,
        prepare: suspend (SampleCard, HomeZone) -> PreparedBackdrop,
        onSettled: (SampleCard?) -> Unit,
        restMs: Long = HOME_BACKDROP_REST_MS,
        forceReload: Boolean = false,
    ) {
        scheduleTransition(target, zone, isKeyHeld, reducedMotion, crossfadeMs, prepare, onSettled, restMs, forceReload)
        activeLoadJob?.join()
    }

    private suspend fun runTransition(
        thisRequest: Int,
        target: SampleCard?,
        targetKey: Pair<CardKey?, HomeZone>,
        zone: HomeZone,
        reducedMotion: Boolean,
        crossfadeMs: Int,
        prepare: suspend (CoroutineScope, SampleCard, HomeZone) -> PreparedBackdrop,
        onSettled: (SampleCard?) -> Unit,
        restMs: Long,
    ) {
        val work = Job(coroutineContext[Job])
        val workScope = CoroutineScope(coroutineContext + work)
        try {
            if (restMs > 0L) {
                delay(restMs)
                if (thisRequest != requestId) return
            }
            if (target == null) {
                commit(
                    thisRequest,
                    targetKey,
                    HomeBackdropFrame(null, zone, null, TitleColour.Neutral, HomeShadeStrengths.Safe, false),
                    isComplete = true,
                    reducedMotion = reducedMotion,
                    crossfadeMs = crossfadeMs,
                    onSettled = onSettled,
                )
                return
            }
            val prepared = prepare(workScope, target, zone)
            if (thisRequest != requestId) return
            val retry = prepared.retryLater
            commit(
                thisRequest,
                targetKey,
                prepared.frame,
                isComplete = retry == null,
                reducedMotion = reducedMotion,
                crossfadeMs = crossfadeMs,
                onSettled = onSettled,
            )
            if (retry == null) return
            val arrived = retry()
            if (thisRequest != requestId) return
            if (arrived == null) {
                completeKey = targetKey
                return
            }
            commit(
                thisRequest,
                targetKey,
                arrived,
                isComplete = true,
                reducedMotion = reducedMotion,
                crossfadeMs = crossfadeMs,
                onSettled = onSettled,
            )
        } finally {
            work.cancel()
        }
    }

    private suspend fun commit(
        thisRequest: Int,
        targetKey: Pair<CardKey?, HomeZone>,
        next: HomeBackdropFrame,
        isComplete: Boolean,
        reducedMotion: Boolean,
        crossfadeMs: Int,
        onSettled: (SampleCard?) -> Unit,
    ) {
        fadeJob?.join()
        if (thisRequest != requestId) return
        if (isComplete) {
            completeKey = targetKey
        } else if (completeKey == targetKey) {
            completeKey = null
        }
        if (reducedMotion || crossfadeMs <= 0) {
            previous = null
            fading = false
            shown = next
            crossfade.snapTo(1f)
            onSettled(next.card)
            return
        }
        fadeJob = fadeScope.launch {
            previous = shown
            shown = next
            fading = true
            onSettled(next.card)
            crossfade.snapTo(0f)
            crossfade.animateTo(1f, tween(crossfadeMs, easing = standardEasing(Tokens)))
            previous = null
            fading = false
        }
    }
}

// How much of `card`'s printed title shows, from 0 to 1: none while the picture on the screen carries its lettering, and
// as one fades in or out the title gives way to the other with it. Read it as the title is drawn.
internal fun HomeBackdropController.printedTitle(card: SampleCard): Float {
    val comes = shown.letters(card)
    val goes = previous?.letters(card) ?: comes
    return when {
        comes && goes -> 0f
        comes -> 1f - crossfade.value
        goes -> crossfade.value
        else -> 1f
    }
}

private fun HomeBackdropFrame.letters(title: SampleCard): Boolean =
    picture != null && title.art.lettered && card?.art?.wide == title.art.wide

// Resolves a card's color, optional 1920x1080 wide picture, and precomputed fixed-place shade strengths before the
// crossfade starts. On `Fetched.Later`, `Missing`, or after 10 seconds with no answer, shows the lone poster (on
// Continue watching) or title ground immediately while background loads and retries continue on `workScope`.
@OptIn(ExperimentalCoroutinesApi::class)
internal suspend fun prepareBackdropFrame(
    card: SampleCard,
    zone: HomeZone,
    source: PictureSource,
    width: Int,
    height: Int,
    rtl: Boolean,
    largeText: Boolean,
    higherContrast: Boolean,
    tones: ToneBounds,
    textPrimary: Color,
    textDisplay: Color,
    focusRing: Color,
    buttonsRight: Int = HOME_BUTTONS_RIGHT_FALLBACK,
    workScope: CoroutineScope? = null,
): PreparedBackdrop {
    val nameColor = nameColour(card.title)
    val colorPic = card.art.poster ?: card.art.wide
    val cachedColor = colorPic?.let { KeptColours.kept(source.server, it) }
    val wideName = if (largeText) null else card.art.wide
    val cachedWide = wideName?.let { StagePictures.cached(source.server, it, width, height, rtl) }
    val lonePoster = !largeText && zone == HomeZone.Continue && card.art.poster != null

    val colorDeferred = if (colorPic != null && cachedColor == null && workScope != null) {
        workScope.async {
            KeptColours.load(source.server, colorPic) {
                Pictures.fetchBytes(source, it, widthTier = PICTURE_TIER_SMALL, priority = PicturePriority.Focused)
            }
        }
    } else {
        null
    }
    val wideDeferred = if (wideName != null && cachedWide == null && workScope != null) {
        workScope.async { loadHomeStagePictureOnce(source, wideName, width, height, rtl) }
    } else {
        null
    }

    var timedOut = false
    if (workScope != null && (colorDeferred != null || wideDeferred != null)) {
        val allLoaded = workScope.async {
            colorDeferred?.await()
            wideDeferred?.await()
        }
        val waitTimer = workScope.async { delay(PICTURE_WAIT_BEFORE_CARD_MS) }
        timedOut = select<Boolean> {
            allLoaded.onAwait { false }
            waitTimer.onAwait { true }
        }
        waitTimer.cancel()
        allLoaded.cancel()
    }

    val color = when {
        cachedColor != null -> cachedColor
        colorPic == null -> nameColor
        colorDeferred != null -> if (colorDeferred.isCompleted) colorDeferred.getCompleted() ?: nameColor else nameColor
        else -> KeptColours.load(source.server, colorPic) {
            Pictures.fetchBytes(source, it, widthTier = PICTURE_TIER_SMALL, priority = PicturePriority.Focused)
        } ?: nameColor
    }
    if (largeText) {
        val colorPending = colorDeferred != null && !colorDeferred.isCompleted
        val frame = HomeBackdropFrame(card, zone, picture = null, color = color, strengths = HomeShadeStrengths.Safe, showLonePoster = false)
        if (!colorPending) return PreparedBackdrop(frame)
        return PreparedBackdrop(
            frame = frame,
            retryLater = {
                val lateColor = colorDeferred.await() ?: return@PreparedBackdrop null
                if (lateColor == color) return@PreparedBackdrop null
                frame.copy(color = lateColor)
            },
        )
    }
    if (wideName == null) {
        val colorPending = colorDeferred != null && !colorDeferred.isCompleted
        val frame = HomeBackdropFrame(card, zone, picture = null, color = color, strengths = HomeShadeStrengths.Safe, showLonePoster = lonePoster)
        if (!colorPending) return PreparedBackdrop(frame)
        return PreparedBackdrop(
            frame = frame,
            retryLater = {
                val lateColor = colorDeferred.await() ?: return@PreparedBackdrop null
                if (lateColor == color) return@PreparedBackdrop null
                frame.copy(color = lateColor)
            },
        )
    }

    val initialWide: StageLoad? = when {
        cachedWide != null -> StageLoad.Ready(cachedWide)
        wideDeferred != null -> if (wideDeferred.isCompleted) wideDeferred.getCompleted() else null
        else -> loadHomeStagePictureOnce(source, wideName, width, height, rtl)
    }
    val colorPending = timedOut && colorDeferred != null && !colorDeferred.isCompleted
    val widePending = timedOut && wideDeferred != null && initialWide == null

    if (initialWide is StageLoad.Ready) {
        val strengths = resolveStrengths(
            source.server, wideName, width, height, rtl, initialWide.picture, higherContrast, tones, textPrimary, textDisplay, focusRing, buttonsRight,
        )
        val frame = HomeBackdropFrame(card, zone, picture = initialWide.picture, color = color, strengths = strengths, showLonePoster = false)
        if (!colorPending) return PreparedBackdrop(frame)
        return PreparedBackdrop(
            frame = frame,
            retryLater = {
                val lateColor = colorDeferred.await() ?: return@PreparedBackdrop null
                if (lateColor == color) return@PreparedBackdrop null
                frame.copy(color = lateColor)
            },
        )
    }

    if (initialWide == StageLoad.Missing) {
        val frame = HomeBackdropFrame(card, zone, picture = null, color = color, strengths = HomeShadeStrengths.Safe, showLonePoster = lonePoster)
        if (!colorPending) return PreparedBackdrop(frame)
        return PreparedBackdrop(
            frame = frame,
            retryLater = {
                val lateColor = colorDeferred.await() ?: return@PreparedBackdrop null
                if (lateColor == color) return@PreparedBackdrop null
                frame.copy(color = lateColor)
            },
        )
    }

    val fallback = HomeBackdropFrame(card, zone, picture = null, color = color, strengths = HomeShadeStrengths.Safe, showLonePoster = lonePoster)
    return PreparedBackdrop(
        frame = fallback,
        retryLater = {
            val finalColor = if (colorPending) colorDeferred.await() ?: color else color
            val picture = when {
                widePending -> when (val late = wideDeferred.await()) {
                    is StageLoad.Ready -> late.picture
                    StageLoad.Missing -> null
                    StageLoad.Later -> retryHomeStagePicture(source, wideName, width, height, rtl)
                }
                else -> retryHomeStagePicture(source, wideName, width, height, rtl)
            }
            if (picture == null) {
                return@PreparedBackdrop if (finalColor != color) fallback.copy(color = finalColor) else null
            }
            val strengths = resolveStrengths(
                source.server, wideName, width, height, rtl, picture, higherContrast, tones, textPrimary, textDisplay, focusRing, buttonsRight,
            )
            HomeBackdropFrame(card, zone, picture = picture, color = finalColor, strengths = strengths, showLonePoster = false)
        },
    )
}

private suspend fun resolveStrengths(
    server: String,
    name: String,
    width: Int,
    height: Int,
    rtl: Boolean,
    picture: StagePicture,
    higherContrast: Boolean,
    tones: ToneBounds,
    textPrimary: Color,
    textDisplay: Color,
    focusRing: Color,
    buttonsRight: Int,
): HomeShadeStrengths {
    if (higherContrast) return HomeShadeStrengths.Safe
    return HomeStrengthCache.get(server, name, width, height, rtl, buttonsRight)
        ?: withContext(Dispatchers.Default) {
            computeHomeStrengths(picture.bitmap, tones, textPrimary, textDisplay, rtl, focusRing, buttonsRight)
        }.also { HomeStrengthCache.put(server, name, width, height, rtl, buttonsRight, it) }
}

private sealed interface StageLoad {
    data class Ready(val picture: StagePicture) : StageLoad
    data object Later : StageLoad
    data object Missing : StageLoad
}

private suspend fun loadHomeStagePictureOnce(
    source: PictureSource,
    name: String,
    width: Int,
    height: Int,
    rtl: Boolean,
): StageLoad {
    StagePictures.cached(source.server, name, width, height, rtl)?.let { return StageLoad.Ready(it) }
    val tier = pictureWidthTier(width)
    val refetch = suspend {
        (Pictures.fetchBytes(source, name, widthTier = tier, priority = PicturePriority.Focused) as? Fetched.Bytes)?.bytes
    }
    val startedGeneration = Pictures.generation()
    var later = false
    val picture = Pictures.withFetchedBytes(source, name, widthTier = tier, priority = PicturePriority.Focused) { fetched ->
        when (fetched) {
            is Fetched.Bytes -> Pictures.withDecodePlace {
                decodeStagePicture(fetched.bytes, width, height, rtl, refetch)
            }
            Fetched.Later -> {
                later = true
                null
            }
            else -> null
        }
    }
    if (picture != null) {
        StagePictures.keep(source.server, name, width, height, rtl, picture, startedGeneration)
        return StageLoad.Ready(picture)
    }
    return if (later) StageLoad.Later else StageLoad.Missing
}

private suspend fun retryHomeStagePicture(
    source: PictureSource,
    name: String,
    width: Int,
    height: Int,
    rtl: Boolean,
): StagePicture? {
    var wait = FIRST_RETRY_WAIT_MS
    while (true) {
        delay(wait)
        when (val next = loadHomeStagePictureOnce(source, name, width, height, rtl)) {
            is StageLoad.Ready -> return next.picture
            StageLoad.Missing -> return null
            StageLoad.Later -> wait = (wait * 2).coerceAtMost(LONGEST_RETRY_WAIT_MS)
        }
    }
}

// Draws each backdrop frame (picture + shade + lone poster) as a single layer so crossfades never dip through the
// ground, shade strength never steps, and a leaving lone poster fades cleanly. Crossfade alpha is read in
// `graphicsLayer` so the backdrop does not recompose on every fade frame, and offscreen buffers are only allocated
// while a fade is running.
@Composable
internal fun HomeBackdrop(
    controller: HomeBackdropController,
    posterProgress: () -> Float,
    buttonsRight: Int,
    largeText: Boolean,
) {
    if (largeText) return
    val shown = controller.shown
    val prev = controller.previous
    val fading = controller.fading
    val unit = with(LocalDensity.current) { 1.tvDp.toPx() }
    Box(Modifier.fillMaxSize()) {
        if (prev != null && fading) {
            val shownHasPicture = shown.picture != null
            // Keep the outgoing layer opaque under an incoming wide picture so the mix never dips toward the ground;
            // when the incoming frame has no wide picture, fade the outgoing layer out over the ground instead.
            BackdropLayer(
                frame = prev,
                posterProgress = posterProgress,
                buttonsRight = buttonsRight,
                alpha = { if (shownHasPicture) 1f else 1f - controller.crossfade.value },
                useOffscreen = true,
                unit = unit,
            )
        }
        BackdropLayer(
            frame = shown,
            posterProgress = posterProgress,
            buttonsRight = buttonsRight,
            alpha = { if (prev != null && fading) controller.crossfade.value else 1f },
            useOffscreen = prev != null && fading,
            unit = unit,
        )
    }
}

@Composable
private fun BackdropLayer(
    frame: HomeBackdropFrame,
    posterProgress: () -> Float,
    buttonsRight: Int,
    alpha: () -> Float,
    useOffscreen: Boolean,
    unit: Float,
) {
    if (frame.picture == null && !frame.showLonePoster) return
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                this.alpha = alpha()
                compositingStrategy = if (useOffscreen) CompositingStrategy.Offscreen else CompositingStrategy.Auto
            },
    ) {
        frame.picture?.let { picture ->
            val bitmap = remember(picture) { picture.bitmap.asImageBitmap() }
            Image(
                bitmap = bitmap,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.FillBounds,
            )
            HomeShade(
                strengths = frame.strengths,
                posterProgress = posterProgress,
                buttonsRight = buttonsRight,
                unit = unit,
            )
        }
        if (frame.showLonePoster && frame.card != null) {
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(top = Tokens.sysSpaceInsetY.tvDp, end = Tokens.sysSpaceInsetX.tvDp),
                contentAlignment = Alignment.TopEnd,
            ) {
                Artwork(
                    frame.card.title,
                    frame.card.art,
                    wide = false,
                    CW_LONE_POSTER_WIDTH.tvDp,
                    CW_LONE_POSTER_HEIGHT.tvDp,
                    corner = OctaveCorners.small,
                    focused = true,
                    typeCardWhenMissing = false,
                )
            }
        }
    }
}

// Connects `HomeBackdropController` to Home's active card, key-hold tracker, picture source, and reduced motion.
// Opening follows the same transition path with `restMs = 0L`, skipping any separate initial-load state.
@Composable
internal fun rememberHomeBackdrop(
    home: HomeState,
    heldKeys: HeldDirectionKeys,
    largeText: Boolean,
    reducedMotion: Boolean,
    buttonsRight: Int,
): HomeBackdropController {
    val source = LocalPictureSource.current
    val tokens = OctaveTokens
    val tones = remember(tokens) { toneBounds(tokens) }
    val higherContrast = isHigherContrast()
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val fadeScope = rememberCoroutineScope()
    val size = remember(density) {
        with(density) { STAGE_WIDTH.tvDp.roundToPx() to HOME_STAGE_HEIGHT.tvDp.roundToPx() }
    }
    val textPrimary = OctaveColors.textPrimary
    val textDisplay = OctaveColors.textDisplay
    val focusRingColor = OctaveColors.focusRing
    val initialCard = home.settledCard ?: home.activeCard
    val initialZone = home.activeZone
    val controller = remember(source.server) {
        val pic = initialCard?.art?.let { it.poster ?: it.wide }
        val knownColor = initialCard?.let {
            if (pic == null) nameColour(it.title) else KeptColours.kept(source.server, pic)
        } ?: TitleColour.Neutral
        val wideName = if (!largeText) initialCard?.art?.wide else null
        val cachedPicture = wideName?.let { StagePictures.cached(source.server, it, size.first, size.second, rtl) }
        val cachedStrengths = if (higherContrast) {
            HomeShadeStrengths.Safe
        } else {
            wideName?.let { HomeStrengthCache.get(source.server, it, size.first, size.second, rtl, buttonsRight) }
                ?: HomeShadeStrengths.Safe
        }
        val hasCachedStrengths = higherContrast ||
            (wideName != null && HomeStrengthCache.get(source.server, wideName, size.first, size.second, rtl, buttonsRight) != null)
        val initialComplete = initialCard == null || largeText || wideName == null || (cachedPicture != null && hasCachedStrengths)
        val initialLone = !largeText && initialZone == HomeZone.Continue &&
            initialCard?.art?.wide == null && initialCard?.art?.poster != null
        HomeBackdropController(
            fadeScope,
            initialCard,
            initialZone,
            knownColor,
            cachedPicture,
            cachedStrengths,
            initialLone,
            initialComplete = initialComplete,
        )
    }

    val openingNeedsLoad = remember(source.server) {
        val wideName = if (!largeText) initialCard?.art?.wide else null
        booleanArrayOf(
            initialCard != null &&
                !largeText &&
                wideName != null &&
                (controller.shown.picture == null || (!higherContrast && HomeStrengthCache.get(source.server, wideName, size.first, size.second, rtl, buttonsRight) == null)),
        )
    }

    val currentReduced by rememberUpdatedState(reducedMotion)
    val currentLarge by rememberUpdatedState(largeText)
    val currentContrast by rememberUpdatedState(higherContrast)
    val currentButtonsRight by rememberUpdatedState(buttonsRight)
    LaunchedEffect(home, source.server, size, rtl, buttonsRight) {
        snapshotFlow { Triple(home.activeCard, home.activeZone, heldKeys.isHeld) }
            .distinctUntilChanged()
            .collect { (card, zone, held) ->
                val isOpening = openingNeedsLoad[0]
                if (isOpening) openingNeedsLoad[0] = false
                controller.scheduleScopedTransition(
                    target = card,
                    zone = zone,
                    isKeyHeld = held,
                    reducedMotion = currentReduced,
                    crossfadeMs = tokens.sysMotionDurationCrossfade,
                    restMs = if (isOpening) 0L else HOME_BACKDROP_REST_MS,
                    forceReload = isOpening,
                    prepare = { workScope, nextCard, nextZone ->
                        prepareBackdropFrame(
                            nextCard,
                            nextZone,
                            source,
                            size.first,
                            size.second,
                            rtl,
                            currentLarge,
                            currentContrast,
                            tones,
                            textPrimary,
                            textDisplay,
                            focusRingColor,
                            currentButtonsRight,
                            workScope = workScope,
                        )
                    },
                    onSettled = { home.settledCard = it },
                )
            }
    }

    // Keep HomeState aware of whether a wide picture is actually drawn behind the closed side menu.
    LaunchedEffect(controller, largeText) {
        snapshotFlow { !largeText && controller.shown.picture != null }
            .distinctUntilChanged()
            .collect { home.showsPicture = it }
    }

    DisposableEffect(heldKeys) {
        onDispose { heldKeys.clear() }
    }
    return controller
}
