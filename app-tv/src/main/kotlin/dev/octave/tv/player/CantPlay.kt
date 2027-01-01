package dev.octave.tv.player

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import dev.octave.contract.Action
import dev.octave.playback.PictureLimit
import dev.octave.player.LoadTrouble
import dev.octave.tv.grid.Icon
import dev.octave.tv.library.Loaded
import dev.octave.tv.library.TITLE_NOT_FOUND
import dev.octave.tv.reasonBody
import dev.octave.tv.reasonHeading
import dev.octave.tv.settings.limitSize
import dev.octave.tv.sharedWords
import dev.octave.tv.signin.ALERT_SIZE
import dev.octave.tv.signin.BUTTONS_APART
import dev.octave.tv.signin.BUTTON_MIN_WIDTH
import dev.octave.tv.signin.ButtonLook
import dev.octave.tv.signin.COLUMN_LEFT
import dev.octave.tv.signin.SignInButton
import dev.octave.tv.title.VersionChoice
import dev.octave.tv.title.factPair
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

// The boards' measures: the words' column, the line under the heading, and the gaps around them.
private val WIDTH = 1_100.tvDp
private val BODY_WIDTH = 1_000.tvDp
private val UNDER_ICON = 32.tvDp
private val LINE_GAP = Tokens.sysSpaceS.tvDp
private val ABOVE_BUTTONS = 56.tvDp

// Why a film can't play.
internal sealed interface Unplayable {
    // This device couldn't play it, or the server answered as something else, or not at all.
    data object OnThisDevice : Unplayable

    // The server refused, with its reason and what the viewer may do. `address` is the server's, for a refusal that
    // names it. `midFilm` is true when a playback had already started; `placeMs` is where it stopped, when known.
    data class Refused(
        val problem: Loaded.Problem,
        val address: String? = null,
        val midFilm: Boolean = false,
        val placeMs: Long? = null,
    ) : Unplayable

    // The server's machines can't convert the film fast enough: the title's page may offer another version this play
    // hasn't tried, named by `otherVersionId`; `triedVersionIds` travel to that page and its next Play.
    data class TooSlow(
        val address: String?,
        val triedVersionIds: List<String>,
        val otherVersionId: String?,
        val currentVersionId: String?,
    ) : Unplayable {
        fun versionChoice() = VersionChoice(triedVersionIds, otherVersionId, currentVersionId)
    }

    // The picture asked for can't be made for this TV: offers another untried version by the same rules as TooSlow.
    data class RenditionUnavailable(
        val triedVersionIds: List<String>,
        val otherVersionId: String?,
        val currentVersionId: String?,
    ) : Unplayable {
        fun versionChoice() = VersionChoice(triedVersionIds, otherVersionId, currentVersionId)
    }

    // A wait passed its bound and the film stopped where it was: it never `started`, or it kept stopping, for what
    // Octave saw, and no more. `address` is the server's, for a lost connection.
    data class Stopped(val started: Boolean, val cause: StopCause, val address: String? = null) : Unplayable

    // The conversion fell behind the film and the playback ended: the viewer plays again from `placeMs`, where it
    // stopped. `address` is the server's, where known.
    data class ConversionStopped(val address: String?, val placeMs: Long) : Unplayable

    // The film can't play within this TV's picture limit: the viewer may play it without, this once.
    // `largerPicked`: the version they chose is larger than it. `filmWidth`: the film's picture, where known.
    data class OverLimit(val limit: PictureLimit, val largerPicked: Boolean, val filmWidth: Int?) : Unplayable
}

// What Octave saw stop the film. Only what an answer, or its absence, says outright: a cause it can't see is Unknown.
internal enum class StopCause { NotReady, LostConnection, NotArriving, Unknown }

// A wait that gave up, as the message says it. A lost connection is named only where the server's address is known;
// when the server still answered for the playback, the film simply isn't arriving fast enough.
internal fun stoppedBy(gaveUp: GaveUp, address: String?, serverAnswered: Boolean = false): Unplayable.Stopped {
    val cause = when (gaveUp.trouble) {
        LoadTrouble.NOT_READY -> StopCause.NotReady
        LoadTrouble.NO_ANSWER -> when {
            serverAnswered -> StopCause.NotArriving
            address == null -> StopCause.Unknown
            else -> StopCause.LostConnection
        }
        null -> StopCause.Unknown
    }
    return Unplayable.Stopped(gaveUp.started, cause, address)
}

