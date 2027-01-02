package dev.octave.tv.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import dev.octave.session.SignedInServer
import dev.octave.tv.AccountChoices
import dev.octave.tv.accounts.TvProfiles
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// The jellyscale release the server says it runs.
internal sealed interface ServerRelease {
    data object Asking : ServerRelease

    data class Known(val release: String) : ServerRelease

    data object Unknown : ServerRelease
}

// The one Android keeps for a profile while it rebuilds the activity; none where a test composes the screens alone.
internal val LocalSettingsReadsProvider = staticCompositionLocalOf<((String) -> SettingsReads)?> { null }

// What Settings shows from the server, read before it opens and kept while it is closed. All of it belongs to one
// sign-in: another one drops it at once. An open page hears what arrives; with none, what arrives is only kept.
internal class SettingsReads(private val scope: CoroutineScope) {
    var onSignInEnded: () -> Unit = {}
    var onLanguagesAnswer: ((ProfileLanguages, LanguagesAnswer) -> Unit)? = null

    val devices = DevicesState(scope) { onSignInEnded() }

    var languages by mutableStateOf<ProfileLanguages?>(null)
        private set

    private var releaseRead by mutableStateOf<Pair<SignedInServer, ServerRelease>?>(null)
    private var releaseJob: Job? = null

    fun releaseOf(signedIn: SignedInServer?): ServerRelease =
        releaseRead?.takeIf { it.first === signedIn }?.second ?: ServerRelease.Asking

    // Reads everything for the sign-in in use, quietly where it was read before.
    fun read(active: SignedInServer?, account: AccountChoices) {
        bind(active, account.profiles)
        if (active == null) return
        devices.read()
        languages?.load()
        if (releaseJob?.isActive == true) return
        releaseJob = scope.launch {
            val release = account.account.serverRelease()
            when {
                release != null -> releaseRead = active to ServerRelease.Known(release)
                releaseOf(active) == ServerRelease.Asking -> releaseRead = active to ServerRelease.Unknown
            }
        }
    }

    private fun bind(active: SignedInServer?, profiles: TvProfiles) {
        devices.bind(active)
        if (languages?.signedIn === active) return
        languages?.stopLoading()
        releaseJob?.cancel()
        releaseJob = null
        releaseRead = null
        languages = active?.let { ProfileLanguages(it, scope, profiles::recheck, ::languagesAnswered) }
    }

    private fun languagesAnswered(from: ProfileLanguages, answer: LanguagesAnswer) {
        if (from !== languages) return
        if (answer != LanguagesAnswer.SignInEnded) {
            onLanguagesAnswer?.invoke(from, answer)
            return
        }
        scope.launch {
            withContext(Dispatchers.IO) { from.signedIn.signOut() }
            onSignInEnded()
        }
    }

    fun dispose() {
        devices.dispose()
        languages?.stopLoading()
        // A save still on its way goes on, but its answer is no longer anyone's to act on.
        languages = null
        releaseJob?.cancel()
    }
}
