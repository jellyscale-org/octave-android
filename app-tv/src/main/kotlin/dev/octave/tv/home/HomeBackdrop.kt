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
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.LayoutDirection
import dev.octave.tv.pictures.FIRST_RETRY_WAIT_MS
import dev.octave.tv.pictures.Fetched
import dev.octave.tv.pictures.KeptColours
import dev.octave.tv.pictures.LONGEST_RETRY_WAIT_MS
import dev.octave.tv.pictures.LocalPictureSource
import dev.octave.tv.pictures.PictureSource
import dev.octave.tv.pictures.Pictures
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import dev.octave.design.OctaveTokensTvDark as Tokens

// Focus must rest this long before Home's picture, ground, and shade follow. Kept local beside Home rather than
// changing the shared 250 ms dwell token.
internal const val HOME_BACKDROP_REST_MS = 300L

// Lone poster dimensions on Continue watching (matching the title page's lone poster, clear of the words and row).
private const val CW_LONE_POSTER_WIDTH = 290
private const val CW_LONE_POSTER_HEIGHT = 435

// Semantics properties so tests can inspect the settled card, shade strengths, and crossfade progress without flags.
internal val HomeBackdropCardKey = SemanticsPropertyKey<CardKey?>("HomeBackdropCardKey")
internal var SemanticsPropertyReceiver.homeBackdropCardKey by HomeBackdropCardKey
internal val HomeShadeStrengthsKey = SemanticsPropertyKey<HomeShadeStrengths>("HomeShadeStrengths")
internal var SemanticsPropertyReceiver.homeShadeStrengths by HomeShadeStrengthsKey
internal val HomeCrossfadeKey = SemanticsPropertyKey<Float>("HomeCrossfade")
internal var SemanticsPropertyReceiver.homeCrossfade by HomeCrossfadeKey

internal val LocalHeldDirectionKeys = staticCompositionLocalOf { HeldDirectionKeys() }

// Tracks D-pad direction keys currently held down. Because Android's first key repeat can arrive later than 300 ms,
// a key stays marked held from ACTION_DOWN until ACTION_UP, so the 300 ms rest starts only after release.
// Fed from MainActivity.dispatchKeyEvent so a key whose KeyDown moves focus out of Home (such as Left into the side
// menu) still receives its matching KeyUp and never wedges the backdrop.
internal class HeldDirectionKeys {
    private val held = mutableSetOf<Int>()
    var isHeld by mutableStateOf(false)
        private set

    fun onKey(event: KeyEvent) = onAndroidKey(event.nativeKeyEvent)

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
//   - Crossfade runs inside `fadeScope` so canceling a transition never leaves a fade half-done; newer commits wait
//     for any active fade to finish.
internal class HomeBackdropController(
    private val fadeScope: CoroutineScope,
    initialCard: SampleCard?,
    initialZone: HomeZone = HomeZone.Continue,
    initialColor: TitleColour = initialCard?.let { nameColour(it.title) } ?: TitleColour.Neutral,
    initialPicture: StagePicture? = null,
    initialStrengths: HomeShadeStrengths = HomeShadeStrengths.Safe,
    initialLonePoster: Boolean = false,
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

    // 1f when settled; animates 0f -> 1f during a crossfade.
    val crossfade = Animatable(1f)

    // Monotonic version counter so a late answer from an older card never overwrites a newer target.
    private var requestId = 0

    // Runs in `fadeScope` so key changes or cancellations never freeze a fade halfway through.
    private var fadeJob: Job? = null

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
        if (isKeyHeld) return
        val sameTarget = target?.cardKey() == shown.card?.cardKey() && zone == shown.zone
        if (!forceReload && sameTarget) {
            // Returning to the card already shown cancels any pending request and starts no fade; any running fade
            // continues untouched inside `fadeScope`.
            requestId++
            return
        }
        val thisRequest = ++requestId
        if (restMs > 0L) {
            delay(restMs)
            if (thisRequest != requestId) return
        }
        if (target == null) {
            commit(
                thisRequest,
                HomeBackdropFrame(null, zone, null, TitleColour.Neutral, HomeShadeStrengths.Safe, false),
                reducedMotion,
                crossfadeMs,
                onSettled,
            )
            return
        }
        val prepared = prepare(target, zone)
        if (thisRequest != requestId) return
        commit(thisRequest, prepared.frame, reducedMotion, crossfadeMs, onSettled)
        val retry = prepared.retryLater ?: return
        val arrived = retry() ?: return
        if (thisRequest != requestId) return
        commit(thisRequest, arrived, reducedMotion, crossfadeMs, onSettled)
    }