// When the film can't play: on black, the alert icon, the reason's words and the buttons, set from the safe area's
// left as the boards draw them, read out as an alert, with the action focused. An episode's show and place sit on a
// line above the heading, and for a lost connection a film's title does. The player's own failure, and a server
// answering as something else or not at all, get the player's words with Try again, and Back to details beside it. A
// refusal gets the server's words and the button its action names: Try again for retry, play-again and any action
// Octave doesn't know, again with Back to details; Back for choose-another and a title gone; OK for the rest, which
// return to the page. The account at its screen limit instead names the title, with Try again and Back to it beside
// it. A film that stopped waiting says why as far as Octave knows, with Try again, which carries on
// from the same place, and Back to the title beside it: the show's, for an episode. A film over the picture limit offers
// Play without the limit, and Back to the title.
@Composable
internal fun CantPlay(
    why: Unplayable,
    request: PlayRequest,
    onTryAgain: () -> Unit,
    onBack: () -> Unit,
    onChooseAnotherVersion: (VersionChoice) -> Unit = {},
) {
    val first = remember { FocusRequester() }
    val back = remember { FocusRequester() }
    LaunchedEffect(Unit) { first.requestFocus() }
    val title = headingTitle(request)
    val words = wordsFor(why, request.kind, title)
    val backTo = request.showName ?: request.title
    Column(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .padding(start = COLUMN_LEFT),
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(SharedR.drawable.ic_alert, ALERT_SIZE, OctaveColors.textPrimary)
        Column(
            Modifier
                .padding(top = UNDER_ICON)
                .widthIn(max = WIDTH)
                .semantics { liveRegion = LiveRegionMode.Assertive },
        ) {
            nameLine(why, request, backTo)?.let {
                OctaveText(it, OctaveType.note, Modifier.padding(bottom = LINE_GAP), color = OctaveColors.textSecondary)
            }
            OctaveText(
                words.heading,
                OctaveType.heading.copy(fontWeight = FontWeight.SemiBold),
                Modifier.semantics { heading() },
                color = OctaveColors.textDisplay,
            )
            words.body?.let {
                OctaveText(
                    it,
                    OctaveType.body,
                    Modifier.padding(top = LINE_GAP).widthIn(max = BODY_WIDTH),
                    color = OctaveColors.textSecondary,
                )
            }
        }
        Row(Modifier.padding(top = ABOVE_BUTTONS), horizontalArrangement = Arrangement.spacedBy(BUTTONS_APART)) {
            if (why is Unplayable.ConversionStopped) {
                val place = clockOf(why.placeMs)
                CantPlayButton(sharedWords(SharedR.string.action_play_from, "place" to place), first, ButtonLook.Primary, onTryAgain)
                CantPlayButton(backWords(why, backTo), back, ButtonLook.Secondary, onBack)
                return@Row
            }
            if (why is Unplayable.OverLimit) {
                val without = sharedWords(SharedR.string.action_play_without_limit)
                CantPlayButton(without, first, ButtonLook.Primary, onTryAgain)
                CantPlayButton(backWords(why, backTo), back, ButtonLook.Secondary, onBack)
                return@Row
            }
            if (why is Unplayable.TooSlow) {
                VersionChoiceButtons(why.otherVersionId != null, backTo, first, back, { onChooseAnotherVersion(why.versionChoice()) }, onBack)
                return@Row
            }
            if (why is Unplayable.RenditionUnavailable) {
                VersionChoiceButtons(why.otherVersionId != null, backTo, first, back, { onChooseAnotherVersion(why.versionChoice()) }, onBack)
                return@Row
            }
            if (why is Unplayable.Refused) {
                when (refusalButtonsFor(why)) {
                    RefusalButtons.RetryThenBack -> {
                        CantPlayButton(sharedWords(SharedR.string.action_try_again), first, ButtonLook.Primary, onTryAgain)
                        CantPlayButton(sharedWords(SharedR.string.action_back_to_title, "title" to backTo), back, ButtonLook.Secondary, onBack)
                    }
                    RefusalButtons.RetryThenBackFocused -> {
                        CantPlayButton(sharedWords(SharedR.string.action_try_again), back, ButtonLook.Secondary, onTryAgain)
                        CantPlayButton(sharedWords(SharedR.string.action_back_to_title, "title" to backTo), first, ButtonLook.Primary, onBack)
                    }
                    RefusalButtons.PlayFromThenBack -> {
                        val place = clockOf(why.placeMs ?: 0L)
                        CantPlayButton(sharedWords(SharedR.string.action_play_from, "place" to place), first, ButtonLook.Primary, onTryAgain)
                        CantPlayButton(sharedWords(SharedR.string.action_back_to_title, "title" to backTo), back, ButtonLook.Secondary, onBack)
                    }
                    RefusalButtons.BackOnly -> {
                        CantPlayButton(sharedWords(SharedR.string.action_back_to_title, "title" to backTo), first, ButtonLook.Primary, onBack)
                    }
                    RefusalButtons.Legacy -> {
                        val button = buttonFor(why)
                        if (button != SharedR.string.action_try_again) {
                            CantPlayButton(sharedWords(button), first, ButtonLook.Primary, onBack)
                        } else {
                            CantPlayButton(sharedWords(button), first, ButtonLook.Primary, onTryAgain)
                            CantPlayButton(sharedWords(SharedR.string.action_back_to_details), back, ButtonLook.Secondary, onBack)
                        }
                    }
                }
                return@Row
            }
            val button = buttonFor(why)
            if (button != SharedR.string.action_try_again) {
                CantPlayButton(sharedWords(button), first, ButtonLook.Primary, onBack)
                return@Row
            }
            CantPlayButton(sharedWords(button), first, ButtonLook.Primary, onTryAgain)
            CantPlayButton(backWords(why, backTo), back, ButtonLook.Secondary, onBack)
        }
    }
}

