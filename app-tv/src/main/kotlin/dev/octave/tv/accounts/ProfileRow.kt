package dev.octave.tv.accounts

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import dev.octave.tv.R
import dev.octave.tv.grid.Icon
import dev.octave.tv.settings.rememberNextInView
import dev.octave.tv.sharedWords
import dev.octave.tv.signin.ButtonLook
import dev.octave.tv.signin.Refusal
import dev.octave.tv.signin.SignInButton
import dev.octave.tv.ui.theme.BUTTON_LIFT
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.focusLift
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR
import kotlin.math.roundToInt

// How large a row draws its discs, in canvas pixels: `pitch` from one disc's start to the next's, which is also the
// widest a name can be.
internal enum class DiscSize(val disc: Int, val pitch: Int, val words: TextUnit) {
    // The only account's.
    Large(200, 272, 16.sp),

    // Each of several accounts'.
    Small(160, 224, 14.sp),
}

private const val NAME_GAP = 16
private const val INITIAL_SHARE = 0.4f

private const val FAILED_GAP = 32

private val ADD_ICON = 40.tvDp
private val ADD_EDGE = 2.tvDp
private const val ADD_EDGE_ALPHA = 0.28f

// One account's profiles, centered; more than fit start at the safe area's edge, run off the screen's, and scroll to keep
// the focused one in view. Left and Right stay in the row. `account` is the account's label, read with each name; null
// for the only one. `onAdd`, where given, adds a last disc for Add a profile.
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ProfileRow(
    discs: List<ProfileTile>,
    size: DiscSize,
    account: String?,
    focus: WhosWatchingFocus,
    onChoose: (AccountProfile) -> Unit,
    onAdd: (() -> Unit)?,
) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        // Room past the focused disc keeps a little of the next one in view.
        CompositionLocalProvider(LocalBringIntoViewSpec provides rememberNextInView((size.pitch / 2).tvDp)) {
            Row(
                Modifier
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = (Tokens.sysSpaceInsetX - (size.pitch - size.disc) / 2).tvDp)
                    .staysSideways()
                    .focusGroup(),
            ) {
                discs.forEach { tile ->
                    ProfileChoice(tile, size, account, focus, onClick = { onChoose(tile.profile) })
                }
                if (onAdd != null) AddProfileChoice(size, focus, onAdd)
            }
        }
    }
}

// Left and Right at the row's ends go nowhere, never to another row's disc that happens to lie further out.
private fun Modifier.staysSideways(): Modifier = focusProperties {
    onExit = {
        val direction = requestedFocusDirection
        if (direction == FocusDirection.Left || direction == FocusDirection.Right) cancelFocusChange()
    }
}

// A profile as its row shows it. `opening` once it has been opening long enough to say so.
internal data class ProfileTile(val profile: AccountProfile, val name: String, val opening: Boolean) {
    val key: String = profile.fingerprint
}

// A profile's disc with its name under it.
@Composable
private fun ProfileChoice(
    tile: ProfileTile,
    size: DiscSize,
    account: String?,
    focus: WhosWatchingFocus,
    onClick: () -> Unit,
) {
    val opening = stringResource(R.string.who_opening)
    DiscChoice(
        tile.key,
        words = if (tile.opening) opening else tile.name,
        spoken = listOfNotNull(tile.name, account).distinct().joinToString(),
        size,
        focus,
        onClick,
        Modifier.semantics { if (tile.opening) stateDescription = opening },
    ) {
        ProfileDisc(tile.name, tile.profile.profile.id, size.disc, INITIAL_SHARE)
    }
}

