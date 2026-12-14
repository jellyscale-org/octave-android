package dev.octave.tv.accounts

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.sp
import dev.octave.tv.AccountChoices
import dev.octave.tv.R
import dev.octave.tv.grid.Icon
import dev.octave.tv.rememberOpenGate
import dev.octave.tv.sharedWords
import dev.octave.tv.signin.ButtonLook
import dev.octave.tv.signin.ButtonStack
import dev.octave.tv.signin.SignInButton
import dev.octave.tv.signin.Stacked
import dev.octave.tv.signin.announced
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.cornerShape
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.tvDp
import kotlin.math.roundToInt
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

// The menu's sizes, in canvas pixels where no token holds them.
private const val MENU_WIDTH = 560
private const val MENU_LEFT = 120
private const val MENU_PADDING = 40
private const val MENU_CORNER = 28
private const val ROW_MIN = 72
private const val ROW_PADDING_X = 24
private const val ROW_PADDING_Y = 12
private const val ROW_GAP = 4
private const val GROUP_GAP = 48
private const val HEADER_GAP = 24
private const val DETAIL_GAP = 16
private const val DISC_GAP = 24
private const val CHEVRON = 32
private const val ALERT = 28

// The menu opens over a 30% dim: a menu carries no words, so its backdrop hides nothing that has to be read.
private val DIM = Color.Black.copy(alpha = 0.30f)

// A deeper step's heading, and the account's name over its address, in Geist SemiBold at the menu's own sizes.
private val STEP_HEADING = OctaveType.label.copy(fontSize = 16.sp)
private val ACCOUNT_NAME = OctaveType.label.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold)

internal const val KEY_SETTINGS = "settings"
private const val KEY_USE_ANOTHER_SERVER = "use-another-server"
private const val KEY_SIGN_OUT = "sign-out"
private const val KEY_CANCEL = "cancel"
private const val KEY_ACTION = "action"

// What the menu shows: its choices, or a question about one of them.
internal enum class AccountMenuStep { Main, UseAnotherServer, SignOut }

// Where focus is in the account menu, and what each row does. `holdPresses` makes presses wait for the next step's
// focus. `onSettings` opens Settings over the screen, with the menu closed; `onClose` returns focus to the account
// button, with the menu closed.
internal class AccountMenuState(
    private val choices: AccountChoices,
    private val holdPresses: () -> Unit,
    private val onSettings: () -> Unit,
    private val onClose: () -> Unit,
) {
    var step by mutableStateOf(AccountMenuStep.Main)
        private set

    // Counts the steps shown, the first included: each one's row takes focus once drawn, and presses wait until then.
    var stepsShown by mutableIntStateOf(1)
        private set

    // The menu's row that opened the step showing, which focus returns to.
    private var fromRow = KEY_SETTINGS

    private val requesters = mutableMapOf<String, FocusRequester>()

    // A sign-out the server is answering: Back and Cancel do nothing until it has.
    val ending: Boolean get() = choices.account.ending
    val endFailed: Boolean get() = choices.account.endFailed

    fun requester(key: String): FocusRequester = requesters.getOrPut(key) { FocusRequester() }

    fun focusedKey(): String = when (step) {
        AccountMenuStep.Main -> fromRow
        AccountMenuStep.UseAnotherServer, AccountMenuStep.SignOut -> KEY_CANCEL
    }

    fun focusHere() {
        requester(focusedKey()).requestFocus()
    }

    fun openSettings() = onSettings()

    fun showUseAnotherServer() = show(KEY_USE_ANOTHER_SERVER, AccountMenuStep.UseAnotherServer)

    fun showSignOut() = show(KEY_SIGN_OUT, AccountMenuStep.SignOut)

    // Cancel, or Back, on a question: the row that asked takes focus again.
    fun cancel() {
        if (ending) return
        step = AccountMenuStep.Main
        showAgain()
    }

    // Back steps out of a question, then closes the menu; while the server answers a sign-out, it does nothing.
    fun back(): Boolean {
        if (ending) return true
        if (step == AccountMenuStep.Main) {
            onClose()
            return true
        }
        cancel()
        return true
    }

    fun confirmUseAnotherServer() {
        if (ending) return
        choices.useAnotherServer()
    }

    fun confirmSignOut() {
        if (ending) return
        choices.signOut()
    }

    private fun show(row: String, next: AccountMenuStep) {
        fromRow = row
        step = next
        showAgain()
    }

    // What is drawn next takes focus, and presses wait for it.
    private fun showAgain() {
        stepsShown++
        holdPresses()
    }
}

