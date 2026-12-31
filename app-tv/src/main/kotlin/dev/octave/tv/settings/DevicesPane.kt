package dev.octave.tv.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import dev.octave.contract.SignedInDevice
import dev.octave.tv.R
import dev.octave.tv.grid.TonightClock
import dev.octave.tv.sharedWords
import dev.octave.tv.signin.ButtonLook
import dev.octave.tv.signin.SignInButton
import dev.octave.tv.title.drawnOnlyWhole
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.R as SharedR

private val DEVICE_ROW_MIN = 96.tvDp
private val DEVICE_ROW_PADDING_Y = 14.tvDp
private val DEVICE_CORNER = 12.tvDp
private val WORDS_GAP = 4.tvDp
private val TRAILING_GAP = 16.tvDp
private val ERROR_GAP = 16.tvDp
private val ERROR_PADDING_Y = 8.tvDp

private val MENU_HEADING_GAP = 12.tvDp
private val MENU_BUTTONS_GAP = 28.tvDp
private val MENU_BUTTON_GAP = 16.tvDp

@Composable
internal fun ColumnScope.SignedInDevicesChoices(state: SettingsState) {
    val nowMillis = TonightClock.now()
    GroupLabel(stringResource(R.string.settings_signed_in_as_you))
    Rows(ROW_GAP) {
        if (state.devicesFailed) {
            val words = stringResource(R.string.settings_devices_load_failed)
            LoadError(words, state.requester(Choice.DevicesRetry.key), onRetry = state::retryDevices)
            return@Rows
        }
        val shown = state.deviceRows
        if (shown.isEmpty()) return@Rows
        val withNote = state.devicesBound && !state.devicesFailed
        val note = stringResource(R.string.settings_devices_note)
        val last = shown.last()
        shown.dropLast(1).forEach { device ->
            if (device.current) CurrentDeviceRow(device, nowMillis)
            else DeviceSignOutRow(state, device, nowMillis)
        }
        when {
            !withNote && last.current -> CurrentDeviceRow(last, nowMillis)
            !withNote -> DeviceSignOutRow(state, last, nowMillis)
            last.current -> {
                CurrentDeviceRow(last, nowMillis)
                Note(note, Modifier.padding(top = NOTE_ABOVE - ROW_GAP))
            }
            else -> LastRowWithNote(note) { DeviceSignOutRow(state, last, nowMillis) }
        }
    }
}

// Why a section's choices didn't load, over Try again.
@Composable
internal fun LoadError(words: String, tryAgain: FocusRequester, onRetry: () -> Unit) {
    Column(
        Modifier.padding(horizontal = ROW_PADDING_X, vertical = ERROR_PADDING_Y),
        verticalArrangement = Arrangement.spacedBy(ERROR_GAP),
    ) {
        FailedLine(words, Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Assertive })
        SignInButton(
            sharedWords(SharedR.string.action_try_again),
            tryAgain,
            ButtonLook.Secondary,
            roomForLift = false,
            onClick = onRetry,
        )
    }
}

@Composable
private fun CurrentDeviceRow(device: SignedInDevice, nowMillis: Long) {
    val name = deviceName(device)
    val dates = deviceDatesLine(device, nowMillis)
    val trailing = stringResource(SharedR.string.devices_this_device)
    val spoken = listOfNotNull(name, dates, trailing).joinToString(", ")
    Row(
        Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) { contentDescription = spoken }
            .heightIn(min = DEVICE_ROW_MIN)
            .padding(horizontal = ROW_PADDING_X, vertical = DEVICE_ROW_PADDING_Y),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DeviceWords(name, dates, failed = false)
        OctaveText(trailing, OctaveType.meta, Modifier.padding(start = TRAILING_GAP), OctaveColors.textSecondary, maxLines = 1)
    }
}