// Add a profile: a clear disc with a plus.
@Composable
private fun AddProfileChoice(size: DiscSize, focus: WhosWatchingFocus, onClick: () -> Unit) {
    val words = stringResource(R.string.profile_add)
    val edge = OctaveColors.textPrimary.copy(alpha = ADD_EDGE_ALPHA)
    DiscChoice(
        ADD_PROFILE_KEY,
        words,
        spoken = words,
        size,
        focus,
        onClick,
        Modifier.onGloballyPositioned { focus.addProfileBounds = it.boundsInRoot() },
    ) {
        Box(
            Modifier.size(size.disc.tvDp).border(ADD_EDGE, edge, CircleShape),
            contentAlignment = Alignment.Center,
        ) { Icon(SharedR.drawable.ic_add, ADD_ICON, OctaveColors.textPrimary) }
    }
}

// A disc with words under it. Focus rings and lifts the disc alone; the words brighten.
@Composable
private fun DiscChoice(
    key: String,
    words: String,
    spoken: String,
    size: DiscSize,
    focus: WhosWatchingFocus,
    onClick: () -> Unit,
    modifier: Modifier,
    disc: @Composable () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val ringed = focused || LocalAwaited.current == key
    Column(
        modifier
            .width(size.pitch.tvDp)
            .focusRequester(focus.requester(key))
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) focus.focused(key)
            }
            .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = spoken
                role = Role.Button
                onClick { onClick(); true }
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .focusLift(ringed, BUTTON_LIFT)
                .focusRing(ringed, OctaveColors.focusRing, corner = (size.disc / 2).tvDp),
        ) { disc() }
        OctaveText(
            words,
            OctaveType.body.copy(
                fontSize = size.words,
                fontWeight = if (ringed) FontWeight.SemiBold else FontWeight.Normal,
                textAlign = TextAlign.Center,
            ),
            Modifier.fillMaxWidth().padding(top = NAME_GAP.tvDp),
            color = if (ringed) OctaveColors.textPrimary else OctaveColors.textSecondary,
            maxLines = 1,
        )
    }
}

// An account's row while its profiles load with nothing remembered: holds empty room in the discs' place, with no
// placeholder discs. Where `spoken`, a screen reader hears that it is loading.
@Composable
internal fun LoadingRow(size: DiscSize, spoken: Boolean) {
    val loading = sharedWords(SharedR.string.state_loading)
    InTheDiscsPlace(size) {
        val state = if (spoken) {
            Modifier.semantics {
                contentDescription = loading
                liveRegion = LiveRegionMode.Polite
            }
        } else {
            Modifier.clearAndSetSemantics {}
        }
        Box(state)
    }
}

// Why an account's profiles didn't come, where they would be, and Try again.
@Composable
internal fun FailedRow(
    size: DiscSize,
    words: String,
    account: String?,
    requester: FocusRequester,
    takesOver: Boolean,
    onFocused: () -> Unit,
    retrying: Boolean,
    onRetry: () -> Unit,
) {
    val label = sharedWords(if (retrying) SharedR.string.state_trying_again else SharedR.string.action_try_again)
    InTheDiscsPlace(size) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(FAILED_GAP.tvDp),
        ) {
            Refusal(words)
            SignInButton(
                label,
                requester,
                if (retrying) ButtonLook.Busy else ButtonLook.Secondary,
                Modifier.onFocusChanged { if (it.isFocused) onFocused() },
                roomForLift = false,
                takesOver = takesOver,
                spoken = listOfNotNull(label, account).joinToString(),
                onClick = onRetry,
            )
        }
    }
}

// The room a name takes under its disc, one line of it.
@Composable
private fun nameRoom(size: DiscSize): Dp {
    val nameLine = size.words.value * 2f * OctaveType.body.lineHeight.value * LocalDensity.current.fontScale
    return (NAME_GAP + nameLine.roundToInt()).tvDp
}

// As tall as a row of discs with their names, so that nothing under it moves as they come.
@Composable
private fun InTheDiscsPlace(size: DiscSize, content: @Composable () -> Unit) {
    Box(
        Modifier.fillMaxWidth().heightIn(min = size.disc.tvDp + nameRoom(size)),
        contentAlignment = Alignment.Center,
    ) { content() }
}
