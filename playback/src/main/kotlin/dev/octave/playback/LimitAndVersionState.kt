package dev.octave.playback

import dev.octave.contract.Playback

internal const val dataCapNotMet = "data-cap-not-met"

// Holds the chosen/played version IDs, the picture-limit state, and the server's cached minimum bitrate cap.
internal class LimitAndVersionState(
    initialVersionId: String?,
    initialLimitOff: Boolean,
    private val limit: () -> PictureLimit?,
) {
    // The version later Plays name: the one picked by hand, or the last that played where no limit chose it.
    var versionId: String? = initialVersionId

    // The version that played last, the limit's choice included: a picked track belongs to it.
    var playedVersionId: String? = null

    // The viewer asked to play without the limit, which lasts until they choose one.
    var limitOff: Boolean = initialLimitOff

    // What the last Play held to the limit, for what it brought or why it was refused.
    var limited: Limited? = null

    // The server holds no cap under this; asked when a Play first needs it, and again until the server says.
    private var smallestCap: Long? = null

    fun activeLimit(): PictureLimit? = limit.takeUnless { limitOff }?.invoke()

    fun resetForOutOfDate() {
        versionId = null
        playedVersionId = null
    }

    fun versionFor(picked: Boolean, signsVersion: String?): String? =
        signsVersion ?: if (picked) playedVersionId ?: versionId else versionId

    fun heldVersion(ownVersion: String?, picked: Boolean, versionPicked: Boolean): String? =
        ownVersion.takeIf { picked || versionPicked }

    // Records the version that started; returns true when a limit chose it rather than the viewer.
    fun noteStarted(playback: Playback): Boolean {
        playedVersionId = playback.versionId
        val limitChose = limited != null && limited?.held == null
        if (!limitChose) versionId = playback.versionId
        return limitChose
    }

    fun onDeliveryChanged(oldVersionId: String, newVersionId: String) {
        if (versionId == oldVersionId) versionId = newVersionId
        playedVersionId = newVersionId
    }

    fun refusalState(answer: StartAnswer.Refused): PlaybackState {
        val under = limited
        if (answer.reason != dataCapNotMet || under == null) return PlaybackState.Refused(answer.reason, answer.action)
        return under.notMet()
    }

    fun smallestCap(calls: PlaybackCalls): Long {
        smallestCap?.let { return it }
        val said = smallestCapOf(calls.get(identityPath))
        smallestCap = said
        return said ?: 0
    }
}
