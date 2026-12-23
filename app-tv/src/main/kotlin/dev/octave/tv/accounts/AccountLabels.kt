package dev.octave.tv.accounts

import android.content.Context
import android.text.format.DateFormat
import dev.octave.session.SignedInServer
import dev.octave.tv.R
import dev.octave.tv.signin.shownAddress
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// What tells each account from the others on this TV: its name alone, or its address and the day it was signed in where
// it has none. Accounts of one name add the day, and those of one name and day the time too.
internal fun accountLabels(
    context: Context,
    accounts: List<SignedInServer>,
    nameOf: (SignedInServer) -> String?,
): Map<SignedInServer, String> {
    fun base(account: SignedInServer) = nameOf(account) ?: shownAddress(account.server)
    val byDay = accounts.associateWith { account ->
        val alone = accounts.count { base(it) == base(account) } == 1
        if (alone && nameOf(account) != null) return@associateWith base(account)
        context.getString(R.string.account_label_day, base(account), signedInOn(account.signedInOnMillis))
    }
    return byDay.mapValues { (account, label) ->
        val alone = byDay.values.count { it == label } == 1
        if (alone) return@mapValues label
        val day = signedInOn(account.signedInOnMillis)
        val time = DateFormat.getTimeFormat(context).format(Date(account.signedInOnMillis))
        context.getString(R.string.account_label_time, base(account), day, time)
    }
}

// The day a sign-in was approved, as the viewer's language writes a day and a month: "December 3".
internal fun signedInOn(millis: Long, locale: Locale = Locale.getDefault()): String {
    val pattern = DateFormat.getBestDateTimePattern(locale, "MMMMd")
    return SimpleDateFormat(pattern, locale).format(Date(millis))
}
