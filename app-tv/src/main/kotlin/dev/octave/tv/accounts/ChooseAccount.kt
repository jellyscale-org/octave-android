package dev.octave.tv.accounts

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import dev.octave.session.SignedInServer
import dev.octave.tv.R
import dev.octave.tv.grid.Icon
import dev.octave.tv.rememberOpenGate
import dev.octave.tv.signin.GroundWordmark
import dev.octave.tv.signin.Question
import dev.octave.tv.signin.shownAddress
import dev.octave.tv.ui.theme.BUTTON_LIFT
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.focusLift
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.isLargeText
import dev.octave.tv.ui.theme.liftedRingReach
import dev.octave.tv.ui.theme.titleHue
import dev.octave.tv.ui.theme.tvDp
import dev.octave.tv.ui.theme.withHue
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

// The frames' sizes, in canvas pixels where no token holds them.
private val ROW_WIDTH = 760.tvDp
private val ROW_HEIGHT = 104.tvDp
private val ROW_PADDING_X = 36.tvDp
private val ROW_PADDING_START = 24.tvDp
private val ROW_PADDING_Y = 18.tvDp
private val ROW_GAP = 24.tvDp
private val LIST_GAP = 56.tvDp
private val DISC = 56.tvDp
private val DISC_ICON = 32.tvDp
private val ICON = 32.tvDp
private val DISC_GAP = 24.tvDp
private val ADD_GAP = 16.tvDp
private val WORDS_GAP = 6.tvDp
private val ADD_EDGE = 2.tvDp
private val WORDMARK = 40.tvDp

private val ADDRESS = OctaveType.body.copy(fontWeight = FontWeight.SemiBold)

// The disc's tone, whose hue is the sign-in's, as the frames draw it.
private val DISC_TONE = Color(0xFF2E6B2E)

// A sign-in's hue, from its server's address and the day it was signed in, kept out of red and rose.
private const val LEAST_HUE = 60
private const val HUE_SPAN = 210
private const val ADD_LINE_ALPHA = 0.28f

// Choose an account: this TV's sign-ins, each its server's address and the day it was signed in, with Add an account
// last. The design gives no server or account name, so neither shows. The first row is focused as it opens; a row's
// Select chooses it, and Add an account opens sign-in. The rail is hidden: this is a first screen.
@Composable
internal fun ChooseAccount(accounts: List<SignedInServer>, onChoose: (SignedInServer) -> Unit, onAdd: () -> Unit) {
    val first = remember { FocusRequester() }
    val openGate = rememberOpenGate()
    LaunchedEffect(accounts) {
        first.requestFocus()
        withFrameNanos {}
        openGate()
    }
    val large = isLargeText()
    // A lifted row's ring is drawn outside it, so the column starts that much inside the safe area to keep it whole.
    val liftRoom = liftedRingReach(ROW_WIDTH, BUTTON_LIFT).tvDp
    val headingStart = Tokens.sysSpaceInsetY.tvDp + WORDMARK + if (large) Tokens.sysSpaceL.tvDp else Tokens.sysSpace2xl.tvDp
    Box(Modifier.fillMaxSize().background(OctaveColors.ground)) {
        GroundWordmark()
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = Tokens.sysSpaceInsetX.tvDp + liftRoom, end = Tokens.sysSpaceInsetX.tvDp)
                .padding(top = headingStart),
        ) {
            Question(stringResource(R.string.account_choose_title))
            Spacer(Modifier.height(LIST_GAP))
            Column(verticalArrangement = Arrangement.spacedBy(ROW_GAP)) {
                accounts.forEach { account ->
                    AccountRow(
                        address = shownAddress(account.server),
                        signedInOnMillis = account.signedInOnMillis,
                        requester = if (account == accounts.first()) first else null,
                        onChoose = { onChoose(account) },
                    )
                }
                AddAccount(requester = if (accounts.isEmpty()) first else null, onClick = onAdd)
            }
        }
    }
}