@Composable
private fun DeviceSignOutRow(state: SettingsState, device: SignedInDevice, nowMillis: Long) {
    var focused by remember(device.id) { mutableStateOf(false) }
    val name = deviceName(device)
    val failed = device.id in state.devices.failures
    val failure = stringResource(R.string.settings_devices_sign_out_failed)
    val status = if (failed) failure else deviceDatesLine(device, nowMillis)
    val trailing = stringResource(SharedR.string.action_sign_out)
    val spoken = listOfNotNull(name, status, trailing).joinToString(", ")
    val choice = Choice.Device(device.id)
    Row(
        Modifier
            .fillMaxWidth()
            .drawnOnlyWhole()
            .onGloballyPositioned { state.rowBounds[choice.key] = it.boundsInRoot() }
            .focusRequester(state.requester(choice.key))
            .onFocusChanged { focused = it.isFocused }
            .clickable(interactionSource = null, indication = null, role = Role.Button) { state.openConfirm(device.id) }
            .semantics {
                contentDescription = spoken
                role = Role.Button
            }
            .focusRing(focused, OctaveColors.focusRing, DEVICE_CORNER)
            .heightIn(min = DEVICE_ROW_MIN)
            .padding(horizontal = ROW_PADDING_X, vertical = DEVICE_ROW_PADDING_Y),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DeviceWords(name, status, failed = failed)
        OctaveText(trailing, OctaveType.meta, Modifier.padding(start = TRAILING_GAP), OctaveColors.textSecondary, maxLines = 1)
    }
}

@Composable
private fun RowScope.DeviceWords(name: String?, status: String, failed: Boolean) {
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(WORDS_GAP)) {
        name?.let { OctaveText(it, OctaveType.body, color = OctaveColors.textPrimary) }
        if (failed) {
            FailedLine(status, Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Assertive })
            return@Column
        }
        OctaveText(status, OctaveType.meta, color = OctaveColors.textSecondary)
    }
}

@Composable
private fun deviceDatesLine(device: SignedInDevice, nowMillis: Long): String {
    val locale = LocalConfiguration.current.locales[0]
    val unknown = stringResource(SharedR.string.info_unknown)
    val signedInDate = deviceDayText(device.signedInAt, locale) ?: unknown
    val lastUsed = when (val used = lastUsedOf(device, nowMillis, locale)) {
        LastUsed.Now -> stringResource(R.string.settings_devices_now)
        LastUsed.Today -> stringResource(R.string.settings_devices_today)
        is LastUsed.Day -> used.text
        LastUsed.Unknown -> unknown
    }
    val signedIn = sharedWords(R.string.settings_device_signed_in, "date" to signedInDate)
    val lastUsedWords = sharedWords(SharedR.string.devices_last_used, "when" to lastUsed)
    return sharedWords(SharedR.string.format_fact_pair, "first" to signedIn, "rest" to lastUsedWords)
}

// The confirmation menu at its row: heading, what happens, Cancel focused over Sign out, over the 30% dim.
@Composable
internal fun DeviceSignOutLayer(state: SettingsState, device: SignedInDevice, origin: Offset) {
    val shownName = deviceName(device) ?: stringResource(SharedR.string.approve_device)
    val title = sharedWords(R.string.settings_devices_sign_out_title, "name" to shownName)
    val body = stringResource(R.string.settings_devices_sign_out_body)
    SettingsMenu(state.rowBounds[Choice.Device(device.id).key], origin, title) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            OctaveText(title, MENU_HEADING, Modifier.semantics { heading() }, OctaveColors.textPrimary)
            Spacer(Modifier.height(MENU_HEADING_GAP))
            OctaveText(body, OctaveType.body, color = OctaveColors.textPrimary)
            Spacer(Modifier.height(MENU_BUTTONS_GAP))
            Column(verticalArrangement = Arrangement.spacedBy(MENU_BUTTON_GAP)) {
                SignInButton(
                    sharedWords(SharedR.string.action_cancel),
                    state.requester(confirmKey(ConfirmFocus.Cancel)),
                    ButtonLook.Secondary,
                    Modifier.fillMaxWidth(),
                    roomForLift = false,
                    onClick = state::confirmCancel,
                )
                SignInButton(
                    sharedWords(SharedR.string.action_sign_out),
                    state.requester(confirmKey(ConfirmFocus.SignOut)),
                    ButtonLook.Primary,
                    Modifier.fillMaxWidth(),
                    roomForLift = false,
                    onClick = state::confirmSignOut,
                )
            }
        }
    }
}
