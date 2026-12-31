package dev.octave.tv.home

import android.graphics.Bitmap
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.type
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext
import dev.octave.design.OctaveTokensTvDark as Tokens

// Focus must rest this long before Home's picture, ground, and shade follow. Kept local beside Home rather than
// changing the shared 250 ms dwell token.
internal const val HOME_BACKDROP_REST_MS = 300L

// Lone poster dimensions on Continue watching (matching the title page's lone poster, clear of the words and row).
private const val CW_LONE_POSTER_WIDTH = 290
private const val CW_LONE_POSTER_HEIGHT = 435

// Semantics properties so tests can inspect the settled card, shade strengths, and backdrop state without test flags.
internal val HomeBackdropCardKey = SemanticsPropertyKey<CardKey?>("HomeBackdropCardKey")
internal var SemanticsPropertyReceiver.homeBackdropCardKey by HomeBackdropCardKey
internal val HomeShadeStrengthsKey = SemanticsPropertyKey<HomeShadeStrengths>("HomeShadeStrengths")
internal var SemanticsPropertyReceiver.homeShadeStrengths by HomeShadeStrengthsKey
internal val HomeCrossfadeKey = SemanticsPropertyKey<Float>("HomeCrossfade")
internal var SemanticsPropertyReceiver.homeCrossfade by HomeCrossfadeKey

internal val LocalHeldDirectionKeys = staticCompositionLocalOf { HeldDirectionKeys() }

// Tracks D-pad direction keys currently held down. Because Android's first key repeat can arrive later than 300 ms,
// we mark a key held from ACTION_DOWN until ACTION_UP, so the 300 ms rest starts only after release.
// Fed from MainActivity.dispatchKeyEvent so a key whose KeyDown moves focus out of Home (for example Left into the
// side menu) still receives its matching KeyUp and never wedges the backdrop.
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

// One resolved backdrop ready to display: its card, optional decoded wide picture, ambient color, and precomputed
// fixed-place shade strengths (already calculated before any crossfade begins).
internal data class HomeBackdropFrame(
    val card: SampleCard?,
    val picture: StagePicture?,
    val color: TitleColour,
    val strengths: HomeShadeStrengths,
    val showLonePoster: Boolean,
)