// One sign-in: its disc, the server's address and the day it was signed in. Focus is the ring and the lift, as on a
// standalone control.
@Composable
private fun AccountRow(
    address: String,
    signedInOnMillis: Long,
    requester: FocusRequester?,
    onChoose: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val signedInOn = stringResource(R.string.account_signed_in_on, signedInOn(signedInOnMillis))
    Row(
        Modifier
            .width(ROW_WIDTH)
            .heightIn(min = ROW_HEIGHT)
            .then(if (requester == null) Modifier else Modifier.focusRequester(requester))
            .onFocusChanged { focused = it.isFocused }
            .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onChoose)
            .clearAndSetSemantics {
                contentDescription = "$address, $signedInOn"
                role = Role.Button
                onClick { onChoose(); true }
            }
            .focusLift(focused, BUTTON_LIFT)
            .focusRing(focused, OctaveColors.focusRing, ROW_HEIGHT / 2)
            .background(OctaveColors.surfaceControl, RoundedCornerShape(50))
            .padding(start = ROW_PADDING_START, end = ROW_PADDING_X, top = ROW_PADDING_Y, bottom = ROW_PADDING_Y),
        horizontalArrangement = Arrangement.spacedBy(DISC_GAP),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Disc(address, signedInOnMillis)
        Column(verticalArrangement = Arrangement.spacedBy(WORDS_GAP)) {
            OctaveText(address, ADDRESS, color = OctaveColors.textPrimary, maxLines = 1)
            OctaveText(signedInOn, OctaveType.meta, color = OctaveColors.textSecondary, maxLines = 1)
        }
    }
}

// The disc: the `user` icon on a hue taken from the address and the day it was signed in, never red or rose.
@Composable
private fun Disc(address: String, signedInOnMillis: Long) {
    Box(
        Modifier
            .size(DISC)
            .background(DISC_TONE.withHue(accountHue(address, signedInOnMillis)), RoundedCornerShape(50)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(SharedR.drawable.ic_account, DISC_ICON, OctaveColors.textPrimary)
    }
}

// Add an account, last: clear, inside an edge, with a plus before its words.
@Composable
private fun AddAccount(requester: FocusRequester?, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val words = stringResource(R.string.account_add)
    Row(
        Modifier
            .width(ROW_WIDTH)
            .heightIn(min = ROW_HEIGHT)
            .then(if (requester == null) Modifier else Modifier.focusRequester(requester))
            .onFocusChanged { focused = it.isFocused }
            .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = words
                role = Role.Button
                onClick { onClick(); true }
            }
            .focusLift(focused, BUTTON_LIFT)
            .focusRing(focused, OctaveColors.focusRing, ROW_HEIGHT / 2)
            .border(ADD_EDGE, OctaveColors.textPrimary.copy(alpha = ADD_LINE_ALPHA), RoundedCornerShape(50))
            .padding(start = ROW_PADDING_START, end = ROW_PADDING_X, top = ROW_PADDING_Y, bottom = ROW_PADDING_Y),
        horizontalArrangement = Arrangement.spacedBy(ADD_GAP),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(SharedR.drawable.ic_add, ICON, OctaveColors.textPrimary)
        OctaveText(words, ADDRESS, color = OctaveColors.textPrimary, maxLines = 1)
    }
}

// A sign-in's hue in degrees, from its server's address and the day it was signed in, kept out of red and rose.
internal fun accountHue(address: String, signedInOnMillis: Long): Int =
    LEAST_HUE + titleHue("$address $signedInOnMillis") % HUE_SPAN

// The day a sign-in was approved, as the viewer's language writes a day and a month: "December 3".
internal fun signedInOn(millis: Long, locale: Locale = Locale.getDefault()): String {
    val pattern = DateFormat.getBestDateTimePattern(locale, "MMMMd")
    return SimpleDateFormat(pattern, locale).format(Date(millis))
}
