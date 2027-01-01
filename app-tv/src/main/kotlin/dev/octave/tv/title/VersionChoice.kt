package dev.octave.tv.title

// A title's page opened by Choose another version: the versions this play has tried go on with its next Play, and
// Version opens at the first version this play hasn't tried. `currentVersionId` is the version in use, where a fresh
// page needs it; `episodeId` scopes the choice to that episode on a show's page.
internal data class VersionChoice(
    val triedVersionIds: List<String>,
    val focusVersionId: String?,
    val currentVersionId: String? = null,
    val episodeId: String? = null,
)
