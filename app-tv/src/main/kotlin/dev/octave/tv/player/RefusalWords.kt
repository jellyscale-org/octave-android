package dev.octave.tv.player

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import dev.octave.design.R as SharedR
import dev.octave.tv.library.GENERAL_REASON
import dev.octave.tv.library.TITLE_NOT_FOUND
import dev.octave.tv.reasonBody
import dev.octave.tv.reasonHeading
import dev.octave.tv.sharedWords

internal const val ACCOUNT_STREAM_LIMIT = "account-stream-limit"
internal const val DEVICE_CANNOT_PLAY = "device-cannot-play"
internal const val MACHINES_BUSY = "machines-busy"
internal const val CANNOT_CONVERT_NOW = "cannot-convert-now"
internal const val NOT_READY = "not-ready"
internal const val UNAVAILABLE = "unavailable"
internal const val FILM_GONE = "film-gone"
internal const val FILM_UNREADABLE = "film-unreadable"
internal const val CANNOT_PLAY_YET = "cannot-play-yet"
internal const val VERSION_NOT_FOUND = "version-not-found"
internal const val RENDITION_UNAVAILABLE = "rendition-unavailable"
internal const val TRACK_UNAVAILABLE = "track-unavailable"
internal const val TRACK_NOT_FOUND = "track-not-found"
internal const val FILM_CHANGED = "film-changed"

// Refusals that already keep their own words outside the player's refusal table.
private val KEPT_OWN_MESSAGES = setOf(
    TITLE_NOT_FOUND,
    NOT_SIGNED_IN,
)

// Whether this refusal opens the title's page on its Back button rather than returning to where Play started.
internal fun Unplayable.Refused.backsToTitle(): Boolean = problem.reason !in KEPT_OWN_MESSAGES

// Whether returning to the title's page should re-read it so its versions are current.
internal fun Unplayable.Refused.reloadsTitleOnBack(): Boolean = problem.reason == VERSION_NOT_FOUND

internal enum class RefusalButtons {
    // Try again (primary, focused), then Back to the title.
    RetryThenBack,

    // Try again (secondary), then Back to the title (primary, focused).
    RetryThenBackFocused,

    // Play from {place} (primary, focused), then Back to the title.
    PlayFromThenBack,

    // Back to the title alone (primary, focused).
    BackOnly,

    // Existing non-player refusal button rules (Back/OK/Try again with Back to details).
    Legacy,
}

internal fun refusalButtonsFor(why: Unplayable.Refused): RefusalButtons = when (why.problem.reason) {
    in KEPT_OWN_MESSAGES -> RefusalButtons.Legacy
    GENERAL_REASON -> RefusalButtons.BackOnly
    DEVICE_CANNOT_PLAY -> RefusalButtons.RetryThenBackFocused
    FILM_CHANGED -> if (why.placeMs != null) RefusalButtons.PlayFromThenBack else RefusalButtons.RetryThenBack
    ACCOUNT_STREAM_LIMIT, MACHINES_BUSY, CANNOT_CONVERT_NOW, NOT_READY, UNAVAILABLE -> RefusalButtons.RetryThenBack
    FILM_GONE, FILM_UNREADABLE, CANNOT_PLAY_YET, VERSION_NOT_FOUND, TRACK_UNAVAILABLE, TRACK_NOT_FOUND -> RefusalButtons.BackOnly
    // `failed` and any reason the design does not name share the same retryable words.
    else -> RefusalButtons.RetryThenBack
}

internal class CantPlayWords(val heading: String, val body: String?)

@Composable
internal fun refusedWordsFor(why: Unplayable.Refused, kind: String, title: String): CantPlayWords {
    val reason = why.problem.reason
    if (reason in KEPT_OWN_MESSAGES) return CantPlayWords(reasonHeading(why.problem, kind), reasonBody(why.problem, kind))
    return when (reason) {
        GENERAL_REASON -> CantPlayWords(
            sharedWords(SharedR.string.player_refusal_unknown_delivery_title, "title" to title),
            sharedWords(SharedR.string.player_refusal_unknown_delivery_body),
        )
        ACCOUNT_STREAM_LIMIT -> addressWords(
            SharedR.string.reason_server_account_stream_limit_title,
            SharedR.string.reason_server_account_stream_limit_body,
            title,
            why.address,
        )
        DEVICE_CANNOT_PLAY -> CantPlayWords(
            sharedWords(SharedR.string.player_refusal_device_cannot_play_title, "title" to title),
            sharedWords(SharedR.string.player_refusal_device_cannot_play_body),
        )
        MACHINES_BUSY -> addressWords(
            SharedR.string.player_refusal_cant_play_right_now_title,
            SharedR.string.player_refusal_machines_busy_body,
            title,
            why.address,
        )
        CANNOT_CONVERT_NOW -> addressWords(
            SharedR.string.player_refusal_cant_play_right_now_title,
            SharedR.string.player_refusal_cannot_convert_now_body,
            title,
            why.address,
        )
        NOT_READY -> addressWords(
            SharedR.string.player_refusal_cant_play_right_now_title,
            SharedR.string.player_refusal_not_ready_body,
            title,
            why.address,
        )
        UNAVAILABLE -> addressWords(
            SharedR.string.player_refusal_cant_play_right_now_title,
            SharedR.string.player_refusal_unavailable_body,
            title,
            why.address,
        )
        FILM_GONE -> addressWords(
            if (why.midFilm) SharedR.string.player_conversion_stopped_title else SharedR.string.player_refusal_cant_play_title,
            SharedR.string.player_refusal_film_gone_body,
            title,
            why.address,
        )
        FILM_UNREADABLE -> addressWords(
            SharedR.string.player_refusal_cant_play_title,
            SharedR.string.player_refusal_film_unreadable_body,
            title,
            why.address,
        )
        CANNOT_PLAY_YET -> CantPlayWords(
            sharedWords(SharedR.string.player_refusal_cant_play_title, "title" to title),
            sharedWords(SharedR.string.player_refusal_cannot_play_yet_body),
        )
        VERSION_NOT_FOUND -> CantPlayWords(
            sharedWords(SharedR.string.player_refusal_cant_play_title, "title" to title),
            sharedWords(SharedR.string.player_refusal_version_not_found_body),
        )
        TRACK_UNAVAILABLE, TRACK_NOT_FOUND -> CantPlayWords(
            sharedWords(SharedR.string.player_refusal_cant_play_title, "title" to title),
            sharedWords(SharedR.string.player_refusal_track_body),
        )
        FILM_CHANGED -> CantPlayWords(
            sharedWords(SharedR.string.player_conversion_stopped_title, "title" to title),
            sharedWords(SharedR.string.player_refusal_film_changed_body),
        )
        else -> addressWords(
            SharedR.string.player_refusal_cant_play_right_now_title,
            SharedR.string.player_refusal_failed_body,
            title,
            why.address,
        )
    }
}

@Composable
internal fun addressWords(@StringRes heading: Int, @StringRes body: Int, title: String, address: String?): CantPlayWords {
    val knownAddress = address?.takeIf { it.isNotBlank() }
    return CantPlayWords(
        sharedWords(heading, "title" to title),
        sharedWords(
            body,
            "address" to knownAddress.orEmpty(),
            "addressKnown" to if (knownAddress == null) "other" else "yes",
        ),
    )
}
