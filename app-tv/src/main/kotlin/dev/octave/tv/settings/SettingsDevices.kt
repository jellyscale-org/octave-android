package dev.octave.tv.settings

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import dev.octave.contract.SignedInDevice
import dev.octave.session.SignedInServer
import java.util.Locale

// Rows and controls are offered only for the credential that fetched them; a changed account hides them at once.
internal val SettingsState.devicesBound: Boolean
    get() = activeAccount != null && devices.bound === activeAccount

internal val SettingsState.deviceRows: List<SignedInDevice>
    get() = if (devicesBound) devices.rows else emptyList()

internal val SettingsState.devicesFailed: Boolean
    get() = devicesBound && devices.failed

internal val SettingsState.devicesLoading: Boolean
    get() = !devicesBound || devices.loading

internal val SettingsState.devicesLoaded: Boolean
    get() = devicesBound && devices.loaded

internal val SettingsState.devicesBusy: Boolean
    get() = confirmingId?.let { it in devices.busy } == true

internal val SettingsState.confirmingDevice: SignedInDevice?
    get() = confirmingId?.let { id -> if (devicesBound) deviceRows.firstOrNull { it.id == id } else null }

internal fun SettingsState.deviceChoices(): List<Choice> {
    if (!devicesBound) return emptyList()
    if (devices.failed) return listOf(Choice.DevicesRetry)
    return deviceRows
        .filterNot { it.current }
        .distinctBy { it.id.lowercase(Locale.ROOT) }
        .map { Choice.Device(it.id) }
}

// The account in use changed: drop every stale row and control, and refetch before offering another.
internal fun SettingsState.bindAccount(active: SignedInServer?) {
    val changed = devices.bind(active)
    if (!changed) return
    confirmingId = null
    confirmFocus = ConfirmFocus.Cancel
    deviceRowBounds.clear()
    if (section != Section.SignedInDevices) return
    inChoices = false
    row = 0
    devices.ensureLoaded { refresh, outcome -> devicesLoaded(refresh, outcome) }
    refocus()
}

internal fun SettingsState.rememberDeviceRow(id: String, bounds: Rect) {
    deviceRowBounds[id] = bounds
}

internal fun SettingsState.deviceRowBounds(id: String): Rect? = deviceRowBounds[id]

internal fun SettingsState.pressConfirm(key: Key) {
    when (key) {
        Key.DirectionUp -> moveConfirm(ConfirmFocus.Cancel)
        Key.DirectionDown -> moveConfirm(ConfirmFocus.SignOut)
        Key.DirectionCenter, Key.Enter, Key.NumPadEnter ->
            if (confirmFocus == ConfirmFocus.Cancel) confirmCancel() else confirmSignOut()
    }
}

private fun SettingsState.moveConfirm(next: ConfirmFocus) {
    if (devicesBusy || confirmFocus == next) return
    confirmFocus = next
    focusHere()
}

// Each visit to Signed-in devices keeps its rows bound to the account in use and loads them once; an earlier
// failure leaves Try again focused as the section is reached.
internal fun SettingsState.openDevicesSection() {
    devices.bind(activeAccount)
    devices.ensureLoaded { refresh, outcome -> devicesLoaded(refresh, outcome) }
    if (!devices.failed || !devicesBound) return
    inChoices = true
    row = 0
    refocus()
}

// Opens the sign-out question at a row, with Cancel focused.
internal fun SettingsState.openConfirm(id: String) {
    if (!devicesBound || id in devices.busy) return
    val shown = choicesOf(Section.SignedInDevices)
    val at = shown.indexOf(Choice.Device(id))
    if (at < 0) return
    inChoices = true
    row = at
    confirmingId = id
    confirmFocus = ConfirmFocus.Cancel
    refocus()
}

internal fun SettingsState.confirmCancel() {
    if (devicesBusy) return
    closeConfirm()
}

internal fun SettingsState.confirmSignOut() {
    if (devicesBusy) return
    val id = confirmingId ?: return
    val device = deviceRows.firstOrNull { it.id == id } ?: return closeConfirm()
    if (!devicesBound || device.current) return closeConfirm()
    confirmFocus = ConfirmFocus.SignOut
    devices.signOutDevice(
        device,
        { signedOut, outcome -> deviceSignedOut(signedOut, outcome) },
        { refresh, outcome -> devicesLoaded(refresh, outcome) },
    )
    focusHere()
}

