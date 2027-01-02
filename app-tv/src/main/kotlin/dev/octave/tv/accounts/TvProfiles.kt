package dev.octave.tv.accounts

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.octave.contract.Profile
import dev.octave.session.Answered
import dev.octave.session.SignIns
import dev.octave.session.SignedInServer
import dev.octave.tv.PlaybackRuntime
import dev.octave.tv.RailProfile
import dev.octave.tv.settings.endsSession
import dev.octave.tv.settings.fingerprintOf
import dev.octave.tv.shownPlainly
import dev.octave.tv.signin.shownAddress
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import dev.octave.design.OctaveTokensTvDark as Tokens

// Lives as long as the app: telling a server that a sign-in is given up goes on after its screen has gone.
private val givingUp = CoroutineScope(SupervisorJob() + Dispatchers.IO)

// How long a choice may take to open, its requests and what they wait for together, before the viewer is told it didn't.
private const val OPENING_MILLIS = 20_000L

// The refusals the contract gives only where nothing was selected; after any other answer, or none, the server may yet.
private val SELECTS_NOTHING =
    setOf("invalid-request", "not-signed-in", "wrong-origin", "version-not-served", "request-timed-out")

private fun selectsNothing(answer: Answered<Unit>) = answer is Answered.Refused && answer.reason in SELECTS_NOTHING

