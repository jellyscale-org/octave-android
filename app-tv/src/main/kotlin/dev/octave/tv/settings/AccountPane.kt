package dev.octave.tv.settings

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import dev.octave.tv.R
import dev.octave.tv.accounts.NotSignedOut
import dev.octave.tv.accounts.StillSignedIn
import dev.octave.tv.sharedWords
import dev.octave.tv.signin.ButtonLook
import dev.octave.tv.signin.Refusal
import dev.octave.tv.signin.SignInButton
import dev.octave.tv.ui.theme.BUTTON_LIFT
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.liftedRingReach
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

private val UNDER_QUESTION = 12.tvDp

// A button lifts with focus, so its ring reaches further than a row's; at large text, where it is tallest, furthest.
private val LIFTED_RING_ROOM = liftedRingReach(Tokens.sysLargeTextControl, BUTTON_LIFT).tvDp
private val OVER_BUTTONS = 28.tvDp - LIFTED_RING_ROOM
private val BUTTONS_APART = 16.tvDp

// The account in use, as the section's value shows it: its name over its address, or its address alone.
@Composable
internal fun AccountSectionRow(state: SettingsState, name: String) {
    val address = state.accountAddress.orEmpty()
    val accountName = state.accountName ?: return SectionRow(state, Section.Account, name, address)
    SectionRow(state, Section.Account, name, accountName, under = address)
}

// Use another address and Sign out, or in their place the question one of them asks.
@Composable
internal fun ColumnScope.AccountSectionChoices(state: SettingsState) {
    val questions = state.accountQuestions
    val asking = questions?.asking
    if (asking != null) return AccountConfirmation(state, questions, asking)
    GroupLabel(stringResource(R.string.settings_account))
    Rows(ROW_GAP) {
        OpensRow(state, Choice.UseAnotherAddress.key, stringResource(R.string.account_use_another_address))
        OpensRow(state, Choice.SignOut.key, sharedWords(SharedR.string.action_sign_out))
    }
}

@Composable
private fun ColumnScope.AccountConfirmation(state: SettingsState, questions: AccountQuestions, asking: AccountQuestion) {
    val inline = Modifier.padding(horizontal = ROW_PADDING_X)
    OctaveText(questionWords(asking, state.accountAddress), MENU_HEADING, inline.semantics { heading() }, OctaveColors.textPrimary)
    Spacer(Modifier.height(UNDER_QUESTION))
    val still = questions.stillSignedIn
    if (still == null) OctaveText(consequenceWords(asking), OctaveType.body, inline, OctaveColors.textPrimary)
    else Refusal(stillSignedInWords(still), inline)
    Spacer(Modifier.height(OVER_BUTTONS))
    Rows(BUTTONS_APART, ringRoom = LIFTED_RING_ROOM) {
        questions.buttons.forEach { button ->
            key(button) { AccountQuestionButton(state, questions, button, goWords(asking, questions)) }
        }
    }
}

@Composable
private fun AccountQuestionButton(state: SettingsState, questions: AccountQuestions, button: AccountButton, goWords: String) {
    val goes = button == AccountButton.Go
    val goLook = if (questions.waiting) ButtonLook.Busy else ButtonLook.Primary
    SignInButton(
        if (goes) goWords else sharedWords(SharedR.string.action_cancel),
        state.requester(button.key),
        if (goes) goLook else ButtonLook.Secondary,
        Modifier.padding(horizontal = ROW_PADDING_X).fillMaxWidth(),
        roomForLift = false,
        onClick = { questions.choose(button) },
    )
}

@Composable
private fun questionWords(asking: AccountQuestion, address: String?): String {
    if (asking == AccountQuestion.UseAnotherAddress) return stringResource(R.string.account_use_another_address_title)
    if (address == null) return sharedWords(SharedR.string.account_sign_out_title_unnamed)
    return sharedWords(SharedR.string.account_sign_out_title, "serverName" to address)
}

@Composable
private fun consequenceWords(asking: AccountQuestion): String = when (asking) {
    AccountQuestion.UseAnotherAddress -> stringResource(R.string.account_use_another_address_body)
    AccountQuestion.SignOut -> sharedWords(SharedR.string.account_sign_out_tv_body)
}

@Composable
private fun goWords(asking: AccountQuestion, questions: AccountQuestions): String = when {
    questions.waiting -> stringResource(R.string.account_signing_out)
    questions.stillSignedIn != null -> sharedWords(SharedR.string.action_try_again)
    asking == AccountQuestion.UseAnotherAddress -> stringResource(R.string.account_use_another_address)
    else -> sharedWords(SharedR.string.action_sign_out)
}

@Composable
private fun stillSignedInWords(still: StillSignedIn): String = when (still.why) {
    NotSignedOut.NoAnswer -> stringResource(R.string.account_still_signed_in_no_answer, still.address)
    NotSignedOut.Offline -> stringResource(R.string.account_still_signed_in_offline)
    NotSignedOut.Busy -> stringResource(R.string.account_still_signed_in_busy, still.address)
    NotSignedOut.Other -> stringResource(R.string.account_still_signed_in)
}