// The account menu beside the rail: the account, Settings, then Use another server and Sign out, set apart. A question
// replaces the menu's content in place, Cancel first and focused. `accountMiddle` is the account button's center down
// the screen, which the menu is centered on. Focus stays inside it until it closes.
@Composable
internal fun AccountMenuLayer(state: AccountMenuState, choices: AccountChoices) {
    val openGate = rememberOpenGate()
    LaunchedEffect(state.stepsShown) {
        state.focusHere()
        withFrameNanos {}
        openGate()
    }
    val account = choices.account
    val address = account.address.orEmpty()
    val signedInOn = account.signedInOnMillis ?: 0L
    val menuName = stringResource(SharedR.string.nav_account)
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().clearAndSetSemantics {}.background(DIM))
        Column(
            Modifier
                .menuPlacement()
                .semantics { paneTitle = menuName }
                .background(OctaveColors.surfaceRaised, cornerShape(MENU_CORNER.tvDp))
                .focusProperties { onExit = { cancelFocusChange() } }
                .focusGroup()
                .verticalScroll(rememberScrollState())
                .padding(MENU_PADDING.tvDp),
        ) {
            when (state.step) {
                AccountMenuStep.Main -> MainStep(state, address, signedInOn)
                AccountMenuStep.UseAnotherServer -> UseAnotherServerQuestion(state)
                AccountMenuStep.SignOut -> SignOutQuestion(state, address)
            }
        }
        // The button that opened the menu stays above the dim, filled in the text tone: a picture, as its own drawn
        // button lies under the dim, so the menu adds no second control or name.
        Box(
            Modifier
                .accountButton()
                .clearAndSetSemantics {}
                .background(OctaveColors.textPrimary, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(SharedR.drawable.ic_account, ICON.tvDp, OctaveColors.ground)
        }
    }
}

@Composable
private fun MainStep(state: AccountMenuState, address: String, signedInOnMillis: Long) {
    val thisAccount = stringResource(SharedR.string.who_this_account)
    Row(
        Modifier
            .fillMaxWidth()
            .clearAndSetSemantics { contentDescription = "$thisAccount, $address" },
        horizontalArrangement = Arrangement.spacedBy(DISC_GAP.tvDp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AccountDisc(address, signedInOnMillis)
        Column(verticalArrangement = Arrangement.spacedBy(2.tvDp)) {
            OctaveText(thisAccount, ACCOUNT_NAME, color = OctaveColors.textPrimary)
            OctaveText(address, OctaveType.meta, color = OctaveColors.textSecondary, maxLines = 1)
        }
    }
    Spacer(Modifier.height(HEADER_GAP.tvDp))
    MenuRow(
        name = stringResource(SharedR.string.heading_settings),
        opens = true,
        requester = state.requester(KEY_SETTINGS),
        onClick = state::openSettings,
    )
    Spacer(Modifier.height(GROUP_GAP.tvDp))
    MenuRow(
        name = stringResource(SharedR.string.action_change_server),
        opens = false,
        requester = state.requester(KEY_USE_ANOTHER_SERVER),
        onClick = state::showUseAnotherServer,
    )
    Spacer(Modifier.height(ROW_GAP.tvDp))
    MenuRow(
        name = stringResource(SharedR.string.action_sign_out),
        opens = false,
        requester = state.requester(KEY_SIGN_OUT),
        onClick = state::showSignOut,
    )
}

// One row: its name, and the caret where it opens a step. Focus is the ring alone, as on any menu's row.
@Composable
private fun MenuRow(name: String, opens: Boolean, requester: FocusRequester, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = ROW_MIN.tvDp)
            .focusRequester(requester)
            .onFocusChanged { focused = it.isFocused }
            .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = name
                role = Role.Button
                onClick { onClick(); true }
            }
            .focusRing(focused, OctaveColors.focusRing, corner = Tokens.refRadiusRow.tvDp)
            .padding(horizontal = ROW_PADDING_X.tvDp, vertical = ROW_PADDING_Y.tvDp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OctaveText(name, OctaveType.body, Modifier.weight(1f), OctaveColors.textPrimary)
        if (opens) {
            Icon(SharedR.drawable.ic_next, CHEVRON.tvDp, OctaveColors.textSecondary)
        }
    }
}

@Composable
private fun UseAnotherServerQuestion(state: AccountMenuState) {
    Question(
        title = stringResource(R.string.account_use_another_server_title),
        body = stringResource(SharedR.string.account_other_server_tv_body),
    ) {
        QuestionButtons(state, stringResource(SharedR.string.action_change_server), state::confirmUseAnotherServer)
        EndProgress(state)
    }
}

