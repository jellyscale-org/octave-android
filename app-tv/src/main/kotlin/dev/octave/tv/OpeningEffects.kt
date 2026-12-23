package dev.octave.tv

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.octave.session.SignedInServer
import dev.octave.tv.accounts.OpenProblem
import dev.octave.tv.accounts.SignOuts
import dev.octave.tv.accounts.TvProfiles
import dev.octave.tv.settings.KeptChoices
import dev.octave.tv.settings.KeptSettings
import dev.octave.tv.settings.fingerprintOf
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

// How long between asking which profile is in use, where a switch was never answered.
private const val UNSURE_MILLIS = 15_000L

// Presses made as one screen gives way to another wait for the next one's focus, whatever made it change.
@Composable
internal fun HoldPressesAsItChanges(shown: Any, gate: KeyGate) {
    val last = remember { arrayOf(shown) }
    if (last[0] != shown) gate.close()
    SideEffect { last[0] = shown }
}

// The account in use goes once Session holds it no longer: its server refused a request, or a sign-out the viewer
// stopped waiting for got through after all.
@Composable
internal fun ForgetsWhatSessionForgot(profiles: TvProfiles, accounts: List<SignedInServer>, signOuts: SignOuts) {
    val underWay = signOuts.underWay
    LaunchedEffect(accounts, underWay) {
        val inUse = profiles.inUse ?: return@LaunchedEffect
        if (!underWay && inUse.account !in accounts) profiles.signedOut(inUse.account, notice = true)
    }
}

// Another device can remove the profile in use, or a switch can go unanswered: Octave asks again as it comes back to
// the front, and until it is sure.
@Composable
internal fun StaysTheProfileInUse(profiles: TvProfiles) {
    val lifecycle = LocalLifecycleOwner.current
    LaunchedEffect(profiles) {
        var justOpened = true
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            if (!justOpened) profiles.recheck()
            justOpened = false
            snapshotFlow { profiles.unsure }.collectLatest { unsure ->
                while (unsure) {
                    delay(UNSURE_MILLIS)
                    profiles.recheck()
                }
            }
        }
    }
}

// Asks as a film starts or closes too: neither waits for the answer.
@Composable
internal fun RecheckAroundPlaying(playing: Any?, profiles: TvProfiles) {
    val last = remember { arrayOf(playing) }
    LaunchedEffect(playing) {
        if (last[0] === playing) return@LaunchedEffect
        last[0] = playing
        profiles.recheck()
    }
}

// What going straight found is kept: the profile that a choice made before accounts had profiles stands for, and that
// the profile chosen has gone, so Octave asks from then on.
@Composable
internal fun KeepsWhatGoingStraightFound(store: KeptSettings, kept: KeptChoices, profiles: TvProfiles) {
    val inUse = profiles.inUse
    LaunchedEffect(kept, inUse?.fingerprint) {
        val shown = inUse ?: return@LaunchedEffect
        val account = fingerprintOf(shown.account)
        if (kept.straightTo != account || kept.straightToProfile != null) return@LaunchedEffect
        store.openStraightTo(account, shown.fingerprint)
    }
    // Only a profile opened without asking goes with its name never known.
    val removed = profiles.problem == OpenProblem.Removed(name = null)
    LaunchedEffect(removed) {
        if (removed) store.askWhosWatching()
    }
}
