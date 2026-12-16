package dev.octave.tv.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.octave.contract.Action
import dev.octave.contract.SignedInDevice
import dev.octave.session.Answered
import dev.octave.session.SignedInServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class DeviceRefresh { Initial, Retry, AfterRemoved, AfterMissing }

internal enum class DeviceLoadOutcome { Loaded, Failed, Stale, Ended }

internal enum class DeviceSignOutOutcome { Removed, Refetched, Failed, Stale, Ended }

// The signed-in devices list and sign-out calls, bound to the credential that fetched the list. Every request and
// its answer belongs to one sign-in: a changed account drops the rows and controls at once, cancels work already out,
// and refetches under the new credential.
internal class DevicesState(
    private val scope: CoroutineScope,
    private val onSignInEnded: () -> Unit,
) {
    var bound by mutableStateOf<SignedInServer?>(null)
        private set
    var rows by mutableStateOf<List<SignedInDevice>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    var failures by mutableStateOf<Set<String>>(emptySet())
        private set
    var busy by mutableStateOf<Set<String>>(emptySet())
        private set
    var loaded by mutableStateOf(false)
        private set

    private var initialized = false
    private var attempted = false
    private var accountEpoch = 0
    private var listGeneration = 0
    private var listJob: Job? = null
    private val signOutJobs = mutableMapOf<String, Job>()

    // Answers whether the bound account changed. A change drops every row and control before anything is asked.
    fun bind(account: SignedInServer?): Boolean {
        if (initialized && account === bound) return false
        initialized = true
        accountEpoch++
        cancelList()
        cancelSignOuts()
        bound = account
        rows = emptyList()
        loading = false
        failed = false
        failures = emptySet()
        busy = emptySet()
        attempted = false
        loaded = false
        return true
    }

    fun ensureLoaded(onLoad: (DeviceRefresh, DeviceLoadOutcome) -> Unit) {
        if (attempted || loading || bound == null) return
        attempted = true
        fetch(DeviceRefresh.Initial, onLoad)
    }

    fun retry(onLoad: (DeviceRefresh, DeviceLoadOutcome) -> Unit) {
        if (loading || bound == null) return
        attempted = true
        fetch(DeviceRefresh.Retry, onLoad)
    }

    fun signOutDevice(
        device: SignedInDevice,
        onSignedOut: (SignedInDevice, DeviceSignOutOutcome) -> Unit,
        onLoad: (DeviceRefresh, DeviceLoadOutcome) -> Unit,
    ) {
        val signedIn = bound ?: return
        val id = device.id
        if (device.current || id in busy || rows.none { it.id == id }) return
        busy = busy + id
        val startedEpoch = accountEpoch
        val job = scope.launch {
            val answer = signedIn.signOutDevice(id)
            if (startedEpoch != accountEpoch || bound !== signedIn) {
                // Stale for another sign-in: its jobs were already dropped on the change, and a new job for this id
                // under the new sign-in must not be removed here.
                onSignedOut(device, DeviceSignOutOutcome.Stale)
                return@launch
            }
            busy = busy - id
            signOutJobs.remove(id)
            when {
                answer is Answered.Ok -> removed(signedIn, device, onSignedOut, onLoad)
                answer is Answered.Refused && endsSession(answer) -> endSessionFromSignOut(signedIn, device, onSignedOut)
                answer is Answered.Refused && answer.reason == DEVICE_NOT_FOUND -> {
                    rows = rows.filterNot { it.id == id }
                    failures = failures - id
                    onSignedOut(device, DeviceSignOutOutcome.Refetched)
                    fetch(DeviceRefresh.AfterMissing, onLoad)
                }
                else -> {
                    failures = failures + id
                    onSignedOut(device, DeviceSignOutOutcome.Failed)
                }
            }
        }
        signOutJobs[id] = job
    }

    private fun removed(
        signedIn: SignedInServer,
        device: SignedInDevice,
        onSignedOut: (SignedInDevice, DeviceSignOutOutcome) -> Unit,
        onLoad: (DeviceRefresh, DeviceLoadOutcome) -> Unit,
    ) {
        rows = rows.filterNot { it.id == device.id }
        failures = failures - device.id
        onSignedOut(device, DeviceSignOutOutcome.Removed)
        // Only the same credential's list replaces the rows removed above; a stale account is caught by epoch.
        if (bound === signedIn) fetch(DeviceRefresh.AfterRemoved, onLoad)
    }

    private fun fetch(refresh: DeviceRefresh, onLoad: (DeviceRefresh, DeviceLoadOutcome) -> Unit) {
        val signedIn = bound ?: return
        val startedEpoch = accountEpoch
        val generation = ++listGeneration
        listJob?.cancel()
        loading = true
        if (refresh != DeviceRefresh.Retry) failed = false
        listJob = scope.launch {
            val answer = signedIn.listDevices()
            if (startedEpoch != accountEpoch || bound !== signedIn || generation != listGeneration) {
                onLoad(refresh, DeviceLoadOutcome.Stale)
                return@launch
            }
            loading = false
            when {
                answer is Answered.Ok -> loaded(answer.value, refresh, onLoad)
                answer is Answered.Refused && endsSession(answer) -> endSessionFromLoad(signedIn, refresh, onLoad)
                else -> {
                    failed = true
                    rows = emptyList()
                    failures = emptySet()
                    onLoad(refresh, DeviceLoadOutcome.Failed)
                }
            }
        }
    }

    private fun loaded(
        devices: List<SignedInDevice>,
        refresh: DeviceRefresh,
        onLoad: (DeviceRefresh, DeviceLoadOutcome) -> Unit,
    ) {
        val ordered = orderedDevices(devices)
        val keptIds = ordered.map { it.id }.toSet()
        failed = false
        loaded = true
        rows = ordered
        failures = failures.filter { it in keptIds }.toSet()
        onLoad(refresh, DeviceLoadOutcome.Loaded)
    }

    private fun endSessionFromLoad(
        signedIn: SignedInServer,
        refresh: DeviceRefresh,
        onLoad: (DeviceRefresh, DeviceLoadOutcome) -> Unit,
    ) {
        endSession(signedIn, cancelListJob = false)
        scope.launch {
            endAtServer(signedIn)
            onLoad(refresh, DeviceLoadOutcome.Ended)
            onSignInEnded()
        }
    }

    private fun endSessionFromSignOut(
        signedIn: SignedInServer,
        device: SignedInDevice,
        onSignedOut: (SignedInDevice, DeviceSignOutOutcome) -> Unit,
    ) {
        endSession(signedIn, cancelListJob = true)
        scope.launch {
            endAtServer(signedIn)
            onSignedOut(device, DeviceSignOutOutcome.Ended)
            onSignInEnded()
        }
    }

    // Ends the local sign-in the way the rest of the app does once the server says it ended: forget this sign-in,
    // and only it, then let the app return to Choose an account.
    private suspend fun endAtServer(signedIn: SignedInServer) {
        withContext(Dispatchers.IO) { signedIn.signOut() }
    }

    private fun endSession(signedIn: SignedInServer, cancelListJob: Boolean) {
        accountEpoch++
        listGeneration++
        val runningList = listJob
        listJob = null
        if (cancelListJob) runningList?.cancel()
        cancelSignOuts()
        bound = null
        rows = emptyList()
        loading = false
        failed = false
        failures = emptySet()
        busy = emptySet()
        loaded = false
        initialized = true
    }

    private fun cancelList() {
        listGeneration++
        listJob?.cancel()
        listJob = null
    }

    private fun cancelSignOuts() {
        signOutJobs.values.forEach { job -> job.cancel() }
        signOutJobs.clear()
        busy = emptySet()
    }

    fun dispose() {
        accountEpoch++
        cancelList()
        cancelSignOuts()
    }

    private companion object {
        const val DEVICE_NOT_FOUND = "device-not-found"
    }
}

internal fun endsSession(answer: Answered.Refused): Boolean =
    answer.action == Action.SIGN_IN.wire || answer.reason == "not-signed-in"
