package dev.octave.tv.settings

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
    return otherDeviceIds(deviceRows).map(Choice::Device)
}

// Reads everything for the account in use. Where that changed under the page, every stale row and control goes.
internal fun SettingsState.bindAccount(active: SignedInServer?) {
    account?.let { reads.read(active, it) }
    if (seen === active) return
    seen = active
    languageMenu = null
    confirmingId = null
    confirmFocus = ConfirmFocus.Cancel
    rowBounds.clear()
    if (section != Section.Languages && section != Section.SignedInDevices) return
    inChoices = false
    row = 0
    if (section == Section.Languages) refocusOnPage() else refocus()
}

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

// A list that didn't load leaves Try again focused as the section is reached.
internal fun SettingsState.openDevicesSection() {
    if (!devicesFailed) return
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
    devices.signOutDevice(device)
    focusHere()
}

internal fun SettingsState.closeConfirm() {
    confirmingId = null
    confirmFocus = ConfirmFocus.Cancel
    refocus()
}

internal fun SettingsState.retryDevices() {
    if (!devicesBound || devices.loading) return
    devices.retry()
    focusHere()
}

// What arrives moves no focus from the sections; in the choices it stays on the same device while that one is there.
internal fun SettingsState.devicesArrived(
    previous: List<SignedInDevice>,
    refresh: DeviceRefresh,
    outcome: DeviceLoadOutcome,
) {
    if (section != Section.SignedInDevices || outcome == DeviceLoadOutcome.Stale) return
    val focused = otherDeviceIds(previous).getOrNull(row)
    // A refetch that drops the device being confirmed closes its question, so no stale id traps the keys.
    val questionGone = confirmingId != null && confirmingDevice == null
    if (questionGone || outcome != DeviceLoadOutcome.Loaded) {
        confirmingId = null
        confirmFocus = ConfirmFocus.Cancel
    }
    if (outcome == DeviceLoadOutcome.Ended) {
        inChoices = false
        row = 0
        return
    }
    if (!inChoices) return
    val unchanged = otherDeviceIds(previous) == otherDeviceIds(devices.rows)
    val shown = choicesOf(Section.SignedInDevices)
    // Nothing left to choose can still be unchanged devices: the focused Try again went, and only this TV is listed.
    if (refresh == DeviceRefresh.Read && unchanged && shown.isNotEmpty() && !questionGone) return
    if (shown.isEmpty()) {
        inChoices = false
        row = 0
    } else {
        val followed = focused?.let { shown.indexOf(Choice.Device(it)) } ?: -1
        row = if (followed >= 0) followed else row.coerceIn(0, shown.lastIndex)
    }
    refocusOnPage()
}

private fun otherDeviceIds(rows: List<SignedInDevice>): List<String> =
    rows.filterNot { it.current }.distinctBy { it.id.lowercase(Locale.ROOT) }.map { it.id }

internal fun SettingsState.deviceSignedOut(device: SignedInDevice, outcome: DeviceSignOutOutcome) {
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