    private suspend fun commit(
        thisRequest: Int,
        next: HomeBackdropFrame,
        reducedMotion: Boolean,
        crossfadeMs: Int,
        onSettled: (SampleCard?) -> Unit,
    ) {
        fadeJob?.join()
        if (thisRequest != requestId) return
        if (reducedMotion || crossfadeMs <= 0) {
            previous = null
            shown = next
            crossfade.snapTo(1f)
            onSettled(next.card)
            return
        }
        fadeJob = fadeScope.launch {
            previous = shown
            shown = next
            onSettled(next.card)
            crossfade.snapTo(0f)
            crossfade.animateTo(1f, tween(crossfadeMs, easing = standardEasing(Tokens)))
            previous = null
        }
    }
}

// Resolves a card's color, optional 1920x1080 wide picture, and precomputed fixed-place shade strengths before the
// crossfade starts. On `Fetched.Later`, returns the ground immediately with a background retry so an unready server
// picture never blocks other cards or traps the previous picture under the new title.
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
    focusRing: Color = Color(0xFFF29AC0),
): PreparedBackdrop {
    val colorPic = card.art.poster ?: card.art.wide
    val color = if (colorPic == null) {
        nameColour(card.title)
    } else {
        KeptColours.kept(source.server, colorPic)
            ?: KeptColours.load(source.server, colorPic) { Pictures.fetchBytes(source, it) }
            ?: nameColour(card.title)
    }
    if (largeText) {
        return PreparedBackdrop(
            HomeBackdropFrame(card, zone, picture = null, color = color, strengths = HomeShadeStrengths.Safe, showLonePoster = false),
        )
    }
    val wideName = card.art.wide
    val lonePoster = zone == HomeZone.Continue && card.art.poster != null
    if (wideName == null) {
        return PreparedBackdrop(
            HomeBackdropFrame(card, zone, picture = null, color = color, strengths = HomeShadeStrengths.Safe, showLonePoster = lonePoster),
        )
    }
    return when (val result = loadHomeStagePictureOnce(source, wideName, width, height, rtl)) {
        is StageLoad.Ready -> {
            val strengths = resolveStrengths(source.server, wideName, width, height, rtl, result.picture, higherContrast, tones, textPrimary, textDisplay, focusRing)
            PreparedBackdrop(
                HomeBackdropFrame(card, zone, picture = result.picture, color = color, strengths = strengths, showLonePoster = false),
            )
        }
        StageLoad.Missing -> {
            PreparedBackdrop(
                HomeBackdropFrame(card, zone, picture = null, color = color, strengths = HomeShadeStrengths.Safe, showLonePoster = lonePoster),
            )
        }
        StageLoad.Later -> {
            val fallback = HomeBackdropFrame(card, zone, picture = null, color = color, strengths = HomeShadeStrengths.Safe, showLonePoster = false)
            PreparedBackdrop(
                frame = fallback,
                retryLater = {
                    val picture = retryHomeStagePicture(source, wideName, width, height, rtl) ?: return@PreparedBackdrop null
                    val strengths = resolveStrengths(source.server, wideName, width, height, rtl, picture, higherContrast, tones, textPrimary, textDisplay, focusRing)
                    HomeBackdropFrame(card, zone, picture = picture, color = color, strengths = strengths, showLonePoster = false)
                },
            )
        }
    }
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
): HomeShadeStrengths {
    if (higherContrast) return HomeShadeStrengths.Safe
    return HomeStrengthCache.get(server, name, width, height, rtl)
        ?: withContext(Dispatchers.Default) {
            computeHomeStrengths(picture.bitmap, tones, textPrimary, textDisplay, rtl, focusRing)
        }.also { HomeStrengthCache.put(server, name, width, height, rtl, it) }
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
    val refetch = suspend { (Pictures.fetchBytes(source, name) as? Fetched.Bytes)?.bytes }
    val startedGeneration = Pictures.generation()
    var later = false
    val picture = Pictures.withFetchedBytes(source, name) { fetched ->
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
// ground, shade strength never steps, and a leaving lone poster fades cleanly.
@Composable
internal fun HomeBackdrop(
    controller: HomeBackdropController,
    displayZone: () -> HomeZone,
    largeText: Boolean,
) {
    if (largeText) return
    val shown = controller.shown
    val prev = controller.previous
    val fade = controller.crossfade.value
    val unit = with(LocalDensity.current) { 1.tvDp.toPx() }
    val zone = displayZone()
    Box(
        Modifier
            .fillMaxSize()
            .clearAndSetSemantics {
                homeBackdropCardKey = shown.card?.cardKey()
                homeShadeStrengths = shown.strengths
                homeCrossfade = fade
            },
    ) {
        if (prev != null && fade < 1f) {
            // Keep the outgoing layer opaque under an incoming wide picture so the mix never dips toward the ground;
            // when the incoming frame has no wide picture, fade the outgoing layer out over the ground instead.
            val prevAlpha = if (shown.picture != null) 1f else 1f - fade
            BackdropLayer(prev, zone, alpha = prevAlpha, unit = unit)
        }
        BackdropLayer(shown, zone, alpha = if (prev != null) fade else 1f, unit = unit)
    }
}

@Composable
private fun BackdropLayer(frame: HomeBackdropFrame, zone: HomeZone, alpha: Float, unit: Float) {
    if (frame.picture == null && !frame.showLonePoster) return
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                this.alpha = alpha
                compositingStrategy = CompositingStrategy.Offscreen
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
            HomeShade(strengths = frame.strengths, zone = zone, unit = unit)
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
            wideName?.let { HomeStrengthCache.get(source.server, it, size.first, size.second, rtl) }
                ?: HomeShadeStrengths.Safe
        }
        val initialLone = !largeText && initialZone == HomeZone.Continue &&
            initialCard?.art?.wide == null && initialCard?.art?.poster != null
        HomeBackdropController(fadeScope, initialCard, initialZone, knownColor, cachedPicture, cachedStrengths, initialLone)
    }

    val openingNeedsLoad = remember(source.server) {
        val wideName = if (!largeText) initialCard?.art?.wide else null
        booleanArrayOf(
            initialCard != null &&
                !largeText &&
                wideName != null &&
                (controller.shown.picture == null || (!higherContrast && HomeStrengthCache.get(source.server, wideName, size.first, size.second, rtl) == null)),
        )
    }

    val currentReduced by rememberUpdatedState(reducedMotion)
    val currentLarge by rememberUpdatedState(largeText)
    val currentContrast by rememberUpdatedState(higherContrast)
    LaunchedEffect(home, source.server, size, rtl) {
        snapshotFlow { Triple(home.activeCard, home.activeZone, heldKeys.isHeld) }
            .distinctUntilChanged()
            .collectLatest { (card, zone, held) ->
                val isOpening = openingNeedsLoad[0]
                if (isOpening) openingNeedsLoad[0] = false
                controller.requestTransition(
                    target = card,
                    zone = zone,
                    isKeyHeld = held,
                    reducedMotion = currentReduced,
                    crossfadeMs = tokens.sysMotionDurationCrossfade,
                    restMs = if (isOpening) 0L else HOME_BACKDROP_REST_MS,
                    forceReload = isOpening,
                    prepare = { nextCard, nextZone ->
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
                        )
                    },
                    onSettled = { home.settledCard = it },
                )
            }
    }

    DisposableEffect(heldKeys) {
        onDispose { heldKeys.clear() }
    }
    return controller
}
