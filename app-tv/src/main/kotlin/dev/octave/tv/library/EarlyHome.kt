package dev.octave.tv.library

import android.content.res.AssetManager
import android.os.SystemClock
import android.view.ViewConfiguration
import dev.octave.contract.Action
import dev.octave.session.SignedInServer
import dev.octave.tv.accounts.AccountProfile
import dev.octave.tv.accounts.TvProfiles
import dev.octave.tv.pictures.PICTURE_TIER_LARGE
import dev.octave.tv.pictures.PICTURE_TIER_MEDIUM
import dev.octave.tv.pictures.PICTURE_TIER_SMALL
import dev.octave.tv.pictures.PictureSource
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleRow
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

// How long what was loaded early is kept: after that, Home asks for it itself.
private const val KEPT_MILLIS = 60_000L

// Added to the wait before a held key repeats, so that holding a direction across a row of profiles starts nothing.
private const val PAST_REPEAT_MILLIS = 100L

// How many cards of each of Home's rows its first screen shows beside the lead, the last one cut off.
private const val CONTINUING_SHOWN = 5
private const val RECENT_SHOWN = 8

// How many pictures download in parallel after the lead's first picture has arrived.
private const val PREFETCH_AT_ONCE = 4

// Home loaded for the profile that keeps focus on Who's watching?, so that choosing it finds Home there, or sooner. One
// account's at a time, each asked with its own sign-in: nothing is selected, the sign-in in use stays, and nothing of
// it shows until the profile is chosen. Once dropped, a load asks for nothing new, and what is on its way is let
// finish, for whoever wants it next. Used on the main thread only.
internal class EarlyHome(
    private val library: Library,
    private val profiles: TvProfiles,
    private val scope: CoroutineScope,
    private val assets: AssetManager,
) {
    private var held: Early? = null
    private var job: Job? = null

    // Focus has come to `profile`'s disc, or to something that is no profile.
    fun rest(profile: AccountProfile?) {
        job?.cancel()
        if (profile == null) return
        job = scope.launch {
            delay(ViewConfiguration.getKeyRepeatTimeout() + PAST_REPEAT_MILLIS)
            val early = earlyFor(profile.account) ?: return@launch
            load(early, profile)
        }
    }

    // Who's watching? has gone without a choice.
    fun leave() {
        job?.cancel()
        held = null
    }

    // The library for `chosen`'s Home: what was loaded for it answers its first asks, and an ask still on its way is
    // joined.
    fun take(chosen: AccountProfile): Library {
        val early = held
        leave()
        if (early == null || early.account !== chosen.account || !early.isKept()) return library
        val continuing = early.continuing?.takeIf { it.profile.isSameAs(chosen) && it.isStillItsOwn(profiles) }
        return LoadedEarly(library, early.home, continuing?.answer, early.titles)
    }

    private fun earlyFor(account: SignedInServer): Early? {
        held?.takeIf { it.account === account && it.isKept() }?.let { return it }
        return Early(account, library.ofAccount(account) ?: return null).also { held = it }
    }

    private suspend fun load(early: Early, profile: AccountProfile) = coroutineScope {
        val rows = async(Dispatchers.IO) { early.home.value }
        val continuing = continueWatching(early, profile)
        val recent = rows.await().readyValue()?.firstOrNull()?.cards.orEmpty()
        // Without the profile's Continue watching, which title leads its Home isn't known.
        val lead = continuing?.let { lead(early, it, recent) }
        fetchPictures(early.library.pictures(assets), lead, continuing.orEmpty(), recent)
    }

    // Jellyscale answers Continue watching for whichever profile this TV acts as as it is asked. So it is asked only
    // for the one the server says that is, and kept only where no choice was sent meanwhile; null otherwise.
    private suspend fun continueWatching(early: Early, profile: AccountProfile): List<SampleCard>? {
        val asked = early.continuing?.takeIf { it.profile.isSameAs(profile) && it.clean != false }
            ?: askContinuing(early, profile)
            ?: return null
        val answer = withContext(Dispatchers.IO) { asked.answer.value }
        asked.clean = asked.isStillItsOwn(profiles)
        return answer.readyValue().takeIf { asked.clean == true }
    }

    private suspend fun askContinuing(early: Early, profile: AccountProfile): EarlyContinuing? {
        val mark = profiles.selectionMark() ?: return null
        if (!profiles.isSelected(profile)) return null
        val answer = lazy { early.library.continueWatching() }
        return EarlyContinuing(profile, mark, answer).also { early.continuing = it }
    }

    // The lead Home would choose: the newest title to carry on with, else one of the recently added, by their pages.
    private suspend fun lead(early: Early, continuing: List<SampleCard>, recent: List<SampleCard>): SampleCard? =
        continuing.firstOrNull() ?: withContext(Dispatchers.IO) {
            chooseLead(recent) { id ->
                ensureActive()
                early.titles.getOrPut(id) { lazy { early.library.title(id) } }.value
            }
        }

    // The pictures Home's first screen draws, at the exact width tiers Home will ask for, into the account's own
    // folder so choosing the profile hits the disk cache without downloading them again.
    // The first picture runs alone so opening Home cancels before extra fetches start.
    private suspend fun fetchPictures(
        source: PictureSource,
        lead: SampleCard?,
        continuing: List<SampleCard>,
        recent: List<SampleCard>,
    ) {
        val requests = earlyHomePictureRequests(lead, continuing, recent)
        if (requests.isEmpty()) return
        val first = requests.first()
        val rest = requests.drop(1)
        withContext(Dispatchers.IO) {
            ensureActive()
            withContext(NonCancellable) { source.fetch(first.first, first.second) }
            ensureActive()
            if (rest.isEmpty()) return@withContext
            val places = Semaphore(PREFETCH_AT_ONCE)
            coroutineScope {
                rest.forEach { (name, tier) ->
                    launch {
                        places.withPermit {
                            ensureActive()
                            withContext(NonCancellable) { source.fetch(name, tier) }
                        }
                    }
                }
            }
        }
    }
}

