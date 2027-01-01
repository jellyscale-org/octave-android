package dev.octave.playback

import dev.octave.contract.Action
import dev.octave.contract.Playback
import dev.octave.contract.Refusal
import dev.octave.contract.decodePlayback
import dev.octave.contract.decodeRefusal
import dev.octave.contract.nextAction

/** What Play answered. */
internal sealed interface StartAnswer {
    class Started(val playback: Playback) : StartAnswer {
        override fun toString(): String = "Started([redacted])"
    }

    data class Refused(
        val reason: String,
        val action: Action,
        val playsWithout: List<String>? = null,
    ) : StartAnswer
    data object Failed : StartAnswer
}

internal const val conversionStopped = "conversion-stopped"
internal const val filmChanged = "film-changed"

/** What a report answered. */
internal sealed interface ReportAnswer {
    /**
     * The playback lives; `endsSoon` is the server's warning that its conversion may stop. `deliveryRevision` counts
     * the changes to what it delivers, none where the server told of none.
     */
    data class Live(val endsSoon: Boolean, val deliveryRevision: Int? = null) : ReportAnswer
    data class Refused(val reason: String, val action: Action) : ReportAnswer

    /** No answer, or one the contract does not describe: the next report tries again. */
    data object Failed : ReportAnswer
}

// An answer the contract does not describe is not a crash. Its error is dropped unread: it may quote the link.
internal fun startAnswerOf(answer: ServerAnswer): StartAnswer {
    if (answer !is ServerAnswer.Answer) return StartAnswer.Failed
    if (answer.status != 201) {
        val refusal = refusalOf(answer) ?: return StartAnswer.Failed
        return StartAnswer.Refused(refusal.reason, refusal.nextAction(), refusal.playsWithout)
    }
    val playback = try {
        decodePlayback(answer.body)
    } catch (error: IllegalArgumentException) {
        return StartAnswer.Failed
    }
    // An empty id would name the playbacks folder itself in every report and end.
    if (playback.id.isEmpty()) return StartAnswer.Failed
    return StartAnswer.Started(playback)
}

internal fun reportAnswerOf(answer: ServerAnswer): ReportAnswer {
    if (answer !is ServerAnswer.Answer) return ReportAnswer.Failed
    if (answer.status == 204) {
        return ReportAnswer.Live(answer.endsSoon == conversionStopped, answer.deliveryRevision?.toIntOrNull())
    }
    val refusal = refusalOf(answer) ?: return ReportAnswer.Failed
    return ReportAnswer.Refused(refusal.reason, refusal.nextAction())
}

// Only jellyscale may refuse this app's requests, and only with an error status: any other answer is an error.
private fun refusalOf(answer: ServerAnswer.Answer): Refusal? {
    if (answer.status !in 400..599) return null
    return try {
        decodeRefusal(answer.body)
    } catch (error: IllegalArgumentException) {
        null
    }
}
