package dev.octave.tv.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.res.stringResource
import dev.octave.playback.PictureLimit
import dev.octave.tv.sharedWords
import kotlin.math.roundToInt
import dev.octave.design.R as SharedR

// The picture limit's words, as Settings, a title's Play line and How it plays say it.

// The choices, as Settings and How it plays list them: none first, then the sizes.
internal val LIMIT_CHOICES: List<PictureLimit?> = listOf(null) + PictureLimit.entries

// The limit this TV keeps, for a screen that says it away from Settings.
internal val LocalPictureLimit = compositionLocalOf<() -> PictureLimit?> { { null } }

// "720p".
@Composable
internal fun limitSize(limit: PictureLimit): String =
    sharedWords(SharedR.string.picture_size_lines, "lines" to limit.height.toString())

// "Up to 720p", or "Best for this TV" for none.
@Composable
internal fun limitName(limit: PictureLimit?): String {
    if (limit == null) return stringResource(SharedR.string.picture_limit_best)
    return sharedWords(SharedR.string.picture_limit_up_to, "size" to limitSize(limit))
}

// The connection a limit needs, or that there is none.
@Composable
internal fun limitNeeds(limit: PictureLimit?): String {
    if (limit == null) return stringResource(SharedR.string.picture_limit_none)
    val speed = (limit.maxBitrate / 1_000_000.0).roundToInt()
    return sharedWords(SharedR.string.picture_limit_for, "speed" to speed)
}
