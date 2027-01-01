package dev.octave.playback

import dev.octave.contract.Playback

private val playsWithoutMaxPicture = listOf("maxPicture")

// Holds the chosen/played version IDs and picture-limit state.
internal class LimitAndVersionState(
    initialVersionId: String?,
    private val versionPicked: Boolean,
    initialLimitOff: Boolean,
    private val limit: () -> PictureLimit?,
) {
    // The version later Plays name: the one picked by hand, or the last that played where no limit chose it.
    var versionId: String? = initialVersionId.takeIf { versionPicked || limit() == null }

    // The version that played last, the limit's choice included: a picked track belongs to it.
    var playedVersionId: String? = null

    // The viewer asked to play without the limit, which lasts until they choose one.
    var limitOff: Boolean = initialLimitOff

    // The picture limit and whether the viewer held the version on the last Play request.
    var lastLimit: PictureLimit? = null
        private set
    private var lastHeld: Boolean = false

    fun activeLimit(): PictureLimit? = limit.takeUnless { limitOff }?.invoke()

    fun noteAsked(within: PictureLimit?, held: Boolean) {
        lastLimit = within
        lastHeld = held
    }

    fun resetForOutOfDate() {
        versionId = null
        playedVersionId = null
    }

    fun versionFor(picked: Boolean, signsVersion: String?, underLimit: Boolean): String? {
        if (signsVersion != null) return signsVersion
        if (picked) return playedVersionId ?: versionId
        if (versionPicked) return versionId
        return versionId.takeUnless { underLimit }
    }

    // Records the version that started; returns true when a limit chose it rather than the viewer.
    fun noteStarted(playback: Playback): Boolean {
        playedVersionId = playback.versionId
        val limitChose = lastLimit != null && !lastHeld
        if (!limitChose) versionId = playback.versionId
        else if (!versionPicked) versionId = null
        return limitChose
    }

    fun onDeliveryChanged(oldVersionId: String, newVersionId: String) {
        if (versionId == oldVersionId) versionId = newVersionId
        playedVersionId = newVersionId
    }

    fun refusalState(answer: StartAnswer.Refused): PlaybackState {
        val within = lastLimit
        if (within != null && answer.playsWithout == playsWithoutMaxPicture) {
            return PlaybackState.LimitNotMet(within, largerPicked = lastHeld)
        }
        return PlaybackState.Refused(answer.reason, answer.action)
    }
}
