package dev.octave.tv.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import dev.octave.playback.PictureLimit
import dev.octave.tv.settings.LIMIT_CHOICES

// State and key navigation for the How it plays and Picture limit sheets over the player.
internal class PlayerSheetsState(private val pictureLimit: () -> PictureLimit?) {
    var infoLevel by mutableStateOf(InfoLevel.Summary)
        private set

    // How it plays, and Technical details inside it, each scroll when what they say is taller than the panel; Up and Down
    // move them by `infoScrollStep`, in pixels, which the panel sets once it knows its scale.
    val infoScroll = InfoScroll()
    val infoTechnicalScroll = InfoScroll()
    var infoScrollStep = 0f

    // How much of the picture, from its foot, How it plays covers: its panel grows with what it says.
    var infoCovers by mutableFloatStateOf(0.5f)

    // Whether that was measured with Technical details showing.
    var infoCoversTechnical by mutableStateOf(false)

    val infoDetailsRequester = FocusRequester()
    val infoTechnicalRequester = FocusRequester()
    val limitRow = LimitRow()

    // Inside How it plays: Select opens what the focused row holds; directions keep focus inside the panel.
    fun pressInInfo(key: Key, currentPlaybackLimit: PictureLimit?): Boolean {
        if (infoLevel == InfoLevel.Limit) return pressInLimitMenu(key, currentPlaybackLimit)
        when (key) {
            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> selectInInfo()
            Key.DirectionUp -> stepInfo(-1)
            Key.DirectionDown -> stepInfo(1)
            Key.DirectionLeft -> stepAcrossInfo(toLimit = true)
            Key.DirectionRight -> stepAcrossInfo(toLimit = false)
            else -> return false
        }
        return true
    }

    private fun selectInInfo() {
        if (infoLevel != InfoLevel.Summary) return
        if (limitRow.onRow) openLimitMenu() else openTechnicalDetails()
    }

    // Where the foot's two rows share a line, Up and Down only scroll the words above. Stacked, they move between the
    // rows first, and scroll past either end.
    private fun stepInfo(direction: Int) {
        val toLimit = direction < 0
        if (infoLevel != InfoLevel.Summary || !limitRow.stacked || toLimit == limitRow.onRow) {
            return scrollInfo(direction)
        }
        focusFootRow(toLimit)
    }

    private fun stepAcrossInfo(toLimit: Boolean) {
        if (infoLevel != InfoLevel.Summary || limitRow.stacked) return
        focusFootRow(toLimit)
    }

    private fun focusFootRow(onLimit: Boolean) {
        limitRow.onRow = onLimit
        focusInfo()
    }

    private fun pressInLimitMenu(key: Key, currentPlaybackLimit: PictureLimit?): Boolean {
        when (key) {
            Key.DirectionCenter, Key.Enter, Key.NumPadEnter ->
                chooseLimit(LIMIT_CHOICES[limitRow.focused], currentPlaybackLimit)
            Key.DirectionUp -> limitRow.focus(limitRow.focused - 1)
            Key.DirectionDown -> limitRow.focus(limitRow.focused + 1)
            Key.DirectionLeft, Key.DirectionRight -> Unit
            else -> return false
        }
        return true
    }

    // The menu takes focus itself once drawn, on the limit in use.
    fun openLimitMenu() {
        limitRow.onRow = true
        limitRow.focus(LIMIT_CHOICES.indexOf(limitInUse()))
        infoLevel = InfoLevel.Limit
    }

    fun limitInUse(): PictureLimit? {
        val picked = limitRow.picked ?: return pictureLimit()
        return picked.limit
    }

    fun chooseLimit(limit: PictureLimit?, currentPlaybackLimit: PictureLimit?) {
        infoLevel = InfoLevel.Summary
        val choice = limitRow.pick(limit, startsAgain = limit != currentPlaybackLimit)
        // Taken while the menu is still drawn, so no frame is drawn without a ring.
        focusInfo()
        limitRow.save(choice)
    }

    private fun scrollInfo(direction: Int) {
        val scroll = if (infoLevel == InfoLevel.Technical) infoTechnicalScroll else infoScroll
        scroll.by((direction * infoScrollStep).toInt())
    }

    fun openInfo(onBeforeShow: () -> Unit, onShow: () -> Unit) {
        onBeforeShow()
        infoLevel = InfoLevel.Summary
        limitRow.onRow = true
        infoScroll.toTop()
        onShow()
        focusInfo()
    }

    fun openTechnicalDetails() {
        limitRow.onRow = false
        infoLevel = InfoLevel.Technical
        infoTechnicalScroll.toTop()
        focusInfo()
    }

    fun backInInfo(onClose: () -> Unit) {
        if (infoLevel != InfoLevel.Summary) {
            infoLevel = InfoLevel.Summary
            focusInfo()
            return
        }
        infoLevel = InfoLevel.Summary
        onClose()
    }

    fun focusInfo() {
        when (infoLevel) {
            InfoLevel.Technical -> infoTechnicalRequester.requestFocus()
            InfoLevel.Limit -> limitRow.focus(limitRow.focused)
            InfoLevel.Summary -> if (limitRow.onRow) limitRow.row.requestFocus() else infoDetailsRequester.requestFocus()
        }
    }
}