// The profiles of every account on this TV, and the one in use. The server keeps which profile this TV acts as, so a
// profile is in use only once the server has said so. Last-known profiles and account names may be remembered on this
// TV (never backed up, forgotten at sign-out) so Who's watching? opens complete while the server is asked again. Used
// on the main thread only.
internal class TvProfiles(
    private val signIns: SignIns,
    private val calls: ProfileCalls,
    private val remembered: RememberedProfilesStore? = null,
) {
    private var lists by mutableStateOf<Map<SignedInServer, AccountProfiles>>(emptyMap())
    private var names by mutableStateOf<Map<SignedInServer, String>>(emptyMap())

    // Accounts whose server has answered for their profiles during this session.
    private var confirmed = mutableSetOf<SignedInServer>()

    // The accounts whose server has answered for the name, with one or without, or failed to.
    private var nameAnswered by mutableStateOf<Set<SignedInServer>>(emptySet())

    // The accounts whose server has ended the sign-in, gone from here before Session has forgotten them.
    private var ended by mutableStateOf<Set<SignedInServer>>(emptySet())

    // Nothing of the library shows while none is.
    var inUse by mutableStateOf<AccountProfile?>(null)
        private set

    // The profile being opened, until the server has answered.
    var opening by mutableStateOf<AccountProfile?>(null)
        private set

    // A switch the server never answered may have been made all the same: `recheck` finds out.
    var unsure by mutableStateOf(false)
        private set

    var problem by mutableStateOf<OpenProblem?>(null)
        private set

    // The accounts found signed out, until the viewer goes on, and their addresses, each once.
    private var foundSignedOut by mutableStateOf<List<SignedInServer>>(emptyList())
    val signedOutOf: List<String> get() = foundSignedOut.map { shownAddress(it.server) }.distinct()

    // What Octave opens without asking, until it has, or the viewer asks for Who's watching? instead.
    var entering by mutableStateOf<Entering?>(null)
        private set

    var enterFailed by mutableStateOf<AccountProfiles.Failed?>(null)
        private set

    // Counts the selections made. A list asked for before the last of them, or answered during one, says nothing of the
    // profile in use now.
    private var selections = 0
    private var selecting = false

    // Counts the profiles added and renamed: a list asked for before the last of them may lack it.
    private var namings = 0

    private val saving = Mutex()

    // Lists can arrive out of the order they were asked in: how many were asked, and for each account the one shown.
    private var listsAsked = 0
    private val listShown = mutableMapOf<SignedInServer, Int>()

    // The accounts with a choice the server may still make, at any time until it has made a later one.
    private val maySelect = mutableSetOf<SignedInServer>()

    // Stands for the selections made so far, to tell whether one was sent since; null while one is on its way.
    fun selectionMark(): Int? = selections.takeUnless { selecting }

    // Whether the server says now that this TV acts as `chosen`. Nothing shown changes: a refusal is left for what
    // shows it.
    suspend fun isSelected(chosen: AccountProfile): Boolean {
        if (!chosen.profile.current || opening != null || unsure || chosen.account in maySelect) return false
        val answer = calls.profiles(chosen.account) as? Answered.Ok ?: return false
        return answer.value.any { it.id == chosen.profile.id && it.current }
    }

    fun stillHeld(accounts: List<SignedInServer>): List<SignedInServer> = accounts.filterNot { it in ended }

    fun profilesOf(account: SignedInServer): AccountProfiles = lists[account] ?: AccountProfiles.Loading

    fun accountName(account: SignedInServer): String? = names[account]

    fun awaitsName(account: SignedInServer): Boolean = account !in nameAnswered

    // A profile's own name; an empty one shows its account's instead.
    fun nameOf(shown: AccountProfile): String =
        shownPlainly(shown.profile.name).ifEmpty { names[shown.account] ?: shownAddress(shown.account.server) }

    fun railProfile(): RailProfile? = inUse?.let { shown ->
        val named = shownPlainly(shown.profile.name).isNotEmpty()
        RailProfile(nameOf(shown), shown.profile.id.takeIf { named })
    }

    // The profile with this fingerprint, among those read so far.
    fun withFingerprint(fingerprint: String): AccountProfile? = lists.firstNotNullOfOrNull { (account, known) ->
        (known as? AccountProfiles.Ready)?.profiles
            ?.map { AccountProfile(account, it) }
            ?.firstOrNull { it.fingerprint == fingerprint }
    }

    // Loads remembered profiles and account names for currently held sign-ins, dropping any no longer signed in.
    suspend fun loadRemembered() {
        val store = remembered ?: return
        val saved = store.readAll()
        if (saved.isEmpty()) return
        val held = stillHeld(signIns.signedIn.value)
        val heldFingerprints = held.map { fingerprintOf(it) }.toSet()
        if (saved.keys.any { it !in heldFingerprints }) store.keepOnly(heldFingerprints)
        val seededLists = mutableMapOf<SignedInServer, AccountProfiles>()
        val seededNames = mutableMapOf<SignedInServer, String>()
        for (account in held) {
            if (account in lists || account in ended) continue
            val entry = saved[fingerprintOf(account)] ?: continue
            seededLists[account] = AccountProfiles.Ready(
                entry.profiles.map { Profile(current = false, id = it.id, name = it.name) },
            )
            entry.accountName?.let { if (account !in names) seededNames[account] = it }
        }
        if (seededLists.isNotEmpty()) lists = seededLists + lists
        if (seededNames.isNotEmpty()) names = seededNames + names
    }

    // The profile there is nobody to choose against: this TV holds one account, known to have one profile. Not known,
    // with nothing read or remembered, is never one.
    fun onlyProfile(): AccountProfile? {
        val account = stillHeld(signIns.signedIn.value).singleOrNull() ?: return null
        val profile = (lists[account] as? AccountProfiles.Ready)?.profiles?.singleOrNull() ?: return null
        return AccountProfile(account, profile)
    }

    // Puts the only profile remembered in use without waiting for its server, which `refreshAll` then asks. Answers
    // false where there is none.
    fun useOnlyRemembered(): Boolean = onlyProfile()?.let(::use) ?: false

    // Whether an account's server has said, since Octave started, that it has a profile no longer. Both by fingerprint.
    fun hasRemoved(account: String, profile: String): Boolean = lists.any { (signedIn, known) ->
        signedIn in confirmed &&
            fingerprintOf(signedIn) == account &&
            known is AccountProfiles.Ready &&
            known.profiles.none { fingerprintOf(signedIn, it.id) == profile }
    }

    // Every account at once, so one that doesn't answer keeps no other waiting.
    suspend fun refreshAll() = coroutineScope {
        val held = stillHeld(signIns.signedIn.value)
        remembered?.let { store ->
            launch { store.keepOnly(held.map { fingerprintOf(it) }.toSet()) }
        }
        held.forEach { launch { refresh(it) } }
    }

    suspend fun refresh(account: SignedInServer): Unit = coroutineScope {
        val named = launch { readName(account) }
        read(account, named)
    }

    // Reads the name of the account in use, where it isn't known yet.
    suspend fun learnName() {
        val account = inUse?.account ?: return
        if (account !in names) readName(account)
    }

    // Asks again which profile this TV acts as: another device may have removed the one in use. Answers the account's
    // profiles, or null once that one is in use no more.
    suspend fun recheck(): Answered<List<Profile>>? {
        val shown = inUse ?: return null
        val answer = read(shown.account)
        return answer.takeIf { shown.isSameAs(inUse) }
    }

    // Opens the profile, once whatever is playing has sent its last report: the server keeps a report only while this
    // TV acts as the profile it was made under. Answers false where another profile, or none, is still in use. One at a
    // time: a choice made while another opens changes nothing.
    suspend fun open(chosen: AccountProfile): Boolean {
        if (opening != null) return false
        clearNotices()
        entering = null
        // The profile in use is selected again where an earlier choice may still be made over it.
        if (chosen.isSameAs(inUse) && !unsure && chosen.account !in maySelect) return true
        opening = chosen
        try {
            val opened = withTimeoutOrNull(OPENING_MILLIS) {
                lastReportSent()
                select(chosen)
            }
            // Whether the server made the switch all the same, `recheck` finds out.
            if (opened == null) problem = couldnt(chosen, noAnswer = true)
            return opened == true
        } finally {
            opening = null
        }
    }

    fun openWithoutAsking(next: Entering) {
        entering = next
        enterFailed = null
    }

    // The viewer chooses instead.
    fun ask() {
        entering = null
        enterFailed = null
    }

    // Tries once to open what `entering` names. `enterFailed` says why it is still to open.
    suspend fun enter() {
        val asked = entering ?: return
        val profiles = when (val answer = read(asked.account)) {
            is Answered.Ok -> answer.value
            else -> return enterFailedBy(asked, noAnswer = answer == Answered.NoAnswer)
        }
        // The viewer went to choose meanwhile.
        if (entering !== asked) return
        val wanted = pick(asked, profiles)
        if (wanted == null) {
            if (asked.wanted is Wanted.Kept) problem = OpenProblem.Removed(asked.account, name = null)
            return ask()
        }
        if (wanted.profile.current) {
            use(wanted)
            return
        }
        if (select(wanted)) return
        val couldnt = problem as? OpenProblem.Couldnt ?: return ask()
        problem = null
        enterFailedBy(asked, couldnt.noAnswer)
    }

    // The account was signed out: by the server, which the viewer is told of, or, with no notice, by the viewer.
    fun signedOut(account: SignedInServer, notice: Boolean) {
        // A later report of the same ending must not bring back a notice the viewer has dismissed.
        if (notice && account in ended) return
        ended = ended + account
        confirmed.remove(account)
        lists = lists - account
        names = names - account
        nameAnswered = nameAnswered - account
        // No message names a profile of an account that has ended.
        val couldnt = problem as? OpenProblem.Couldnt
        if (couldnt != null && inUse?.account === account) problem = couldnt.copy(still = null)
        if (problem?.account === account) problem = null
        if (inUse?.account === account) inUse = null
        if (entering?.account === account) ask()
        unsure = false
        foundSignedOut = if (notice) foundSignedOut + account else foundSignedOut - account
        // After a save under way, which would bring it back.
        remembered?.let { store -> givingUp.launch { saving.withLock { store.forget(fingerprintOf(account)) } } }
    }

    // The viewer left the profile in use to sign in to an account.
    fun leave() {
        clearNotices()
        inUse = null
    }

    // What the viewer has seen, or goes on from.
    fun clearNotices() {
        problem = null
        foundSignedOut = emptyList()
    }

    // Waited for without holding on to the reporting thread, so the wait can be given up at once.
    private suspend fun lastReportSent() {
        val sent = CompletableDeferred<Unit>()
        PlaybackRuntime.reports.execute { sent.complete(Unit) }
        sent.await()
    }

    private fun enterFailedBy(asked: Entering, noAnswer: Boolean) {
        // A sign-in the server has ended leaves nothing to enter.
        if (entering === asked) enterFailed = AccountProfiles.Failed(noAnswer)
    }

    private fun pick(asked: Entering, profiles: List<Profile>): AccountProfile? {
        val picked = when (val wanted = asked.wanted) {
            is Wanted.Kept -> profiles.firstOrNull { fingerprintOf(asked.account, it.id) == wanted.fingerprint }
            Wanted.Current -> profiles.firstOrNull { it.current } ?: profiles.singleOrNull()
            Wanted.OnlyOne -> profiles.singleOrNull()
        }
        return picked?.let { AccountProfile(asked.account, it) }
    }

    private suspend fun select(chosen: AccountProfile): Boolean {
        val account = chosen.account
        if (inUse?.account === account) unsure = true
        val answer = sendSelection(chosen)
        if (answer is Answered.Ok) return use(chosen)
        if (answer is Answered.Refused && endsSession(answer)) {
            endedByServer(account)
            return false
        }
        return settle(chosen, noAnswer = answer == Answered.NoAnswer)
    }

    private suspend fun sendSelection(chosen: AccountProfile): Answered<Unit> {
        selecting = true
        // Held from before it is sent, so that a choice given up on its way stays held.
        val noneBefore = maySelect.add(chosen.account)
        try {
            val answer = calls.select(chosen.account, chosen.profile.id)
            if (answer is Answered.Ok || (noneBefore && selectsNothing(answer))) maySelect -= chosen.account
            return answer
        } finally {
            selecting = false
            selections++
        }
    }

    // A selection that failed may have been made, or its profile removed: the list says.
    private suspend fun settle(chosen: AccountProfile, noAnswer: Boolean): Boolean {
        val list = read(chosen.account)
        if (chosen.account in ended) return false
        val profiles = (list as? Answered.Ok)?.value
        val now = profiles?.firstOrNull { it.id == chosen.profile.id }
        if (now?.current == true) return use(AccountProfile(chosen.account, now))
        val removed = profiles != null && now == null
        problem = if (removed) OpenProblem.Removed(chosen.account, nameOf(chosen)) else couldnt(chosen, noAnswer)
        return false
    }

    // Null once the account has ended: that is told of instead.
    private fun couldnt(chosen: AccountProfile, noAnswer: Boolean): OpenProblem? {
        if (chosen.account in ended) return null
        return OpenProblem.Couldnt(chosen.account, nameOf(chosen), inUse?.let(::nameOf), noAnswer)
    }

    private fun use(chosen: AccountProfile): Boolean {
        signIns.choose(chosen.account)
        // Signed out meanwhile.
        if (signIns.active.value !== chosen.account) return false
        inUse = chosen
        unsure = false
        clearNotices()
        ask()
        return true
    }

    // The client's time limits end a request the server never answers, so the name is not awaited for good.
    private suspend fun readName(account: SignedInServer) {
        val answer = calls.me(account)
        nameAnswered = nameAnswered + account
        val me = answer as? Answered.Ok ?: return
        val name = shownPlainly(me.value.accountName.orEmpty())
        if (account in ended) return
        names = if (name.isEmpty()) names - account else names + (account to name)
        if (account in confirmed) persist(account)
    }

    // The account's profiles, never an empty list: every account has one, so none is a wrong answer.
    suspend fun read(account: SignedInServer, named: Job? = null): Answered<List<Profile>> {
        val asked = selections
        val namedBefore = namings
        val list = ++listsAsked
        val answer = calls.profiles(account)
        val profiles = (answer as? Answered.Ok)?.value.orEmpty().distinctBy { it.id }
        // Waited for as long as a quick answer has, so that the account's label doesn't change as its discs show. With
        // no discs to show, or the sign-in ended, nothing waits.
        val awaited = profiles.isNotEmpty() && account !in names && account !in ended
        if (awaited) withTimeoutOrNull(Tokens.sysMotionDurationPatience.toLong()) { named?.join() }
        if (account in ended) return Answered.Failed
        if (answer is Answered.Ok && namedBefore != namings) return read(account, named)
        if (answer is Answered.Refused && endsSession(answer)) {
            endedByServer(account)
            return answer
        }
        if (profiles.isEmpty()) {
            // Profiles read before stay: choosing one says whether the server is back.
            val known = lists[account] is AccountProfiles.Ready
            if (!known) lists = lists + (account to AccountProfiles.Failed(answer == Answered.NoAnswer))
            return if (answer is Answered.Ok) Answered.Failed else answer
        }
        // One asked before the list shown is out of date: the caller gets the one shown.
        val newer = lists[account].takeIf { list < (listShown[account] ?: 0) } as? AccountProfiles.Ready
        if (newer != null) return Answered.Ok(newer.profiles)
        listShown[account] = list
        confirmed.add(account)
        val existing = (lists[account] as? AccountProfiles.Ready)?.profiles
        if (existing != profiles) lists = lists + (account to AccountProfiles.Ready(profiles))
        // Before the save, during which a profile may be renamed.
        if (asked == selections && !selecting) check(account, profiles)
        persist(account)
        return Answered.Ok(profiles)
    }

    // One save at a time, each of what is known once its turn comes, so the last one saved is never an older list. Its
    // turn ends off the caller's thread, which may be busy: the next save doesn't wait for that.
    private suspend fun persist(account: SignedInServer) {
        val store = remembered ?: return
        withContext(Dispatchers.IO) {
            saving.withLock {
                if (account in ended) return@withContext
                val profiles = (lists[account] as? AccountProfiles.Ready)?.profiles ?: return@withContext
                val saved = RememberedAccount(
                    accountName = names[account],
                    profiles = profiles.map { RememberedProfile(it.id, shownPlainly(it.name)) },
                )
                store.save(fingerprintOf(account), saved)
            }
        }
    }

    // Adds or renames one of the account's profiles through `send`, and shows what the server kept everywhere at once.
    suspend fun name(
        account: SignedInServer,
        send: suspend ProfileCalls.() -> Answered<Profile>,
    ): Answered<Profile> {
        val answer = calls.send()
        if (answer is Answered.Refused && endsSession(answer)) endedByServer(account)
        if (answer is Answered.Ok) keep(account, answer.value)
        return answer
    }

    private suspend fun keep(account: SignedInServer, named: Profile) {
        if (account in ended) return
        namings++
        val shown = inUse
        if (shown != null && shown.isSameAs(AccountProfile(account, named))) {
            inUse = shown.copy(profile = shown.profile.copy(name = named.name))
        }
        val known = (lists[account] as? AccountProfiles.Ready)?.profiles ?: return
        val isNew = known.none { it.id == named.id }
        val renamed = known.map { if (it.id == named.id) it.copy(name = named.name) else it }
        val profiles = if (isNew) known + named else renamed
        lists = lists + (account to AccountProfiles.Ready(profiles))
        persist(account)
    }

    // The profile in use goes once the server no longer has it, or says this TV acts as another.
    private fun check(account: SignedInServer, profiles: List<Profile>) {
        val shown = inUse?.takeIf { it.account === account } ?: return
        unsure = false
        val now = profiles.firstOrNull { it.id == shown.profile.id }
        if (now == null) {
            problem = OpenProblem.Removed(account, nameOf(shown))
            inUse = null
            return
        }
        val another = !now.current && profiles.any { it.current }
        inUse = if (another) null else shown.copy(profile = now)
        // It says who is still watching, which is true no more.
        if (another && problem is OpenProblem.Couldnt) problem = null
    }

    // The server refuses this sign-in: it is given up here at once, and the server is told without waiting for it.
    private fun endedByServer(account: SignedInServer) {
        if (account in ended) return
        signedOut(account, notice = true)
        givingUp.launch { account.signOut() }
    }
}
