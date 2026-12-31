package dev.octave.tv.accounts

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import dev.octave.session.SignedInServer
import dev.octave.tv.R
import dev.octave.tv.WordsBlock
import dev.octave.tv.rememberPatienceElapsed
import dev.octave.tv.signin.shownAddress
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.tvDp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import dev.octave.design.OctaveTokensTvDark as Tokens

// An account's name or address, and when it was signed in where that is needed. Apart, as only the first may be cut short.
internal data class AccountLabel(val name: String, val signedIn: String = "") {
    val whole: String get() = name + signedIn
}

private const val LABEL_GAP = 24
private const val PLACEHOLDER_LABEL = 240

// An account's line above its row, read as one; a long name gives way, never the day or time that tells two accounts
// apart. While its profiles load, the line holds its room, empty, until the placeholders come. A placeholder bar stands
// in for a name still to come, so that an address never turns into a name.
@Composable
internal fun AccountLine(label: AccountLabel, profiles: TvProfiles, account: SignedInServer) {
    val loading = profiles.profilesOf(account) == AccountProfiles.Loading
    val waited = rememberPatienceElapsed()
    val empty = loading && !waited
    val barred = !empty && awaitsBar(profiles, account)
    val shown = !empty && !barred
    val style = OctaveType.meta.copy(fontWeight = FontWeight.SemiBold)
    Box(
        Modifier.padding(horizontal = Tokens.sysSpaceInsetX.tvDp).padding(bottom = LABEL_GAP.tvDp),
        contentAlignment = Alignment.Center,
    ) {
        // Composed even while unseen, so that the line is as tall whatever stands in it.
        val read = Modifier.clearAndSetSemantics { if (shown) text = AnnotatedString(label.whole) }
        Row(read.alpha(if (shown) 1f else 0f)) {
            val nameFirst = Modifier.weight(1f, fill = false)
            OctaveText(label.name, style, nameFirst, color = OctaveColors.textSecondary, maxLines = 1)
            OctaveText(label.signedIn, style, color = OctaveColors.textSecondary, maxLines = 1)
        }
        if (barred) WordsBlock(style, PLACEHOLDER_LABEL.tvDp)
    }
}

private fun awaitsBar(profiles: TvProfiles, account: SignedInServer): Boolean = when (profiles.profilesOf(account)) {
    AccountProfiles.Loading -> profiles.accountName(account) == null
    // Where the account can't be reached, the message under the label gives its address meanwhile.
    // A remembered account name stands in right away without flashing a bar.
    is AccountProfiles.Failed, is AccountProfiles.Ready ->
        profiles.accountName(account) == null && profiles.awaitsName(account)
}

// What tells each account from the others on this TV: its name alone, or its address and the day it was signed in where
// it has none. Accounts of one name add the day, and those of one name and day the time too.
internal fun accountLabels(
    context: Context,
    accounts: List<SignedInServer>,
    nameOf: (SignedInServer) -> String?,
): Map<SignedInServer, AccountLabel> {
    fun base(account: SignedInServer) = nameOf(account) ?: shownAddress(account.server)
    val byDay = accounts.associateWith { account ->
        val alone = accounts.count { base(it) == base(account) } == 1
        if (alone && nameOf(account) != null) return@associateWith AccountLabel(base(account))
        val day = signedInOn(account.signedInOnMillis)
        AccountLabel(base(account), context.getString(R.string.account_label_day, day))
    }
    return byDay.mapValues { (account, label) ->
        val alone = byDay.values.count { it == label } == 1
        if (alone) return@mapValues label
        val day = signedInOn(account.signedInOnMillis)
        val time = DateFormat.getTimeFormat(context).format(Date(account.signedInOnMillis))
        AccountLabel(base(account), context.getString(R.string.account_label_time, day, time))
    }
}

// The day a sign-in was approved, as the viewer's language writes a day and a month: "December 3".
internal fun signedInOn(millis: Long, locale: Locale = Locale.getDefault()): String {
    val pattern = DateFormat.getBestDateTimePattern(locale, "MMMMd")
    return SimpleDateFormat(pattern, locale).format(Date(millis))
}
