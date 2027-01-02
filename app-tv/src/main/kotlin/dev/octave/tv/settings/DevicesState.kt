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

internal enum class DeviceRefresh { Read, Retry, AfterRemoved, AfterMissing }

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

    // The open page, which hears how a load or a sign-out ended; `previous` is what showed before the load.
    var onLoaded: ((previous: List<SignedInDevice>, DeviceRefresh, DeviceLoadOutcome) -> Unit)? = null
    var onSignedOut: ((SignedInDevice, DeviceSignOutOutcome) -> Unit)? = null

    private var initialized = false
    private var accountEpoch = 0
    private var listGeneration = 0
    // A list asked for before this one is out of date.
    private var oldestWanted = 0
    private var listJobs = emptyList<Job>()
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
        loaded = false
        return true
    }

    // Asks even while a list is on its way: that one was sent before whatever brought the viewer here.
    fun read() {
        if (bound == null) return
        fetch(DeviceRefresh.Read)
    }

    fun retry() {
        if (bound == null) return
        fetch(DeviceRefresh.Retry)
    }

    fun forgetFailures() {
        failures = emptySet()
    }

    fun signOutDevice(device: SignedInDevice) {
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
                onSignedOut?.invoke(device, DeviceSignOutOutcome.Stale)
                return@launch
            }
            busy = busy - id
            signOutJobs.remove(id)
            when {
                answer is Answered.Ok -> removed(signedIn, device)
                answer is Answered.Refused && endsSession(answer) -> endSessionFromSignOut(signedIn, device)
                answer is Answered.Refused && answer.reason == DEVICE_NOT_FOUND -> {
                    rows = rows.filterNot { it.id == id }
                    failures = failures - id
                    onSignedOut?.invoke(device, DeviceSignOutOutcome.Refetched)
                    fetch(DeviceRefresh.AfterMissing)
                }
                else -> {
                    failures = failures + id
                    onSignedOut?.invoke(device, DeviceSignOutOutcome.Failed)
                }
            }
        }
        signOutJobs[id] = job
    }

    private fun removed(signedIn: SignedInServer, device: SignedInDevice) {
        rows = rows.filterNot { it.id == device.id }
        failures = failures - device.id
        onSignedOut?.invoke(device, DeviceSignOutOutcome.Removed)
        // Only the same credential's list replaces the rows removed above; a stale account is caught by epoch.
        if (bound === signedIn) fetch(DeviceRefresh.AfterRemoved)
    }

    private fun fetch(refresh: DeviceRefresh) {
        val signedIn = bound ?: return
        val startedEpoch = accountEpoch
        val generation = ++listGeneration
        // Anything but a quiet read replaces what is on its way: an older list may still name a removed device.
        if (refresh != DeviceRefresh.Read) {
            cancelList()
            oldestWanted = generation
        }
        loading = true
        listJobs = listJobs.filter { it.isActive } + scope.launch {
            val answer = signedIn.listDevices()
            if (startedEpoch != accountEpoch || bound !== signedIn || generation < oldestWanted) {
                onLoaded?.invoke(rows, refresh, DeviceLoadOutcome.Stale)
                return@launch
            }
            oldestWanted = generation + 1
            loading = generation != listGeneration
            when {
                answer is Answered.Ok -> show(answer.value, refresh)
                answer is Answered.Refused && endsSession(answer) -> endSessionFromLoad(signedIn, refresh)
                // A quiet read that fails leaves a list already shown, and says nothing while a newer one is on its way.
                refresh == DeviceRefresh.Read && (loaded || loading) -> Unit
                else -> {
                    val previous = rows
                    failed = true
                    rows = emptyList()
                    failures = emptySet()
                    onLoaded?.invoke(previous, refresh, DeviceLoadOutcome.Failed)
                }
            }
        }
    }

    private fun show(devices: List<SignedInDevice>, refresh: DeviceRefresh) {
        val previous = rows
        val ordered = orderedDevices(devices)
        val keptIds = ordered.map { it.id }.toSet()
        failed = false
        loaded = true
        rows = ordered
        failures = failures.filter { it in keptIds }.toSet()
        onLoaded?.invoke(previous, refresh, DeviceLoadOutcome.Loaded)
    }

    private fun endSessionFromLoad(signedIn: SignedInServer, refresh: DeviceRefresh) {
        endSession(signedIn)
        scope.launch {
            endAtServer(signedIn)
            onLoaded?.invoke(emptyList(), refresh, DeviceLoadOutcome.Ended)
            onSignInEnded()
        }
    }

    private fun endSessionFromSignOut(signedIn: SignedInServer, device: SignedInDevice) {
        endSession(signedIn)
        scope.launch {
            endAtServer(signedIn)
            onSignedOut?.invoke(device, DeviceSignOutOutcome.Ended)
            onSignInEnded()
        }
    }

    // Ends the local sign-in the way the rest of the app does once the server says it ended: forget this sign-in,
    // and only it, then let the app return to Who's watching?.
    private suspend fun endAtServer(signedIn: SignedInServer) {
        withContext(Dispatchers.IO) { signedIn.signOut() }
    }

    private fun endSession(signedIn: SignedInServer) {
        accountEpoch++
        cancelList()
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
        listJobs.forEach(Job::cancel)
        listJobs = emptyList()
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
