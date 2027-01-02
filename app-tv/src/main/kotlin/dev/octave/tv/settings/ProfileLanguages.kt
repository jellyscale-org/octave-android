package dev.octave.tv.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.octave.contract.LanguagePreferences
import dev.octave.contract.Profile
import dev.octave.session.Answered
import dev.octave.session.SignedInServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class LanguagesAnswer { Loaded, LoadedAgain, NotLoaded, NotSaved, SignInEnded }

// The profile one sign-in is, and the languages it keeps. Another sign-in gets one of its own, so what this one still
// has on its way can neither show nor be sent for another profile; `onAnswer` says which one it is from. `recheck` asks
// the server for the sign-in's profiles, and answers null once the one these languages belong to is in use no more:
// Octave then leaves Settings, and nothing more is shown or saved.
internal class ProfileLanguages(
    val signedIn: SignedInServer,
    private val scope: CoroutineScope,
    private val recheck: suspend () -> Answered<List<Profile>>?,
    private val onAnswer: (ProfileLanguages, LanguagesAnswer) -> Unit,
) {
    var profile by mutableStateOf<Profile?>(null)
        private set

    // The languages as chosen, which the server may still have to keep; none until they are loaded.
    var shown by mutableStateOf<LanguagePreferences?>(null)
        private set

    // They didn't load; so it stays while they are asked for again.
    var failed by mutableStateOf(false)
        private set

    // The rows whose last choice wasn't saved, until the next choice.
    var unsaved by mutableStateOf<Set<LanguageRow>>(emptySet())
        private set

    // A choice made goes on being saved after its page has gone, as another profile opens.
    private val saves = CoroutineScope(scope.coroutineContext + SupervisorJob())

    private var kept: LanguagePreferences? = null
    private var reads = emptyList<Job>()
    private var readsAsked = 0
    private var readsAnswered = 0
    private var asking: Deferred<Answered<List<Profile>>?>? = null
    private var saving = false
    private var choices = 0

    // Asks afresh each time: one still on its way was sent before whatever brought the viewer here. It is still shown if
    // it arrives first, and never over a newer one.
    fun load() {
        val read = ++readsAsked
        // A choice waits for this answer too, to be saved only for the profile still in use.
        val profiles = saves.async { recheck() }
        asking = profiles
        val choicesBefore = choices
        val wasSaving = saving
        reads = reads.filter { it.isActive } + scope.launch {
            // A Play waits for this same call with its thread held: it must not need the screen's thread to finish.
            val languages = withContext(Dispatchers.IO) { signedIn.languagePreferences() }
            val whose = profiles.await()
            if (read < readsAnswered) return@launch
            readsAnswered = read
            // An answer asked for before a choice was kept would bring the old value back.
            loaded(whose, languages) { !wasSaving && choices == choicesBefore }
        }
    }

    fun forgetUnsaved() {
        unsaved = emptySet()
    }

    // Whose these languages are, asked again: what is chosen from now on is saved only after the answer.
    fun askWhoseAgain() {
        asking = saves.async { recheck() }
    }

    // A save on its way goes on: the choice was made.
    fun stopLoading() {
        reads.forEach(Job::cancel)
    }

    private fun loaded(
        profiles: Answered<List<Profile>>?,
        languages: Answered<LanguagePreferences>,
        stillCurrent: () -> Boolean,
    ) {
        if (profiles == null) return
        if (endsSignIn(profiles) || endsSignIn(languages)) return onAnswer(this, LanguagesAnswer.SignInEnded)
        if (profiles is Answered.Ok) profile = profiles.value.firstOrNull { it.current }
        if (profiles !is Answered.Ok || languages !is Answered.Ok) {
            // What already shows stays where reading it again quietly fails.
            if (shown != null) return
            failed = true
            return onAnswer(this, LanguagesAnswer.NotLoaded)
        }
        val answer = if (failed) LanguagesAnswer.LoadedAgain else LanguagesAnswer.Loaded
        failed = false
        if (stillCurrent()) {
            kept = languages.value
            shown = languages.value
        }
        onAnswer(this, answer)
    }

    // Shows at once; the server keeps the whole set, one request at a time.
    fun choose(row: LanguageRow, value: String?, interfaceLanguage: String) {
        val chosen = shown?.with(row, value, interfaceLanguage) ?: return
        unsaved = emptySet()
        choices++
        shown = chosen
        if (saving) return
        saving = true
        saves.launch {
            signedIn.asTheCurrentProfile { save(interfaceLanguage) }
            saving = false
        }
    }

    // shortcut: with no answer the choice is saved all the same, until a save can name the profile it is for.
    private suspend fun isStillInUse(): Boolean {
        val asked = asking ?: return true
        return asked.await() != null
    }

    // Until what shows is what is kept, as another choice can be made meanwhile. Where the last one isn't kept, the rows
    // go back to what is.
    private suspend fun save(interfaceLanguage: String) {
        while (shown != kept) {
            if (!isStillInUse()) return
            val sent = shown ?: return
            val answer = signedIn.keepLanguagePreferences(sent)
            if (answer is Answered.Ok) {
                kept = answer.value
                if (shown == sent) shown = answer.value
                continue
            }
            if (endsSignIn(answer)) return onAnswer(this, LanguagesAnswer.SignInEnded)
            if (shown != sent) continue
            unsaved = LanguageRow.entries
                .filter { sent.valueOf(it, interfaceLanguage) != kept?.valueOf(it, interfaceLanguage) }
                .toSet()
            shown = kept
            return onAnswer(this, LanguagesAnswer.NotSaved)
        }
    }

    private fun endsSignIn(answer: Answered<*>): Boolean = answer is Answered.Refused && endsSession(answer)
}