@Composable
private fun VersionChoiceButtons(
    hasOther: Boolean,
    backTo: String,
    first: FocusRequester,
    back: FocusRequester,
    onChooseAnother: () -> Unit,
    onBack: () -> Unit,
) {
    if (hasOther) {
        CantPlayButton(sharedWords(SharedR.string.action_choose_another_version), first, ButtonLook.Primary, onChooseAnother)
        CantPlayButton(sharedWords(SharedR.string.action_back_to_title, "title" to backTo), back, ButtonLook.Secondary, onBack)
    } else {
        CantPlayButton(sharedWords(SharedR.string.action_back_to_title, "title" to backTo), first, ButtonLook.Primary, onBack)
    }
}

@Composable
private fun CantPlayButton(label: String, requester: FocusRequester, look: ButtonLook, onClick: () -> Unit) {
    SignInButton(label, requester, look, Modifier.widthIn(min = BUTTON_MIN_WIDTH), roomForLift = false, onClick = onClick)
}

// What the heading calls the title: an episode by its own name, or "Episode 4" where it has none, as the player is
// then given its show's name in its place.
@Composable
private fun headingTitle(request: PlayRequest): String {
    val ownName = request.showName != null && request.title != request.showName
    val number = request.episodeNumber
    if (request.kind != KIND_EPISODE || ownName || number == null) return request.title
    return sharedWords(SharedR.string.format_episode_untitled, "episode" to number.toString())
}

// An episode's show and its place in it, "Saltmarsh Radio · Season 2, episode 4", the show alone where the place isn't
// known or is among the specials; a film's title only above a lost connection, whose heading doesn't name it.
@Composable
private fun nameLine(why: Unplayable, request: PlayRequest, show: String): String? {
    if (request.kind != KIND_EPISODE) {
        val lost = (why as? Unplayable.Stopped)?.cause == StopCause.LostConnection
        return request.title.takeIf { lost }
    }
    val season = request.seasonNumber?.takeIf { it > 0 } ?: return show
    val episode = request.episodeNumber ?: return show
    val place = sharedWords(
        SharedR.string.format_season_episode,
        "season" to season.toString(),
        "episode" to episode.toString(),
    )
    return factPair(show, place)
}

@Composable
private fun wordsFor(why: Unplayable, kind: String, title: String): CantPlayWords = when (why) {
    Unplayable.OnThisDevice -> CantPlayWords(
        sharedWords(SharedR.string.reason_octave_player_failed_title, "kind" to kind),
        sharedWords(SharedR.string.reason_octave_player_failed_body),
    )
    is Unplayable.Refused -> refusedWordsFor(why, kind, title)
    is Unplayable.TooSlow -> tooSlowWords(why, title)
    is Unplayable.RenditionUnavailable -> CantPlayWords(
        sharedWords(SharedR.string.player_refusal_cant_play_title, "title" to title),
        sharedWords(
            SharedR.string.player_refusal_rendition_unavailable_body,
            "another" to if (why.otherVersionId != null) "yes" else "other",
        ),
    )
    is Unplayable.Stopped -> stoppedWords(why, title)
    is Unplayable.ConversionStopped -> conversionStoppedWords(why, title)
    is Unplayable.OverLimit -> overLimitWords(why, title)
}