// Pure coordinator for Home's three-clock backdrop rule:
//   - Immediate: words/facts change with focus (outside this controller).
//   - 300 ms rest (paused while any direction key is held): picture + ground + shade strength load off the main thread.
//   - 320 ms crossfade (instant with reduced motion): committed only once picture & strengths are ready.
// Going back to the card already shown cancels any pending work and starts no fade.
internal class HomeBackdropController(
    initialCard: SampleCard?,
    initialColor: TitleColour = initialCard?.let { nameColour(it.title) } ?: TitleColour.Neutral,
    initialPicture: StagePicture? = null,
    initialStrengths: HomeShadeStrengths = HomeShadeStrengths.Safe,
    initialLonePoster: Boolean = false,
) {
    var shown by mutableStateOf(
        HomeBackdropFrame(
            card = initialCard,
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

    // Loads and transitions to `target` after `HOME_BACKDROP_REST_MS`. Calling again cancels the previous suspend call.
    suspend fun requestTransition(
        target: SampleCard?,
        zone: HomeZone,
        isKeyHeld: Boolean,
        largeText: Boolean,
        reducedMotion: Boolean,
        crossfadeMs: Int,
        prepare: suspend (SampleCard, HomeZone) -> HomeBackdropFrame,
        onSettled: (SampleCard?) -> Unit,
    ) {
        if (isKeyHeld) return
        val targetKey = target?.cardKey()
        val shownKey = shown.card?.cardKey()
        val wantsLonePoster = !largeText && zone == HomeZone.Continue && target?.art?.wide == null && target?.art?.poster != null
        if (targetKey == shownKey && wantsLonePoster == shown.showLonePoster) {
            // Returning to the title already shown starts no fade and cancels any earlier pending target.
            requestId++
            return
        }
        val thisRequest = ++requestId
        delay(HOME_BACKDROP_REST_MS)
        if (thisRequest != requestId) return
        if (target == null) {
            commit(
                HomeBackdropFrame(null, null, TitleColour.Neutral, HomeShadeStrengths.Safe, false),
                reducedMotion,
                crossfadeMs,
                onSettled,
            )
            return
        }
        val prepared = prepare(target, zone)
        if (thisRequest != requestId) return
        commit(prepared, reducedMotion, crossfadeMs, onSettled)
    }

    // Commits a frame prepared for frame 1 (opening or restored state) immediately with no rest or fade.
    fun showImmediately(frame: HomeBackdropFrame, onSettled: (SampleCard?) -> Unit) {
        requestId++
        previous = null
        shown = frame
        onSettled(frame.card)
    }

    // Fades in a wide picture that arrived late (e.g. after Fetched.Later) on the opening Home screen.
    suspend fun fadeInInitial(
        frame: HomeBackdropFrame,
        reducedMotion: Boolean,
        crossfadeMs: Int,
        onSettled: (SampleCard?) -> Unit,
    ) {
        requestId++
        commit(frame, reducedMotion, crossfadeMs, onSettled)
    }

    private suspend fun commit(
        next: HomeBackdropFrame,
        reducedMotion: Boolean,
        crossfadeMs: Int,
        onSettled: (SampleCard?) -> Unit,
    ) {
        if (reducedMotion || crossfadeMs <= 0) {
            previous = null
            shown = next
            crossfade.snapTo(1f)
            onSettled(next.card)
            return
        }
        previous = shown
        shown = next
        onSettled(next.card)
        crossfade.snapTo(0f)
        crossfade.animateTo(1f, tween(crossfadeMs, easing = standardEasing(OctaveTokensDefault)))
        previous = null
    }
}

private val OctaveTokensDefault = dev.octave.design.OctaveTokensTvDark

// Resolves a card's color, optional 1920x1080 wide picture, and precomputed fixed-place shade strengths before the
// crossfade starts. Never throws; on missing/failed image returns picture=null with Safe fallback.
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
): HomeBackdropFrame {
    val colorPic = card.art.poster ?: card.art.wide
    val color = if (colorPic == null) {
        nameColour(card.title)
    } else {
        KeptColours.kept(source.server, colorPic)
            ?: KeptColours.load(source.server, colorPic) { Pictures.fetchBytes(source, it) }
            ?: nameColour(card.title)
    }
    if (largeText) {
        return HomeBackdropFrame(card, picture = null, color = color, strengths = HomeShadeStrengths.Safe, showLonePoster = false)
    }
    val wideName = card.art.wide
    if (wideName == null) {
        val lonePoster = zone == HomeZone.Continue && card.art.poster != null
        return HomeBackdropFrame(card, picture = null, color = color, strengths = HomeShadeStrengths.Safe, showLonePoster = lonePoster)
    }
    val picture = loadHomeStagePicture(source, wideName, width, height, rtl)
    if (picture == null) {
        // Failed wide picture: fall back to lone poster on CW or ground on poster rows so old picture never sticks.
        val lonePoster = zone == HomeZone.Continue && card.art.poster != null
        return HomeBackdropFrame(card, picture = null, color = color, strengths = HomeShadeStrengths.Safe, showLonePoster = lonePoster)
    }
    val strengths = if (higherContrast) {
        HomeShadeStrengths.Safe
    } else {
        HomeStrengthCache.get(source.server, wideName, width, height, rtl)
            ?: withContext(Dispatchers.Default) {
                computeHomeStrengths(picture.bitmap, tones, textPrimary, textDisplay, rtl, focusRing)
            }.also { HomeStrengthCache.put(source.server, wideName, width, height, rtl, it) }
    }
    return HomeBackdropFrame(card, picture = picture, color = color, strengths = strengths, showLonePoster = false)
}

// Loads/decodes a full-screen wide picture using the shared StagePictures LRU and decode limits, retrying with
// exponential backoff while the server answers Fetched.Later.
private suspend fun loadHomeStagePicture(
    source: PictureSource,
    name: String,
    width: Int,
    height: Int,
    rtl: Boolean,
): StagePicture? {
    StagePictures.cached(source.server, name, width, height, rtl)?.let { return it }
    val refetch = suspend { (Pictures.fetchBytes(source, name) as? Fetched.Bytes)?.bytes }
    var wait = FIRST_RETRY_WAIT_MS
    while (true) {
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
            return picture
        }
        if (!later) return null
        delay(wait)
        wait = (wait * 2).coerceAtMost(LONGEST_RETRY_WAIT_MS)
    }
}