@Composable
private fun SignOutQuestion(state: AccountMenuState, address: String) {
    val title = sharedWords(SharedR.string.account_sign_out_title, "serverName" to address)
    Question(title = title, body = stringResource(SharedR.string.account_sign_out_tv_body)) {
        QuestionButtons(state, stringResource(SharedR.string.action_sign_out), state::confirmSignOut)
        EndProgress(state)
    }
}

// What a sign-out question says while the server answers it, and once it has refused or not answered.
@Composable
private fun EndProgress(state: AccountMenuState) {
    when {
        state.ending -> OctaveText(
            stringResource(R.string.account_signing_out),
            OctaveType.body,
            Modifier.announced(),
            OctaveColors.textSecondary,
        )
        state.endFailed -> Row(
            Modifier.announced(),
            horizontalArrangement = Arrangement.spacedBy(DETAIL_GAP.tvDp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(SharedR.drawable.ic_alert, ALERT.tvDp, OctaveColors.textPrimary)
            OctaveText(stringResource(R.string.account_sign_out_failed), OctaveType.body, color = OctaveColors.textPrimary)
        }
    }
}

// A question's heading and one line on what will happen, above its buttons.
@Composable
private fun Question(title: String, body: String, content: @Composable () -> Unit) {
    OctaveText(title, STEP_HEADING, Modifier.semantics { heading() }, OctaveColors.textPrimary)
    Spacer(Modifier.height(HEADER_GAP.tvDp))
    OctaveText(body, OctaveType.body, color = OctaveColors.textSecondary)
    Spacer(Modifier.height(Tokens.sysSpaceXl.tvDp))
    Column(verticalArrangement = Arrangement.spacedBy(Tokens.sysSpaceS.tvDp)) {
        content()
    }
}

// Cancel first and focused, the action under it, each the menu's width.
@Composable
private fun QuestionButtons(state: AccountMenuState, action: String, onAction: () -> Unit) {
    ButtonStack(width = (MENU_WIDTH - 2 * MENU_PADDING).tvDp) {
        SignInButton(
            stringResource(SharedR.string.action_cancel),
            state.requester(KEY_CANCEL),
            ButtonLook.Secondary,
            Stacked,
            roomForLift = false,
            onClick = state::cancel,
        )
        SignInButton(
            action,
            state.requester(KEY_ACTION),
            ButtonLook.Primary,
            Stacked,
            roomForLift = false,
            onClick = onAction,
        )
    }
}

// Where the rail's account button is drawn: 72 canvas px across, 20 from the screen's left, its center 132 below the
// screen's middle, as the rail's own column places it.
private fun Modifier.accountButton(): Modifier = layout { measurable, constraints ->
    val side = BUTTON.tvDp.roundToPx()
    val placeable = measurable.measure(Constraints.fixed(side, side))
    val top = constraints.maxHeight / 2 + (ACCOUNT_MIDDLE_BELOW_CENTER - BUTTON / 2).tvDp.roundToPx()
    layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(RAIL_X.tvDp.roundToPx(), top) }
}

// Beside the rail, its own middle level with the account button's, and never past the safe area's foot.
private fun Modifier.menuPlacement(): Modifier = layout { measurable, constraints ->
    val insetY = Tokens.sysSpaceInsetY.tvDp.roundToPx()
    val width = MENU_WIDTH.tvDp.roundToPx()
    val tallest = (constraints.maxHeight - 2 * insetY).coerceAtLeast(0)
    val placeable = measurable.measure(
        Constraints(minWidth = width, maxWidth = width, minHeight = 0, maxHeight = tallest),
    )
    val middle = constraints.maxHeight / 2f + ACCOUNT_MIDDLE_BELOW_CENTER.tvDp.toPx()
    val y = (middle - placeable.height / 2f).roundToInt()
        .coerceIn(insetY, (constraints.maxHeight - insetY - placeable.height).coerceAtLeast(insetY))
    layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(MENU_LEFT.tvDp.roundToPx(), y) }
}

// The account button's center is this far below the screen's middle: the rail's four buttons, 72 apart by 88, with the
// account last. The rail is the same height in canvas pixels at every text size.
private const val ACCOUNT_MIDDLE_BELOW_CENTER = 132

// The rail's button size and its left edge, in canvas pixels.
private const val BUTTON = 72
private const val RAIL_X = 20
private const val ICON = 32
