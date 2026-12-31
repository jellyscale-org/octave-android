package dev.octave.tv.settings

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import dev.octave.contract.LanguagePreferences
import dev.octave.contract.SUBTITLES_ALWAYS
import dev.octave.contract.SUBTITLES_OFF
import dev.octave.contract.audioLanguage
import dev.octave.contract.wantsSubtitles
import dev.octave.tv.Placeholders
import dev.octave.tv.R
import dev.octave.tv.WordsBlock
import dev.octave.tv.sharedWords
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.tvDp
import kotlinx.coroutines.flow.first
import dev.octave.design.R as SharedR

private val NOTE_BELOW_ROWS = 40.tvDp
private val OPTION_GAP = 4.tvDp
private val UNDER_MENU_HEADING = 20.tvDp

// Rows shown above the one in use as a menu opens, where there are any.
private const val ROWS_ABOVE = 3

// The blocks that stand in for a row's name and value.
private val NAME_BLOCK = 180.tvDp
private val VALUE_BLOCK = 260.tvDp
private val BLOCKS_APART = 48.tvDp

// The profile's languages, a row each with its value beneath, whose menus hang beside them, and whose they are.
@Composable
internal fun ColumnScope.LanguagesChoices(state: SettingsState) {
    val profile = state.shownLanguages
    GroupLabelRoom()
    if (profile?.failed == true) {
        val words = stringResource(R.string.settings_languages_load_failed)
        return LoadError(words, state.requester(Choice.LanguagesRetry.key), onRetry = profile::load)
    }
    val languages = profile?.shown ?: return LanguagesBlocks()
    val note = sharedWords(R.string.settings_languages_note, "name" to state.nameOf(profile))
    Rows(ROW_GAP) {
        languages.rows.forEach { row -> LanguageRow(state, languages, row, failed = row in profile.unsaved) }
        val lastKey = Choice.Language(languages.rows.last()).key
        val lastFocused = state.inChoices && state.pane == Pane.Choices && state.focusedKey() == lastKey
        NoteAfterLastRow(note, lastFocused, topGap = NOTE_BELOW_ROWS)
    }
}

@Composable
private fun LanguageRow(state: SettingsState, languages: LanguagePreferences, row: LanguageRow, failed: Boolean) {
    val own = interfaceLanguage(state.viewer)
    val value = optionWords(state, languages, row, languages.valueOf(row, own))
    val name = if (row == LanguageRow.Audio) stringResource(R.string.settings_audio_language) else rowName(row)
    val notSaved = stringResource(R.string.settings_languages_save_failed)
    val spoken = sharedWords(R.string.settings_name_and_value, "name" to name, "value" to value)
    OpensRow(
        state,
        Choice.Language(row).key,
        rowName(row),
        under = if (failed) notSaved else value,
        spoken = if (failed) "$spoken, $notSaved" else spoken,
        failed = failed,
    )
}

@Composable
private fun rowName(row: LanguageRow): String = stringResource(
    when (row) {
        LanguageRow.Audio -> SharedR.string.settings_audio
        LanguageRow.Subtitles -> SharedR.string.settings_subtitles
        LanguageRow.SubtitleLanguage -> SharedR.string.settings_subtitle_language
    },
)

// One of a row's choices in words.
@Composable
private fun optionWords(state: SettingsState, languages: LanguagePreferences, row: LanguageRow, option: String?): String {
    if (option == null) return stringResource(R.string.settings_audio_films_default)
    if (row != LanguageRow.Subtitles) return languageWords(option, state.viewer)
    return when (option) {
        SUBTITLES_OFF -> sharedWords(SharedR.string.state_off)
        SUBTITLES_ALWAYS -> stringResource(R.string.settings_subtitles_always)
        else -> {
            val language = languageWords(languages.subtitleLanguage(interfaceLanguage(state.viewer)), state.viewer)
            sharedWords(R.string.settings_subtitles_when_needed, "language" to language)
        }
    }
}

// The section's value: the audio, then the subtitles. None while it is not known.
@Composable
internal fun languagesWords(state: SettingsState): String? {
    val profile = state.shownLanguages
    if (profile?.failed == true) return stringResource(R.string.settings_not_loaded)
    val languages = profile?.shown ?: return null
    val audio = languages.audioLanguage
    val subtitles = languages.subtitleLanguage(interfaceLanguage(state.viewer))
    return sharedWords(
        R.string.settings_languages_value,
        "audioMode" to if (audio == null) "film" else "chosen",
        "audio" to audio?.let { languageWords(it, state.viewer) }.orEmpty(),
        "subtitleMode" to if (languages.wantsSubtitles) languages.subtitleMode else SUBTITLES_OFF,
        "subtitles" to languageWords(subtitles, state.viewer),
    )
}

@Composable
private fun LanguagesBlocks() {
    Placeholders(loading = true, Modifier.padding(start = ROW_PADDING_X, top = BLOCKS_APART / 2)) {
        Column(verticalArrangement = Arrangement.spacedBy(BLOCKS_APART)) {
            repeat(2) {
                Column {
                    WordsBlock(OctaveType.body, NAME_BLOCK)
                    WordsBlock(OctaveType.meta, VALUE_BLOCK, gap = 20.tvDp)
                }
            }
        }
    }
}

// The menu at a language row: its name, which stays put, over its choices, which scroll under it.
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun LanguageMenuLayer(state: SettingsState, menu: LanguageMenu, origin: Offset) {
    val languages = state.shownLanguages?.shown ?: return
    val name = rowName(menu.row)
    val ground = OctaveColors.surfaceRaised
    val list = rememberLazyListState((menu.inUse - ROWS_ABOVE).coerceAtLeast(0))
    LaunchedEffect(menu.index) {
        list.compose(menu.index)
        state.requester(languageOptionKey(menu.index)).requestFocus()
    }
    SettingsMenu(state.rowBounds[Choice.Language(menu.row).key], origin, name) {
        OctaveText(name, MENU_HEADING, Modifier.semantics { heading() }, OctaveColors.textPrimary)
        Spacer(Modifier.height(UNDER_MENU_HEADING - RING_ROOM))
        CompositionLocalProvider(LocalBringIntoViewSpec provides rememberNextInView(EDGE_FADE + RING_ROOM)) {
            LazyColumn(
                Modifier
                    .weight(1f, fill = false)
                    .edgeFade(ground, above = { list.canScrollBackward }, below = { list.canScrollForward }),
                list,
                contentPadding = PaddingValues(vertical = RING_ROOM),
                verticalArrangement = Arrangement.spacedBy(OPTION_GAP),
            ) {
                items(menu.options.size) { index ->
                    MenuOption(
                        state,
                        languageOptionKey(index),
                        optionWords(state, languages, menu.row, menu.options[index]),
                        chosen = index == menu.inUse,
                    ) { state.chooseLanguage(menu, index) }
                }
            }
        }
    }
}

// A row far from those drawn, as after a burst of presses, is not composed, so it can't take focus until it is.
private suspend fun LazyListState.compose(index: Int) {
    if (shows(index)) return
    scrollToItem(index)
    snapshotFlow { shows(index) }.first { it }
}

private fun LazyListState.shows(index: Int): Boolean = layoutInfo.visibleItemsInfo.any { it.index == index }

// As tall as the label over another section's choices, so that these rows start level with the first section.
@Composable
private fun GroupLabelRoom() {
    OctaveText("", OctaveType.label, Modifier.clearAndSetSemantics {})
}