internal fun SettingsState.closeConfirm() {
    confirmingId = null
    confirmFocus = ConfirmFocus.Cancel
    refocus()
}

internal fun SettingsState.retryDevices() {
    if (!devicesBound || devices.loading) return
    devices.retry { refresh, outcome -> devicesLoaded(refresh, outcome) }
    focusHere()
}

private fun SettingsState.devicesLoaded(refresh: DeviceRefresh, outcome: DeviceLoadOutcome) {
    if (section != Section.SignedInDevices) return
    when (outcome) {
        DeviceLoadOutcome.Stale -> Unit
        DeviceLoadOutcome.Ended -> {
            confirmingId = null
            confirmFocus = ConfirmFocus.Cancel
            inChoices = false
            row = 0
        }
        DeviceLoadOutcome.Failed -> {
            confirmingId = null
            confirmFocus = ConfirmFocus.Cancel
            inChoices = true
            row = 0
            refocus()
        }
        DeviceLoadOutcome.Loaded -> loadedDevices(refresh)
    }
}

private fun SettingsState.loadedDevices(refresh: DeviceRefresh) {
    // A refetch that drops the device being confirmed closes its question, so no stale id traps the keys.
    if (confirmingId != null && confirmingDevice == null) {
        confirmingId = null
        confirmFocus = ConfirmFocus.Cancel
    }
    if (refresh == DeviceRefresh.Initial) return
    val shown = choicesOf(Section.SignedInDevices)
    if (refresh == DeviceRefresh.Retry) {
        if (shown.isEmpty()) {
            inChoices = false
            row = 0
        } else {
            inChoices = true
            row = 0
        }
        refocus()
        return
    }
    if (!inChoices) return
    if (shown.isEmpty()) {
        inChoices = false
        row = 0
    } else {
        row = row.coerceIn(0, shown.lastIndex)
    }
    refocus()
}

private fun SettingsState.deviceSignedOut(device: SignedInDevice, outcome: DeviceSignOutOutcome) {
    // A stale completion belongs to another sign-in: it must not close this sign-in's question or move its focus.
    if (outcome == DeviceSignOutOutcome.Stale) return
    val id = device.id
    if (confirmingId == id) {
        confirmingId = null
        confirmFocus = ConfirmFocus.Cancel
    }
    if (section != Section.SignedInDevices) return
    when (outcome) {
        DeviceSignOutOutcome.Stale -> Unit
        DeviceSignOutOutcome.Ended -> {
            inChoices = false
            row = 0
        }
        DeviceSignOutOutcome.Failed -> focusFailedDevice(id)
        DeviceSignOutOutcome.Removed -> focusAfterRemoved()
        DeviceSignOutOutcome.Refetched -> focusAfterMissing(id)
    }
}

// A row left the list: focus goes to the next row, else the one before it, else the section.
private fun SettingsState.focusAfterRemoved() {
    val shown = choicesOf(Section.SignedInDevices)
    if (shown.isEmpty()) {
        inChoices = false
        row = 0
    } else {
        row = row.coerceIn(0, shown.lastIndex)
    }
    refocus()
}

// The server says the row was already gone, and a refetch follows: focus leaves it for the next row meanwhile.
private fun SettingsState.focusAfterMissing(id: String) {
    val shown = choicesOf(Section.SignedInDevices)
    val at = shown.indexOf(Choice.Device(id))
    if (at < 0) {
        // The row was already removed, so the current row index points at the next device.
        focusAfterRemoved()
        return
    }
    val next = when {
        at < 0 -> null
        at + 1 <= shown.lastIndex -> at + 1
        at - 1 >= 0 -> at - 1
        else -> null
    }
    if (next == null) {
        inChoices = false
        row = 0
    } else {
        row = next
    }
    refocus()
}

private fun SettingsState.focusFailedDevice(id: String) {
    val shown = choicesOf(Section.SignedInDevices)
    val at = shown.indexOf(Choice.Device(id))
    if (at < 0) {
        inChoices = false
        row = 0
    } else {
        inChoices = true
        row = at
    }
    refocus()
}
