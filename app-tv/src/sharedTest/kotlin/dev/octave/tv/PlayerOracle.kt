package dev.octave.tv

import android.view.KeyEvent

// What a viewer expects to have focus in the player. Written from the intended behaviour, with its own
// copy of the debug build's test film's tracks: it shares nothing
// with the app. Sizes are in dp.
private const val CONTROL = 36

// The timeline's track and thumb, as tall as what is drawn of it: Android reports it at the thumb's height.
private const val TIMELINE_HEIGHT = 14

// The leftmost room starts its lifted ring's reach (5 dp) inside the safe area's edge, so its lifted shape
// and whole ring stay inside it.
private const val ROOM_HANG = 0
private const val ROOM_EDGE = 53

// The test film's tracks as the player names them, in the order the lists show them: Off first, then by name. Until the
// viewer chooses subtitles the player picks them for the sound in use, as Media3's automatic choice does: the forced
// English ones with the English sound, none with the French, since they only translate the foreign parts of the English
// sound.
private val SUBTITLES = listOf("Off", "English", "English (signs and foreign words only)", "French")
private const val SUBTITLES_OFF = 0
private const val FORCED_ENGLISH = 2
private val AUDIO = listOf("English", "French")
private const val ENGLISH_AUDIO = 0

private const val PLAY_BUTTON = 0
private const val TRACKS_BUTTON = 1
private const val INFO_BUTTON = 2

private enum class PlayerShown { Nothing, Band, Tracks, Info, Limit, Technical }

// The band's spot: the timeline, or a button by its place, left to right.
private const val TIMELINE = -1

// Only ever walked paused once the band shows, so the band never hides by itself under the gate's checks.
internal class PlayerOracle(private val title: String) {
    private var shown = PlayerShown.Nothing
    private var paused = false
    private var spot = TIMELINE
    private var inSubtitles = true
    private var row = 0
    private var chosenSubtitles: Int? = null
    private var audioInUse = ENGLISH_AUDIO

    // How it plays opens on its Picture limit row; the menu's first choice is no limit.
    private var onLimit = true
    private var choice = 0
    private val keptLimit get() = SettingsOracle.limit ?: LIMITS.first()

    private val subtitlesInUse get() = chosenSubtitles ?: automaticSubtitles()

    private fun automaticSubtitles() = if (audioInUse == ENGLISH_AUDIO) FORCED_ENGLISH else SUBTITLES_OFF

    private val playButton get() = if (paused) "Play" else "Pause"

    val expected: Expected
        get() = when (shown) {
            PlayerShown.Nothing -> Expected.Picture(title)
            PlayerShown.Band -> bandExpected()
            PlayerShown.Tracks -> Expected.Control(trackList()[row], height = CONTROL)
            PlayerShown.Info -> Expected.Control(infoRow(), height = CONTROL)
            PlayerShown.Limit -> Expected.Block("${LIMITS[choice]}, ")
            PlayerShown.Technical -> Expected.ReadOnlyPanel("Technical details")
        }

    private fun infoRow() = if (onLimit) "Picture limit, $keptLimit" else "Technical details"

    private fun bandExpected(): Expected {
        if (spot == TIMELINE) return Expected.Control("Timeline", height = TIMELINE_HEIGHT)
        // Every button is a round icon a control wide. The first room starts on the safe edge; the rest sit further
        // right, Subtitles and audio and How it plays set apart from the transport.
        val atLeftEdge = spot == 0
        val name = when (spot) {
            TRACKS_BUTTON -> "Subtitles and audio"
            INFO_BUTTON -> "How it plays"
            else -> playButton
        }
        return Expected.Control(
            name,
            width = CONTROL,
            height = CONTROL,
            lift = LIFT_BUTTON,
            hangs = ROOM_HANG,
            roomEdge = if (atLeftEdge) ROOM_EDGE else null,
        )
    }

    private fun trackList() = if (inSubtitles) SUBTITLES else AUDIO

    // Answers whether the press left the player.
    fun press(key: Int): Boolean {
        when (shown) {
            PlayerShown.Nothing -> return pressOnPicture(key)
            PlayerShown.Band -> pressInBand(key)
            PlayerShown.Tracks -> pressInTracks(key)
            PlayerShown.Info -> pressInInfo(key)
            PlayerShown.Limit -> pressInLimitMenu(key)
            PlayerShown.Technical -> pressInTechnical(key)
        }
        return false
    }

