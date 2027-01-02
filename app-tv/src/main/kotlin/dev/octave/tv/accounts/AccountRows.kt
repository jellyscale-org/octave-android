package dev.octave.tv.accounts

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import dev.octave.session.SignedInServer
import dev.octave.tv.R
import dev.octave.tv.settings.fingerprintOf
import dev.octave.tv.sharedWords
import dev.octave.tv.signin.Question
import dev.octave.tv.signin.announced
import dev.octave.tv.signin.shownAddress
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.tvDp
import kotlinx.coroutines.launch
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

// The frames' places down the screen, in canvas pixels, for the only account's row and for several accounts' rows. The
// room under the heading holds what a sign-in's end says, so nothing moves then.
private const val HEADING_TOP_ONE = 330
private const val HEADING_TOP_SEVERAL = 185
private const val UNDER_HEADING_ONE = 88
private const val UNDER_HEADING_SEVERAL = 57
private const val ROWS_APART = 48

// The accounts' rows, the heading in the first one's block, so that going back up to it shows the heading again.
@Composable
internal fun AccountRows(
    profiles: TvProfiles,
    labels: Map<SignedInServer, AccountLabel>,
    accounts: List<SignedInServer>,
    knownOf: (SignedInServer) -> AccountProfiles,
    spoken: SignedInServer?,
    state: WhosWatchingFocus,
    onChoose: (AccountProfile) -> Unit,
    addsIn: SignedInServer?,
    onAddProfile: () -> Unit,
) {
    accounts.forEachIndexed { at, account ->
        BroughtIntoViewWhole {
            if (at == 0) Heading(profiles.signedOutOf, several = accounts.size > 1)
            labels[account]?.let { AccountLine(it, profiles, account) }
            AccountRow(
                profiles,
                account,
                knownOf(account),
                labels[account]?.whole,
                account == spoken,
                state,
                onChoose,
                onAddProfile.takeIf { account == addsIn },
            )
            if (account != accounts.last()) Spacer(Modifier.height(ROWS_APART.tvDp))
        }
    }
}

// Scrolled into view whole as focus reaches anything in it.
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BroughtIntoViewWhole(content: @Composable () -> Unit) {
    val requester = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    Column(
        Modifier
            .fillMaxWidth()
            .bringIntoViewRequester(requester)
            .onFocusChanged { if (it.hasFocus) scope.launch { requester.bringIntoView() } },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) { content() }
}

@Composable
internal fun Heading(signedOutOf: List<String>, several: Boolean) {
    Spacer(Modifier.height((if (several) HEADING_TOP_SEVERAL else HEADING_TOP_ONE).tvDp))
    Question(sharedWords(SharedR.string.who_title))
    Column(
        Modifier
            .heightIn(min = (if (several) UNDER_HEADING_SEVERAL else UNDER_HEADING_ONE).tvDp)
            .padding(top = Tokens.sysSpaceS.tvDp)
            .announced(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        signedOutOf.forEach { address ->
            val words = stringResource(R.string.who_signed_out_of, address)
            OctaveText(words, OctaveType.meta, color = OctaveColors.textSecondary)
        }
    }
}

@Composable
private fun AccountRow(
    profiles: TvProfiles,
    account: SignedInServer,
    known: AccountProfiles,
    label: String?,
    spoken: Boolean,
    state: WhosWatchingFocus,
    onChoose: (AccountProfile) -> Unit,
    onAddProfile: (() -> Unit)?,
) {
    val size = if (label == null) DiscSize.Large else DiscSize.Small
    when (known) {
        AccountProfiles.Loading -> LoadingRow(size, spoken)
        is AccountProfiles.Failed -> Unreachable(profiles, account, known, label, size, state)
        is AccountProfiles.Ready -> {
            val opening = profiles.opening.takeIf { rememberLasting(profiles.opening != null) }
            val tiles = known.profiles.map { profile ->
                val shown = AccountProfile(account, profile)
                ProfileTile(shown, profiles.nameOf(shown), opening = shown.isSameAs(opening))
            }
            ProfileRow(tiles, size, label, state, onChoose, onAddProfile)
        }
    }
}

@Composable
private fun Unreachable(
    profiles: TvProfiles,
    account: SignedInServer,
    failed: AccountProfiles.Failed,
    label: String?,
    size: DiscSize,
    state: WhosWatchingFocus,
) {
    val scope = rememberCoroutineScope()
    var retrying by remember { mutableStateOf(false) }
    val words = if (failed.noAnswer) R.string.who_cant_reach else R.string.who_went_wrong
    val key = fingerprintOf(account)
    FailedRow(
        size,
        stringResource(words, shownAddress(account.server)),
        label,
        state.requester(key),
        takesOver = LocalAwaited.current == key,
        onFocused = { state.focused(key) },
        retrying,
        onRetry = {
            retrying = true
            scope.launch {
                profiles.refresh(account)
                retrying = false
            }
        },
    )
}
