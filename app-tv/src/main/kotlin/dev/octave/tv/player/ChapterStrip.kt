package dev.octave.tv.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import dev.octave.playback.FilmChapter
import dev.octave.playback.chapterPlaying
import dev.octave.tv.NoChasing
import dev.octave.tv.R
import dev.octave.tv.moveToItem
import dev.octave.tv.pictures.DrawnPicture
import dev.octave.tv.pictures.PictureState
import dev.octave.tv.pictures.rememberPictureState
import dev.octave.tv.sharedWords
import dev.octave.tv.title.factPair
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveCorners
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.cornerShape
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.isReducedMotion
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

private val PICTURE_WIDTH = 320.tvDp
private val PICTURE_HEIGHT = 180.tvDp
private val PICTURES_APART = 28.tvDp
private val NAME_BELOW = 18.tvDp

// From the track's top edge to the pictures, and from its room's foot, which the thumb needs, to the same.
private val TRACK_TO_PICTURES = 52.tvDp
private val ROOM_TO_PICTURES = TRACK_TO_PICTURES + TRACK_INSET - TRACK_AREA

private val CHAPTERS_APART = 6.tvDp
private val FOCUSED_TRACK = 20.tvDp
private val FOCUSED_CORNER = 4.tvDp

private val TILE = Color(0xFF26313D)
private val TILE_EDGE = 1.tvDp
private const val TILE_EDGE_ALPHA = 0.14f
private val NAME_STYLE = OctaveType.cardTitle.copy(fontWeight = FontWeight.SemiBold)
private val NUMBER_STYLE = OctaveType.subheading.copy(fontSize = 22.sp, fontWeight = FontWeight.SemiBold)

// The chapters are open: shown, and the film can play.
internal val PlayerControls.chaptersOpen: Boolean get() = shown == Shown.Chapters && !failed

// The film's chapters in the bar's place, on its scrim: the timeline, parted at each chapter, over a row of their
// pictures. Always composed, like the bar, so that a key can focus a chapter in the same step as the strip opens;
// closed, it draws nothing, asks for no picture, and stands at the chapter playing, where it opens.
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun BoxScope.ChapterStrip(controls: PlayerControls) {
    if (!controls.hasChapters) return
    val strip = controls.chapterStrip
    val open = controls.chaptersOpen
    val playing by remember(controls) { derivedStateOf { chapterPlaying(controls.chapters, controls.positionMs) } }
    val leading = restsAt(if (open) strip.focused else playing ?: 0)
    val jumps = !open || isReducedMotion()
    LaunchedEffect(strip.chapters, leading, jumps) { strip.scroll.moveToItem(leading, jumps) }
    Column(
        Modifier
            .align(Alignment.BottomStart)
            .fillMaxWidth()
            .onGloballyPositioned { strip.top = it.positionInRoot().y }
            .drawWithContent { if (open) drawContent() }
            .then(if (open) Modifier else Modifier.clearAndSetSemantics {})
            .padding(top = BAND_TOP - TRACK_INSET, bottom = Tokens.sysSpaceInsetY.tvDp),
    ) {
        ChapterTimeline(controls)
        CompositionLocalProvider(LocalBringIntoViewSpec provides NoChasing) {
            LazyRow(
                Modifier.fillMaxWidth().padding(top = ROOM_TO_PICTURES),
                state = strip.scroll,
                contentPadding = PaddingValues(horizontal = Tokens.sysSpaceInsetX.tvDp),
                horizontalArrangement = Arrangement.spacedBy(PICTURES_APART),
            ) {
                itemsIndexed(controls.chapters) { index, chapter ->
                    ChapterCard(controls, index, chapter, playing = index == playing)
                }
            }
        }
    }
}

@Composable
private fun ChapterCard(controls: PlayerControls, index: Int, chapter: FilmChapter, playing: Boolean) {
    val strip = controls.chapterStrip
    val open = controls.chaptersOpen
    val name = chapter.name ?: sharedWords(SharedR.string.format_chapter_untitled, "number" to index + 1)
    val spoken = listOfNotNull(
        name,
        spokenClockOf(chapter.startMs),
        if (playing) stringResource(R.string.chapter_playing) else null,
        sharedWords(SharedR.string.home_card_position, "position" to index + 1, "count" to controls.chapters.size),
    ).joinToString(", ")
    var focused by remember { mutableStateOf(false) }
    val awaited = open && strip.focused == index
    LaunchedEffect(awaited) { if (awaited && !focused) strip.requester(index).requestFocus() }
    Column(
        Modifier
            .width(PICTURE_WIDTH)
            .focusRequester(strip.requester(index))
            .focusProperties { canFocus = controls.chaptersOpen }
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) strip.focused = index
            }
            .semantics { contentDescription = spoken }
            .clickable(interactionSource = null, indication = null, role = Role.Button) { controls.playChapter(chapter) },
    ) {
        ChapterPicture(
            chapter.picture?.takeIf { open && it in strip.downloaded },
            number = index + 1,
            Modifier.focusRing(focused, OctaveColors.focusRing, OctaveCorners.poster),
        )
        OctaveText(name, NAME_STYLE, Modifier.padding(top = NAME_BELOW), color = OctaveColors.playerTextPrimary, maxLines = 1)
        StartTime(chapter.startMs, playing)
    }
}

