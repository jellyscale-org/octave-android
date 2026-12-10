package dev.octave.tv

import android.icu.text.MessageFormat
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource

// The shared words are ICU patterns with named arguments, which positional formatting cannot fill.
// Pass season and episode numbers as text: a number argument would be grouped, as in "Season 2,024".
@Composable
internal fun sharedWords(@StringRes id: Int, vararg arguments: Pair<String, Any>): String {
    val locale = LocalConfiguration.current.locales[0]
    return MessageFormat(stringResource(id), locale).format(mapOf(*arguments))
}
