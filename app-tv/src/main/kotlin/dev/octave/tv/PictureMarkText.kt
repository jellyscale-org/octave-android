package dev.octave.tv

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import dev.octave.catalog.PictureMark
import dev.octave.tv.library.LocalPictureMarks
import dev.octave.tv.settings.LocalPictureLimit
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.isReducedMotion
import dev.octave.design.R as SharedR

// Duration of the quiet fade-in when a mark arrives after its line of text.
internal const val MARK_FADE_MS = 150

/**
 * The viewer-facing label for a server-decided [PictureMark]: 4K, HDR, 4K HDR, Dolby Vision, or 4K Dolby Vision.
 */
@Composable
internal fun pictureMarkWords(mark: PictureMark): String {
    val fourK = stringResource(SharedR.string.picture_size4k)
    val hdr = stringResource(SharedR.string.info_hdr)
    val dolbyVision = stringResource(SharedR.string.picture_dolby_vision)
    return when (mark) {
        PictureMark.FourK -> fourK
        PictureMark.Hdr -> hdr
        PictureMark.FourKHdr -> sharedWords(SharedR.string.picture_with_hdr, "size" to fourK, "hdr" to hdr)
        PictureMark.DolbyVision -> dolbyVision
        PictureMark.FourKDolbyVision ->
            sharedWords(SharedR.string.picture_with_hdr, "size" to fourK, "hdr" to dolbyVision)
    }
}

/** Keeps the mark's own words together so a line always breaks before the mark, never inside it. */
internal fun nonBreakingMark(words: String): String = words.replace(' ', '\u00A0')

/** Appends `" · {mark}"` when [mark] is non-null, returning [base] unchanged otherwise. */
@Composable
internal fun withPictureMark(base: String, mark: PictureMark?): String {
    if (mark == null) return base
    return sharedWords(SharedR.string.format_fact_pair, "first" to base, "rest" to nonBreakingMark(pictureMarkWords(mark)))
}

/** Appends `", {mark}"` for screen-reader labels when [mark] is non-null. */
@Composable
internal fun spokenWithPictureMark(base: String, mark: PictureMark?): String {
    if (mark == null) return base
    return "$base, ${pictureMarkWords(mark)}"
}

/**
 * Captures the mark known when this composable first enters for [keys], so a late-arriving mark never grows a
 * Play/Resume button or shifts controls beside it. When focus leaves and returns, the mark is picked up.
 */
@Composable
internal fun rememberFrozenPictureMark(markId: String?, vararg keys: Any?): PictureMark? {
    val marks = LocalPictureMarks.current
    val limit = LocalPictureLimit.current()
    val frozen = remember(marks, markId, *keys) { marks?.markOf(markId) }
    return if (limit != null) null else frozen
}

/**
 * Draws [base] followed by `" · {mark}"` at the end of the same line when [markId] has a server-decided mark.
 *
 * - Known marks render from the first frame with no fade.
 * - Late-arriving marks fade in over 150 ms (instant with reduced motion) only if adding them keeps the exact same
 *   line count within [maxWidthPx]; otherwise they stay out until this line is next drawn so nothing moves.
 */
@Composable
internal fun MarkedMetaText(
    markId: String?,
    base: String,
    style: TextStyle,
    color: Color,
    maxWidthPx: Int,
    modifier: Modifier = Modifier,
    knownMaxLines: Int = 1,
    allowLateWrap: Boolean = false,
) {
    val marks = LocalPictureMarks.current
    val current = marks?.markOf(markId)
    val knownOnEntry = remember(marks, markId, base) { marks?.markOf(markId) }
    val reducedMotion = isReducedMotion()
    val measurer = rememberTextMeasurer()

    if (current == null) {
        OctaveText(base, style, modifier, color = color, maxLines = 1)
        return
    }

    val markWords = nonBreakingMark(pictureMarkWords(current))
    val combined = sharedWords(SharedR.string.format_fact_pair, "first" to base, "rest" to markWords)
    val wasKnownAtEntry = knownOnEntry != null

    if (wasKnownAtEntry) {
        OctaveText(combined, style, modifier, color = color, maxLines = knownMaxLines)
        return
    }

    val fitsSameLine = remember(base, combined, style, maxWidthPx, allowLateWrap) {
        if (allowLateWrap || maxWidthPx <= 0) {
            true
        } else {
            val baseLines = measurer.measure(base, style, constraints = Constraints(maxWidth = maxWidthPx)).lineCount
            val fullLines = measurer.measure(combined, style, constraints = Constraints(maxWidth = maxWidthPx)).lineCount
            fullLines <= baseLines
        }
    }

    if (!fitsSameLine) {
        OctaveText(base, style, modifier, color = color, maxLines = 1)
        return
    }

    val fade = remember(marks, markId, base) { Animatable(0f) }
    LaunchedEffect(fade, reducedMotion) {
        if (reducedMotion) fade.snapTo(1f) else fade.animateTo(1f, tween(MARK_FADE_MS))
    }

    val suffix = combined.removePrefix(base)
    val annotated = buildAnnotatedString {
        append(base)
        withStyle(SpanStyle(color = color.copy(alpha = color.alpha * fade.value))) {
            append(suffix)
        }
    }
    OctaveText(annotated, style, modifier, color = color, maxLines = 1)
}
