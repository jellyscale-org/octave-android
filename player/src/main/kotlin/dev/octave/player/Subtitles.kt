package dev.octave.player

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.text.SpannableString
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.ViewGroup
import android.view.accessibility.CaptioningManager
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import kotlin.math.roundToInt

/** How subtitles look. Both start as the device's caption settings say. */
data class SubtitleLook(
    val size: SubtitleSize = SubtitleSize.SAME_AS_DEVICE,
    val style: SubtitleStyle = SubtitleStyle.SAME_AS_DEVICE,
)

/** The named sizes are Android TV's caption sizes; its smallest is left out, as too small to read on a TV. */
enum class SubtitleSize(internal val scale: Float?) {
    SAME_AS_DEVICE(null),
    SMALL(0.5f),
    NORMAL(1f),
    LARGE(1.5f),
    VERY_LARGE(2f),
}

enum class SubtitleStyle { SAME_AS_DEVICE, WHITE_WITH_OUTLINE, WHITE_ON_BLACK, YELLOW_ON_BLACK }

/**
 * Fills [container] with a line of [text] as subtitles with [look] would show over a picture
 * [pictureHeightPx] high. Call it again when the look or the device's caption settings change.
 */
@OptIn(UnstableApi::class)
fun showSubtitleSample(container: ViewGroup, text: String, look: SubtitleLook, pictureHeightPx: Int) {
    val view = SubtitleView(container.context)
    view.apply(look)
    view.setFixedTextSize(TypedValue.COMPLEX_UNIT_PX, textFraction(container.context, look.size) * pictureHeightPx)
    view.setCues(listOf(Cue.Builder().setText(text).build()))
    container.removeAllViews()
    container.addView(view, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
}

/** Draws the player's subtitles in a view of its own, following the device's caption settings as they change. */
@OptIn(UnstableApi::class)
internal class Subtitles(context: Context) {
    private val captions = context.getSystemService(CaptioningManager::class.java)
    private var view: LinesView? = null
    private var cues: List<Cue> = emptyList()
    private var styledCues: List<Cue> = emptyList()

    // Whether every cue stays where its file put it, whatever covers the picture's foot.
    private var ownPlaces = false

    var onTextBounds: ((List<SubtitleTextBounds>) -> Unit)? = null
        set(value) {
            field = value
            view?.onTextBounds = value
            if (view == null) value?.invoke(emptyList())
        }

    var look = SubtitleLook()
        set(value) {
            field = value
            view?.apply(value)
            styledCues = styled(cues)
            place()
        }

    var covered = 0f
        set(value) {
            field = value
            place()
        }

    private val settingsListener = object : CaptioningManager.CaptioningChangeListener() {
        override fun onEnabledChanged(enabled: Boolean) = restyle()

        override fun onFontScaleChanged(fontScale: Float) = restyle()

        override fun onUserStyleChanged(userStyle: CaptioningManager.CaptionStyle) = restyle()
    }

    fun show(container: ViewGroup?) {
        view?.let { old ->
            old.onTextBounds = null
            captions.removeCaptioningChangeListener(settingsListener)
            (old.parent as? ViewGroup)?.removeView(old)
        }
        view = null
        if (container == null) {
            onTextBounds?.invoke(emptyList())
            return
        }
        val next = LinesView(container.context)
        next.onTextBounds = onTextBounds
        next.apply(look)
        container.addView(next, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        captions.addCaptioningChangeListener(settingsListener)
        view = next
        place()
    }

    /** [ownPlaces]: the track is styled, so its cues keep the places it gives them. Pictures of text always do. */
    fun draw(next: List<Cue>, ownPlaces: Boolean) {
        cues = next
        styledCues = styled(next)
        this.ownPlaces = ownPlaces
        place()
    }

    private fun place() {
        val stays = ownPlaces || cues.any { it.bitmap != null }
        view?.show(styledCues, foot = if (stays) 0f else footShare(covered))
    }

    // A style the viewer chose wins over the file's colours.
    private fun styled(cues: List<Cue>): List<Cue> {
        if (look.style == SubtitleStyle.SAME_AS_DEVICE) return cues
        return cues.map { it.withoutOwnColours() }
    }

    private fun restyle() {
        view?.apply(look)
    }
}

// Media3 1.11.1 workaround: `SubtitleView` bottom padding only moves cues with no line, and `WebvttSubtitle.getCues`
// gives every plain WebVTT cue one. It does keep cues inside its view, so the view itself ends above the foot while
// keeping each cue's text size and relative position.
@OptIn(UnstableApi::class)
private class LinesView(context: Context) : FrameLayout(context) {
    private val lines = SubtitleView(context)
    private var textShare = 0f
    private var typeface: Typeface? = null
    private var cues: List<Cue> = emptyList()
    private var shownCues: List<Cue> = emptyList()
    private var foot = 0f
    private var lastWidth = 0
    private var lastHeight = 0
    private var lastReported: List<SubtitleTextBounds> = emptyList()

    var onTextBounds: ((List<SubtitleTextBounds>) -> Unit)? = null
        set(value) {
            field = value
            value?.invoke(lastReported)
        }

    init {
        // Lines too tall for the room left run on over what covers the picture instead of clipping.
        // Media3 1.11.1 workaround: `SubtitlePainter` sends only percentage-positioned cues near the foot off the top.
        clipChildren = false
        lines.clipChildren = false
        addView(lines, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    fun apply(look: SubtitleLook) {
        lines.apply(look)
        textShare = textFraction(context, look.size)
        typeface = captionTypeface(context, look.style)
        reportBounds(lastWidth, lastHeight)
        requestLayout()
    }

    // `foot`: the share of the picture's height, from its foot, that the cues end above.
    fun show(cues: List<Cue>, foot: Float) {
        // The same list, not an equal one: equal cues can still differ in their colours.
        if (cues === this.cues && foot == this.foot) return
        val shown = if (foot == 0f) cues else cues.map { it.inTheUpper(1 - foot) }
        val footChanged = foot != this.foot
        this.cues = cues
        this.shownCues = shown
        this.foot = foot
        lines.setCues(shown)
        reportBounds(lastWidth, lastHeight)
        if (footChanged) requestLayout()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)
        lines.setFixedTextSize(TypedValue.COMPLEX_UNIT_PX, textShare * height)
        (lines.layoutParams as LayoutParams).bottomMargin = (height * foot).roundToInt()
        lastWidth = width
        lastHeight = height
        reportBounds(width, height)
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    private fun reportBounds(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        val parentHeight = (height - (height * foot).roundToInt()).coerceAtLeast(1)
        val bounds = measureTextBounds(shownCues, width, height, parentHeight, textShare * height, typeface)
        if (bounds == lastReported) return
        lastReported = bounds
        onTextBounds?.invoke(bounds)
    }
}

// The cue at its same place on the picture, given in a view only `share` of the picture's height. A cue with no line
// takes the last, as Media3 holds only cues with one inside its view.
// shortcut: two cues at places of their own that would both end below the view end at the same place, one over the
// other. Stack them if a film is found that shows two such cues at once.
@OptIn(UnstableApi::class)
private fun Cue.inTheUpper(share: Float): Cue {
    if (line == Cue.DIMEN_UNSET) return buildUpon().setLine(-1f, Cue.LINE_TYPE_NUMBER).build()
    if (lineType != Cue.LINE_TYPE_FRACTION) return this
    return buildUpon().setLine(lineInTheUpper(share), Cue.LINE_TYPE_FRACTION).build()
}

// Media3 1.11.1 workaround: `CanvasSubtitleOutput` draws vertical cues across with lines counted up from the foot.
@OptIn(UnstableApi::class)
private fun Cue.lineInTheUpper(share: Float): Float {
    if (verticalType == Cue.TYPE_UNSET) return line / share
    return 1 - (1 - line) / share
}

// Turning off the view's embedded styles would drop italics too, which can carry meaning.
@OptIn(UnstableApi::class)
private fun Cue.withoutOwnColours(): Cue {
    val words = text ?: return this
    val plain = SpannableString(words)
    val colours = listOf(ForegroundColorSpan::class.java, BackgroundColorSpan::class.java)
        .flatMap { kind -> plain.getSpans(0, plain.length, kind).asList() }
    colours.forEach(plain::removeSpan)
    return buildUpon().setText(plain).clearWindowColor().build()
}

@OptIn(UnstableApi::class)
private fun SubtitleView.apply(look: SubtitleLook) {
    // A file's own text sizes would override the size the viewer or the device asked for.
    setApplyEmbeddedFontSizes(false)
    when (look.style) {
        SubtitleStyle.SAME_AS_DEVICE -> setUserDefaultStyle()
        SubtitleStyle.WHITE_WITH_OUTLINE -> setStyle(captionStyle(Color.WHITE, Color.TRANSPARENT, CaptionStyleCompat.EDGE_TYPE_OUTLINE))
        SubtitleStyle.WHITE_ON_BLACK -> setStyle(captionStyle(Color.WHITE, Color.BLACK, CaptionStyleCompat.EDGE_TYPE_NONE))
        SubtitleStyle.YELLOW_ON_BLACK -> setStyle(captionStyle(Color.YELLOW, Color.BLACK, CaptionStyleCompat.EDGE_TYPE_NONE))
    }
}

// Where the lines end, as a share of the picture's height above its foot: Media3's usual distance above the foot of the
// part left uncovered.
@OptIn(UnstableApi::class)
private fun footShare(covered: Float) = covered + SubtitleView.DEFAULT_BOTTOM_PADDING_FRACTION * (1 - covered)

/** The text's height as a share of the picture's. */
@OptIn(UnstableApi::class)
private fun textFraction(context: Context, size: SubtitleSize): Float {
    val captions = context.getSystemService(CaptioningManager::class.java)
    val deviceScale = if (captions.isEnabled) captions.fontScale else 1f
    return SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * (size.scale ?: deviceScale)
}

private fun captionTypeface(context: Context, style: SubtitleStyle): Typeface? {
    if (style != SubtitleStyle.SAME_AS_DEVICE) return null
    val captions = context.getSystemService(CaptioningManager::class.java)
    return if (captions.isEnabled) captions.userStyle.typeface else null
}

@OptIn(UnstableApi::class)
private fun captionStyle(text: Int, background: Int, edge: Int) =
    CaptionStyleCompat(text, background, Color.TRANSPARENT, edge, Color.BLACK, null)