// Draws Home's full-screen backdrop with one crossfade (picture + shade), plus lone poster on Continue watching when
// a title only has a poster.
@Composable
internal fun HomeBackdrop(
    controller: HomeBackdropController,
    fromZone: () -> HomeZone,
    toZone: () -> HomeZone,
    glideProgress: () -> Float,
    largeText: Boolean,
    higherContrast: Boolean,
) {
    if (largeText) return
    val shown = controller.shown
    val prev = controller.previous
    val fade = controller.crossfade.value
    val unit = with(LocalDensity.current) { 1.tvDp.toPx() }
    val effectiveStrengths = remember(shown.strengths, prev?.strengths, fade, higherContrast) {
        if (higherContrast) {
            HomeShadeStrengths.Safe
        } else if (prev == null || fade >= 1f) {
            shown.strengths
        } else if (fade <= 0f) {
            prev.strengths
        } else {
            HomeShadeStrengths(
                rail = transitionStrength(prev.strengths.rail, shown.strengths.rail, fade),
                cwWords = transitionStrength(prev.strengths.cwWords, shown.strengths.cwWords, fade),
                cwRow = transitionStrength(prev.strengths.cwRow, shown.strengths.cwRow, fade),
                posterWords = transitionStrength(prev.strengths.posterWords, shown.strengths.posterWords, fade),
                posterRow = transitionStrength(prev.strengths.posterRow, shown.strengths.posterRow, fade),
            )
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            .clearAndSetSemantics {
                homeBackdropCardKey = shown.card?.cardKey()
                homeShadeStrengths = effectiveStrengths
                homeCrossfade = fade
            },
    ) {
        // Outgoing backdrop layer during crossfade.
        if (prev != null && fade < 1f) {
            BackdropLayer(prev, alpha = 1f - fade)
        }
        // Incoming / settled backdrop layer.
        BackdropLayer(shown, alpha = if (prev != null) fade else 1f)
        // Shade patches drawn only when a wide picture is on screen (ground alone and lone poster need no shade).
        val anyWide = shown.picture != null || (prev != null && prev.picture != null && fade < 1f)
        if (anyWide) {
            HomeShade(
                strengths = { effectiveStrengths },
                fromZone = fromZone,
                toZone = toZone,
                glideProgress = glideProgress,
                unit = unit,
            )
        }
        // Lone poster sits at the trailing safe edge above Continue watching, never under the shade.
        if (shown.showLonePoster && shown.card != null) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = if (prev != null) fade else 1f }
                    .padding(top = Tokens.sysSpaceInsetY.tvDp, end = Tokens.sysSpaceInsetX.tvDp),
                contentAlignment = Alignment.TopEnd,
            ) {
                Artwork(
                    shown.card.title,
                    shown.card.art,
                    wide = false,
                    CW_LONE_POSTER_WIDTH.tvDp,
                    CW_LONE_POSTER_HEIGHT.tvDp,
                    corner = OctaveCorners.small,
                )
            }
        }
    }
}

@Composable
private fun BackdropLayer(frame: HomeBackdropFrame, alpha: Float) {
    val picture = frame.picture ?: return
    val bitmap = remember(picture) { picture.bitmap.asImageBitmap() }
    Image(
        bitmap = bitmap,
        contentDescription = null,
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { this.alpha = alpha },
        contentScale = ContentScale.FillBounds,
    )
}

// Connects `HomeBackdropController` to Home's active card, key-hold tracker, picture source, and reduced motion.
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
    val size = remember(density) {
        with(density) { STAGE_WIDTH.tvDp.roundToPx() to HOME_STAGE_HEIGHT.tvDp.roundToPx() }
    }
    val textPrimary = OctaveColors.textPrimary
    val textDisplay = OctaveColors.textDisplay
    val focusRingColor = OctaveColors.focusRing
    val initialCard = home.settledCard ?: home.activeCard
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
        val initialLone = !largeText && home.activeZone == HomeZone.Continue &&
            initialCard?.art?.wide == null && initialCard?.art?.poster != null
        HomeBackdropController(initialCard, knownColor, cachedPicture, cachedStrengths, initialLone)
    }

    // Track whether the opening card still needs an uncached async load (skipped if already cached on frame 1).
    val initialPrepared = remember(source.server) {
        val wideName = if (!largeText) initialCard?.art?.wide else null
        mutableStateOf(
            initialCard == null ||
                largeText ||
                wideName == null ||
                (controller.shown.picture != null && (higherContrast || HomeStrengthCache.get(source.server, wideName, size.first, size.second, rtl) != null)),
        )
    }
    LaunchedEffect(source.server, initialCard, largeText, higherContrast) {
        if (initialPrepared.value || initialCard == null) return@LaunchedEffect
        val frame = prepareBackdropFrame(
            initialCard,
            home.activeZone,
            source,
            size.first,
            size.second,
            rtl,
            largeText,
            higherContrast,
            tones,
            textPrimary,
            textDisplay,
            focusRingColor,
        )
        initialPrepared.value = true
        if (home.activeCard?.cardKey() == initialCard.cardKey()) {
            if (frame.picture != null && !reducedMotion && tokens.sysMotionDurationCrossfade > 0) {
                controller.fadeInInitial(frame, reducedMotion, tokens.sysMotionDurationCrossfade) {
                    home.settledCard = it
                }
            } else {
                controller.showImmediately(frame) { home.settledCard = it }
            }
        }
    }

    // Watch active card + key-hold changes and run the 300 ms rest -> precompute -> 320 ms crossfade rule.
    val currentReduced by rememberUpdatedState(reducedMotion)
    val currentLarge by rememberUpdatedState(largeText)
    val currentContrast by rememberUpdatedState(higherContrast)
    LaunchedEffect(home, source.server, size, rtl) {
        snapshotFlow { Triple(home.activeCard, home.activeZone, heldKeys.isHeld) to initialPrepared.value }
            .distinctUntilChanged()
            .collectLatest { (state, ready) ->
                if (!ready) return@collectLatest
                val (card, zone, held) = state
                controller.requestTransition(
                    target = card,
                    zone = zone,
                    isKeyHeld = held,
                    largeText = currentLarge,
                    reducedMotion = currentReduced,
                    crossfadeMs = tokens.sysMotionDurationCrossfade,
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