// Exact `(name, widthTier)` pairs that Home's first screen asks for, so early downloads populate the same disk-cache
// keys Home subsequently reads.
internal fun earlyHomePictureRequests(
    lead: SampleCard?,
    continuing: List<SampleCard>,
    recent: List<SampleCard>,
): List<Pair<String, Int>> {
    val stage = lead?.art?.let { art ->
        art.wide?.let { it to PICTURE_TIER_LARGE } ?: art.poster?.let { it to PICTURE_TIER_SMALL }
    }
    val color = lead?.art?.poster?.let { it to PICTURE_TIER_SMALL }
    val wide = continuing.take(CONTINUING_SHOWN).mapNotNull { it.art.wide?.let { name -> name to PICTURE_TIER_MEDIUM } }
    val posters = recent.take(RECENT_SHOWN).mapNotNull { it.art.poster?.let { name -> name to PICTURE_TIER_SMALL } }
    return (listOfNotNull(stage, color) + wide + posters).distinct()
}

// What was asked for one account before a profile there is chosen. Each ask is made once, by whoever needs it first.
private class Early(val account: SignedInServer, val library: Library) {
    val home = lazy { library.home() }
    val titles = ConcurrentHashMap<String, Lazy<Loaded<TitleData>>>()
    var continuing: EarlyContinuing? = null

    // Time the TV spends asleep counts too.
    private val since = SystemClock.elapsedRealtime()

    fun isKept(): Boolean = SystemClock.elapsedRealtime() - since < KEPT_MILLIS
}

// One profile's Continue watching. `clean` says, once it has answered, whether it did with no choice sent meanwhile.
private class EarlyContinuing(
    val profile: AccountProfile,
    val mark: Int,
    val answer: Lazy<Loaded<List<SampleCard>>>,
) {
    var clean: Boolean? = null

    fun isStillItsOwn(profiles: TvProfiles): Boolean = clean ?: (profiles.selectionMark() == mark)
}

// `library`, with Home's first asks answered by what was loaded early, each once: asked again, for Try again or after a
// play, it asks the server.
private class LoadedEarly(
    private val library: Library,
    home: Lazy<Loaded<List<SampleRow>>>,
    continuing: Lazy<Loaded<List<SampleCard>>>?,
    private val titles: ConcurrentHashMap<String, Lazy<Loaded<TitleData>>>,
) : Library by library {
    private val home = AtomicReference(home)
    private val continuing = AtomicReference(continuing)

    override fun home() = earlyOr(home.getAndSet(null)) { library.home() }

    override fun continueWatching() = earlyOr(continuing.getAndSet(null)) { library.continueWatching() }

    override fun title(id: String) = earlyOr(titles.remove(id)) { library.title(id) }
}

// What was loaded early, waited for where it is still on its way, else Home's own ask: also where the early one failed,
// which leaves an ended sign-in for Home's ask to give up.
private inline fun <T> earlyOr(early: Lazy<Loaded<T>>?, ask: () -> Loaded<T>): Loaded<T> =
    early?.value?.takeUnless { it is Loaded.Problem } ?: ask()
