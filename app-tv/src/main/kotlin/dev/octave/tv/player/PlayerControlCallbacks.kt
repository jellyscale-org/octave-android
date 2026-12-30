package dev.octave.tv.player

// Callbacks connecting PlayerControls to a ServerFeed or other playback source.
internal data class PlayerControlCallbacks(
    // Hears the viewer pause, play or move the film, as soon as the player is asked, with whether it is now paused.
    val onMoved: (paused: Boolean) -> Unit = {},
    // Hears the viewer pick a server's audio track that the player can't switch to itself: a new Play asks for it.
    // Also where that Play answered with a file the player can't be switched in.
    val onPickAudio: (trackId: String) -> Unit = {},
    // Hears the viewer switch to a track inside the file playing, so a later Play of this viewing asks for it.
    val onKeepAudio: (trackId: String) -> Unit = {},
    // Hears that the player went back from a track switched to in the file, and to which: none where which one plays
    // isn't known for sure. `failedId`: the track left, where its sound couldn't play on this TV.
    val onAudioLeft: (failedId: String?, playing: String?) -> Unit = { _, _ -> },
    // Hear the viewer pick a server's subtitle track that a new Play brings; switch to one inside the file playing; and
    // turn subtitles off.
    val onPickSubtitles: (trackId: String) -> Unit = {},
    val onKeepSubtitles: (trackId: String) -> Unit = {},
    val onSubtitlesOff: () -> Unit = {},
)