    private fun pressOnPicture(key: Int): Boolean {
        when (key) {
            KeyEvent.KEYCODE_BACK -> return true
            KeyEvent.KEYCODE_DPAD_CENTER -> togglePlay()
            KeyEvent.KEYCODE_DPAD_DOWN -> showBand(TRACKS_BUTTON)
            KeyEvent.KEYCODE_DPAD_UP -> showBand(TIMELINE)
        }
        return false
    }

    // Pausing shows the band on the timeline.
    private fun togglePlay() {
        paused = !paused
        if (paused) showBand(TIMELINE)
    }

    private fun showBand(at: Int) {
        shown = PlayerShown.Band
        spot = at
    }

    private fun pressInBand(key: Int) {
        if (key == KeyEvent.KEYCODE_BACK) {
            shown = PlayerShown.Nothing
            return
        }
        if (spot == TIMELINE) {
            if (key == KeyEvent.KEYCODE_DPAD_DOWN) spot = PLAY_BUTTON
            if (key == KeyEvent.KEYCODE_DPAD_CENTER) paused = !paused
            return
        }
        when (key) {
            KeyEvent.KEYCODE_DPAD_LEFT -> spot = (spot - 1).coerceAtLeast(0)
            KeyEvent.KEYCODE_DPAD_RIGHT -> spot = (spot + 1).coerceAtMost(INFO_BUTTON)
            KeyEvent.KEYCODE_DPAD_UP -> spot = TIMELINE
            KeyEvent.KEYCODE_DPAD_CENTER -> selectInBand()
        }
    }

    private fun selectInBand() {
        if (spot == PLAY_BUTTON) paused = !paused
        if (spot == INFO_BUTTON) {
            shown = PlayerShown.Info
            onLimit = true
            return
        }
        if (spot != TRACKS_BUTTON) return
        shown = PlayerShown.Tracks
        inSubtitles = true
        row = subtitlesInUse
    }

    // Its two rows share a line: Left and Right move between them, and Up and Down only scroll.
    private fun pressInInfo(key: Int) {
        when (key) {
            KeyEvent.KEYCODE_DPAD_LEFT -> onLimit = true
            KeyEvent.KEYCODE_DPAD_RIGHT -> onLimit = false
            KeyEvent.KEYCODE_DPAD_CENTER -> selectInInfo()
            KeyEvent.KEYCODE_BACK -> showBand(INFO_BUTTON)
        }
    }

    // The menu opens on the limit in use.
    private fun selectInInfo() {
        if (!onLimit) {
            shown = PlayerShown.Technical
            return
        }
        shown = PlayerShown.Limit
        choice = LIMITS.indexOf(keptLimit)
    }

    private fun pressInLimitMenu(key: Int) {
        when (key) {
            KeyEvent.KEYCODE_DPAD_UP -> choice = (choice - 1).coerceAtLeast(0)
            KeyEvent.KEYCODE_DPAD_DOWN -> choice = (choice + 1).coerceAtMost(LIMITS.lastIndex)
            KeyEvent.KEYCODE_DPAD_CENTER -> {
                SettingsOracle.limit = LIMITS[choice].takeIf { choice > 0 }
                shown = PlayerShown.Info
            }
            KeyEvent.KEYCODE_BACK -> shown = PlayerShown.Info
        }
    }

    private fun pressInTechnical(key: Int) {
        if (key == KeyEvent.KEYCODE_BACK) shown = PlayerShown.Info
    }

    private fun pressInTracks(key: Int) {
        when (key) {
            KeyEvent.KEYCODE_DPAD_UP -> row = (row - 1).coerceAtLeast(0)
            KeyEvent.KEYCODE_DPAD_DOWN -> row = (row + 1).coerceAtMost(trackList().lastIndex)
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (inSubtitles) openList(subtitles = false)
            KeyEvent.KEYCODE_DPAD_LEFT -> if (!inSubtitles) openList(subtitles = true)
            KeyEvent.KEYCODE_DPAD_CENTER -> choose()
            KeyEvent.KEYCODE_BACK -> showBand(TRACKS_BUTTON)
        }
    }

    private fun openList(subtitles: Boolean) {
        inSubtitles = subtitles
        row = if (subtitles) subtitlesInUse else audioInUse
    }

    // Applies at once; the panel stays open on the row chosen.
    private fun choose() {
        if (inSubtitles) chosenSubtitles = row else audioInUse = row
    }
}
