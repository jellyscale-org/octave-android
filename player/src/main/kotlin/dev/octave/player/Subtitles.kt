package dev.octave.player

import android.content.Context
import android.graphics.Color
import android.text.SpannableString
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.ViewGroup
import android.view.accessibility.CaptioningManager
import androidx.annotation.OptIn
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView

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
    private var view: SubtitleView? = null
    private var cues: List<Cue> = emptyList()

    var look = SubtitleLook()
        set(value) {
            field = value
            view?.apply(value)
            view?.setCues(styled(cues))
        }

    var covered = 0f
        set(value) {
            field = value
            view?.setBottomPaddingFraction(footShare(value))
        }

    private val settingsListener = object : CaptioningManager.CaptioningChangeListener() {
        override fun onEnabledChanged(enabled: Boolean) = restyle()

        override fun onFontScaleChanged(fontScale: Float) = restyle()

        override fun onUserStyleChanged(userStyle: CaptioningManager.CaptionStyle) = restyle()
    }

    fun show(container: ViewGroup?) {
        view?.let { old ->
            captions.removeCaptioningChangeListener(settingsListener)
            (old.parent as? ViewGroup)?.removeView(old)
        }
        view = null
        if (container == null) return
        val next = SubtitleView(container.context)
        next.apply(look)
        next.setBottomPaddingFraction(footShare(covered))
        next.setCues(styled(cues))
        container.addView(next, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        captions.addCaptioningChangeListener(settingsListener)
        view = next
    }

    fun draw(next: List<Cue>) {
        cues = next
        view?.setCues(styled(next))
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
    setFractionalTextSize(textFraction(context, look.size))
    when (look.style) {
        SubtitleStyle.SAME_AS_DEVICE -> setUserDefaultStyle()
        SubtitleStyle.WHITE_WITH_OUTLINE -> setStyle(captionStyle(Color.WHITE, Color.TRANSPARENT, CaptionStyleCompat.EDGE_TYPE_OUTLINE))
        SubtitleStyle.WHITE_ON_BLACK -> setStyle(captionStyle(Color.WHITE, Color.BLACK, CaptionStyleCompat.EDGE_TYPE_NONE))
        SubtitleStyle.YELLOW_ON_BLACK -> setStyle(captionStyle(Color.YELLOW, Color.BLACK, CaptionStyleCompat.EDGE_TYPE_NONE))
    }
}

// Where lines with no place of their own end, as a share of the picture's height above its foot: Media3's usual
// distance above the foot of the part left uncovered. Media3 moves only those lines by it, and the text keeps its size.
@OptIn(UnstableApi::class)
private fun footShare(covered: Float) = covered + SubtitleView.DEFAULT_BOTTOM_PADDING_FRACTION * (1 - covered)

/** The text's height as a share of the picture's. */
@OptIn(UnstableApi::class)
private fun textFraction(context: Context, size: SubtitleSize): Float {
    val captions = context.getSystemService(CaptioningManager::class.java)
    val deviceScale = if (captions.isEnabled) captions.fontScale else 1f
    return SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * (size.scale ?: deviceScale)
}

@OptIn(UnstableApi::class)
private fun captionStyle(text: Int, background: Int, edge: Int) =
    CaptionStyleCompat(text, background, Color.TRANSPARENT, edge, Color.BLACK, null)