// The chapter's picture, or the plain tile with its number.
@Composable
private fun ChapterPicture(name: String?, number: Int, modifier: Modifier) {
    val (width, height) = with(LocalDensity.current) { PICTURE_WIDTH.roundToPx() to PICTURE_HEIGHT.roundToPx() }
    val state = rememberPictureState(name?.let { DrawnPicture(it, width, height) })
    val shape = cornerShape(OctaveCorners.poster)
    val slot = modifier.size(PICTURE_WIDTH, PICTURE_HEIGHT).clip(shape)
    if (state is PictureState.Shown) {
        Image(state.picture, null, slot, contentScale = ContentScale.Crop)
        return
    }
    Box(
        slot.background(TILE).border(TILE_EDGE, Color.White.copy(alpha = TILE_EDGE_ALPHA), shape),
        contentAlignment = Alignment.Center,
    ) {
        // A picture on its way from the disk shows within a few frames, too few to read a number in.
        if (state == PictureState.Missing) {
            OctaveText(number.toString(), NUMBER_STYLE, color = OctaveColors.playerTextSecondary)
        }
    }
}

// "18:40", and "18:40 · Playing" under the chapter playing.
@Composable
private fun StartTime(startMs: Long, playing: Boolean) {
    val start = clockOf(startMs)
    val playingWord = stringResource(R.string.chapter_playing)
    val words = if (playing) factPair(start, playingWord) else start
    val strong = SpanStyle(OctaveColors.playerTextPrimary, fontWeight = FontWeight.SemiBold)
    val line = buildAnnotatedString {
        append(words)
        if (playing) words.indexOf(playingWord).let { addStyle(strong, it, it + playingWord.length) }
    }
    OctaveText(line, OctaveType.time, color = OctaveColors.playerTextSecondary, maxLines = 1)
}

// The timeline with a gap between chapters, the focused one's stretch thicker. Every chapter's card says its own start,
// so a screen reader is told nothing of it.
@Composable
private fun ChapterTimeline(controls: PlayerControls) {
    val colors = trackColors()
    val focusedColor = OctaveColors.playerTextPrimary
    Canvas(Modifier.fillMaxWidth().padding(horizontal = Tokens.sysSpaceInsetX.tvDp).height(TRACK_AREA)) {
        val duration = controls.lengthMs
        // What comes before the first chapter counts as its own.
        val edges = listOf(0f) + controls.chapters.drop(1).map { share(it.startMs, duration) } + 1f
        val loaded = share(controls.bufferedMs, duration)
        val place = duration?.let { share(controls.positionMs, it) }
        edges.zipWithNext().forEachIndexed { index, (from, to) ->
            val focused = index == controls.chapterStrip.focused
            stretch(from, to, focused) {
                if (focused) {
                    fill(focusedColor, 1f)
                } else {
                    fill(colors.track, 1f)
                    fill(colors.loaded, loaded)
                }
                fill(colors.fill, place ?: 0f)
            }
        }
        if (place != null) drawThumb(colors.thumb, place)
    }
}

// One chapter's stretch of the track, between shares of the film, which `content` fills. One too short for the gaps
// either side is still seen.
private fun DrawScope.stretch(from: Float, to: Float, focused: Boolean, content: DrawScope.() -> Unit) {
    val gap = CHAPTERS_APART.toPx()
    val left = size.width * from + if (from > 0f) gap / 2 else 0f
    val right = size.width * to - if (to < 1f) gap / 2 else 0f
    val height = (if (focused) FOCUSED_TRACK else TRACK_HEIGHT).toPx()
    val top = (size.height - height) / 2
    val corner = FOCUSED_CORNER.toPx()
    val outline = RoundRect(
        left = left,
        top = top,
        right = maxOf(right, left + gap),
        bottom = top + height,
        cornerRadius = CornerRadius(corner),
    )
    clipPath(Path().apply { addRoundRect(outline) }, block = content)
}

private fun DrawScope.fill(color: Color, to: Float) = drawRect(color, Offset.Zero, Size(size.width * to, size.height))