// The limit can't be met: the heading names the title, and the line the cause Octave knows.
@Composable
private fun overLimitWords(why: Unplayable.OverLimit, title: String): CantPlayWords {
    val heading = sharedWords(SharedR.string.player_over_limit_title, "title" to title)
    if (why.largerPicked) return CantPlayWords(heading, sharedWords(SharedR.string.player_over_limit_picked))
    val body = sharedWords(SharedR.string.player_over_limit_body, "size" to limitSize(why.limit))
    val words = ResourceHowWords(LocalContext.current, LocalConfiguration.current.locales[0])
    val filmSize = sizeName(why.filmWidth, words) ?: return CantPlayWords(heading, body)
    val without = sharedWords(SharedR.string.player_over_limit_without, "size" to filmSize)
    return CantPlayWords(heading, "$body $without")
}

// The conversion fell behind the film: the heading names the title, and the line names the server by its address, or
// as "This address" where its address isn't known.
@Composable
private fun conversionStoppedWords(why: Unplayable.ConversionStopped, title: String): CantPlayWords =
    addressWords(
        SharedR.string.player_conversion_stopped_title,
        SharedR.string.player_conversion_stopped_body,
        title,
        why.address,
    )

// The server's machines are too slow to convert it: the heading names the title, never the device, and the line
// names the server by its address, or as "The server" where its address isn't known.
@Composable
private fun tooSlowWords(why: Unplayable.TooSlow, title: String): CantPlayWords {
    val heading = sharedWords(SharedR.string.reason_server_machines_too_slow_title, "title" to title)
    val knownAddress = why.address?.takeIf { it.isNotBlank() }
    val body = sharedWords(
        SharedR.string.reason_server_machines_too_slow_body,
        "address" to knownAddress.orEmpty(),
        "addressKnown" to if (knownAddress == null) "other" else "yes",
        "another" to if (why.otherVersionId != null) "yes" else "other",
    )
    return CantPlayWords(heading, body)
}

// A lost connection names the server and never the device; otherwise the heading says whether the film started, and
// the line what Octave saw.
@Composable
private fun stoppedWords(why: Unplayable.Stopped, title: String): CantPlayWords {
    if (why.cause == StopCause.LostConnection) {
        return CantPlayWords(
            sharedWords(SharedR.string.player_lost_connection_title, "address" to why.address.orEmpty()),
            sharedWords(SharedR.string.player_lost_connection_body),
        )
    }
    if (why.cause == StopCause.NotArriving) {
        val heading = if (why.started) SharedR.string.player_conversion_stopped_title else SharedR.string.player_not_starting_title
        return addressWords(heading, SharedR.string.player_not_arriving_body, title, why.address)
    }
    val heading = if (why.started) SharedR.string.player_keeps_stopping_title else SharedR.string.player_not_starting_title
    val body = when (why.cause) {
        StopCause.NotReady -> SharedR.string.player_stopped_not_ready_body
        else -> SharedR.string.player_stopped_unknown_body
    }
    return CantPlayWords(sharedWords(heading, "title" to title), sharedWords(body))
}

@Composable
private fun backWords(why: Unplayable, backTo: String): String {
    val alwaysToTitle = why is Unplayable.Stopped || why is Unplayable.TooSlow || why is Unplayable.RenditionUnavailable ||
        why is Unplayable.OverLimit || why is Unplayable.ConversionStopped
    if (alwaysToTitle || (why is Unplayable.Refused && why.backsToTitle())) {
        return sharedWords(SharedR.string.action_back_to_title, "title" to backTo)
    }
    return sharedWords(SharedR.string.action_back_to_details)
}

@StringRes
private fun buttonFor(why: Unplayable): Int {
    val problem = (why as? Unplayable.Refused)?.problem ?: return SharedR.string.action_try_again
    if (problem.reason == TITLE_NOT_FOUND) return SharedR.string.action_back
    return when (problem.action) {
        Action.RETRY, Action.PLAY_AGAIN -> SharedR.string.action_try_again
        Action.CHOOSE_ANOTHER -> SharedR.string.action_back
        else -> SharedR.string.action_ok
    }
}
