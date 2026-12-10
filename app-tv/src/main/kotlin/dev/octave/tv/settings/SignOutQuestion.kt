package dev.octave.tv.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import dev.octave.tv.sharedWords
import dev.octave.tv.signin.ButtonLook
import dev.octave.tv.signin.ButtonStack
import dev.octave.tv.signin.SignInButton
import dev.octave.tv.signin.Stacked
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.cornerShape
import dev.octave.tv.ui.theme.isLargeText
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

// Sign out's question, a centered dialog over the panel and its scrim (the TV's shared screens, PM3; screen 09, B12):
// Cancel first and focused, Sign out under it. Back is Cancel (SettingsState.back). Focus stays inside it. At large
// text it takes the safe area's width.
// shortcut: jellyscale gives no account name, so the question speaks of "this account" as the web's does.
@Composable
internal fun SignOutQuestion(state: SettingsState) {
    val title = sharedWords(SharedR.string.account_sign_out_title_unnamed)
    val thisAccount = sharedWords(SharedR.string.who_this_account)
    val body = sharedWords(SharedR.string.who_sign_out_body_unnamed, "name" to thisAccount)
    val width = if (isLargeText()) Modifier.fillMaxWidth() else Modifier.widthIn(max = Tokens.sysSizeSheetWidth.tvDp)
    Box(
        Modifier
            .fillMaxSize()
            .background(OctaveColors.scrim)
            .semantics { paneTitle = title }
            .padding(horizontal = Tokens.sysSpaceInsetX.tvDp, vertical = Tokens.sysSpaceInsetY.tvDp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            width
                .background(OctaveColors.sheetFill, cornerShape(Tokens.refRadiusSheet.tvDp))
                .focusProperties { onExit = { cancelFocusChange() } }
                .focusGroup()
                .padding(Tokens.sysSpaceXl.tvDp),
            verticalArrangement = Arrangement.spacedBy(Tokens.sysSpaceM.tvDp),
        ) {
            OctaveText(title, OctaveType.heading, Modifier.semantics { heading() }, OctaveColors.textDisplay)
            OctaveText(body, OctaveType.body, color = OctaveColors.textSecondary)
            Spacer(Modifier.height(Tokens.sysSpaceS.tvDp))
            ButtonStack {
                SignInButton(
                    sharedWords(SharedR.string.action_cancel),
                    state.requester(KEY_CANCEL),
                    ButtonLook.Primary,
                    Stacked,
                    state::cancelSignOut,
                )
                SignInButton(
                    sharedWords(SharedR.string.action_sign_out),
                    state.requester(KEY_SIGN_OUT),
                    ButtonLook.Secondary,
                    Stacked,
                    state::confirmSignOut,
                )
            }
        }
    }
}

private const val KEY_SIGN_OUT = "sign-out"
