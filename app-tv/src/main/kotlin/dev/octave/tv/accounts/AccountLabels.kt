package dev.octave.tv.accounts

import android.content.Context
import android.text.format.DateFormat
import dev.octave.session.SignedInServer
import dev.octave.tv.R
import dev.octave.tv.signin.shownAddress
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// An account's name or address, and when it was signed in where that is needed. Apart, as only the first may be cut short.
internal data class AccountLabel(val name: String, val signedIn: String = "") {
    val whole: String get() = name + signedIn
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
