package dev.octave.tv.settings

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import dev.octave.tv.Placeholders
import dev.octave.tv.R
import dev.octave.tv.WordsBlock
import dev.octave.tv.accounts.ProfileDisc
import dev.octave.tv.sharedWords
import dev.octave.tv.shownPlainly
import dev.octave.tv.signin.shownAddress
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.R as SharedR

private val SECTIONS_GAP = 8.tvDp
private val ABOVE_A_GROUP = 12.tvDp
private val ABOVE_THE_UNGROUPED = 16.tvDp
private val DISC_GAP = 12.tvDp
private const val DISC = 28
private val NAME_BLOCK = 120.tvDp

// The sections down the left, in groups: the profile's own under its name, this TV's own, then the rest. They scroll
// under the page's heading, the focused one in view, and fade at an edge that hides more.
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Sections(state: SettingsState, choices: KeptChoices, version: String) {
    val scroll = rememberScrollState()
    val ungrouped = state.sections.first { it >= Section.SignedInDevices }
    CompositionLocalProvider(LocalBringIntoViewSpec provides rememberNextInView()) {
        Column(
            Modifier
                .edgeFade(
                    OctaveColors.ground,
                    above = { scroll.canScrollBackward },
                    below = { scroll.canScrollForward },
                )
                .verticalScroll(scroll, enabled = false)
                .padding(vertical = RING_ROOM),
            verticalArrangement = Arrangement.spacedBy(SECTIONS_GAP),
        ) {
            state.sections.forEach { section ->
                when (section) {
                    Section.Languages -> ProfileLabel(state.shownLanguages)
                    Section.Playback -> ThisTvLabel()
                    ungrouped -> Spacer(Modifier.height(ABOVE_THE_UNGROUPED))
                    else -> Unit
                }
                SectionRow(state, section, sectionName(section), sectionValue(state, section, choices, version))
            }
        }
    }
}

// The profile's disc and name; their room while the server hasn't said.
@Composable
private fun ProfileLabel(profile: ProfileLanguages?) {
    Row(
        Modifier.padding(horizontal = SECTION_PADDING_X).heightIn(min = DISC.tvDp),
        horizontalArrangement = Arrangement.spacedBy(DISC_GAP),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val known = profile != null && (profile.profile != null || profile.failed)
        if (!known) {
            OctaveText("", OctaveType.label)
            Placeholders(loading = true) { WordsBlock(OctaveType.label, NAME_BLOCK) }
            return@Row
        }
        val name = profile.shownName
        ProfileDisc(name, profile.profile?.id ?: name, DISC)
        OctaveText(name, OctaveType.label, Modifier.semantics { heading() }, OctaveColors.textSecondary)
    }
}

// The profile's name, or its account's address where it has none.
internal val ProfileLanguages.shownName: String
    get() = shownPlainly(profile?.name.orEmpty()).trim().ifEmpty { shownAddress(signedIn.server) }

@Composable
private fun ThisTvLabel() {
    OctaveText(
        stringResource(R.string.settings_this_tv),
        OctaveType.label,
        Modifier.padding(start = SECTION_PADDING_X, end = SECTION_PADDING_X, top = ABOVE_A_GROUP).semantics { heading() },
        OctaveColors.textSecondary,
    )
}

@Composable
private fun sectionName(section: Section): String = when (section) {
    Section.Languages -> stringResource(R.string.settings_languages)
    Section.Playback -> stringResource(SharedR.string.heading_playback)
    Section.Sound -> stringResource(R.string.settings_sound)
    Section.SharedScreen -> stringResource(R.string.settings_shared_screen)
    Section.SignedInDevices -> stringResource(R.string.settings_signed_in_devices)
    Section.About -> stringResource(R.string.settings_about)
}

// None while it is on its way, for a section that then shows a block in its place.
@Composable
private fun sectionValue(state: SettingsState, section: Section, choices: KeptChoices, version: String): String? =
    when (section) {
        Section.Languages -> languagesWords(state)
        Section.Playback -> sharedWords(R.string.settings_skip_by, "count" to choices.skipStep)
        Section.Sound -> stringResource(soundValue(choices))
        Section.SharedScreen -> sharedScreenWords(state)
        Section.SignedInDevices -> signedInDevicesWords(state)
        Section.About -> sharedWords(R.string.settings_octave_version, "version" to version)
    }

@Composable
private fun signedInDevicesWords(state: SettingsState): String = when {
    state.devicesFailed -> stringResource(SharedR.string.info_unknown)
    !state.devicesLoaded || (state.devicesLoading && state.deviceRows.isEmpty()) -> stringResource(SharedR.string.state_loading)
    else -> sharedWords(R.string.settings_devices_count, "count" to state.deviceRows.size)
}

@Composable
private fun sharedScreenWords(state: SettingsState): String = stringResource(
    when {
        state.goesStraight -> R.string.settings_straight_this_account
        state.straightToAnother != null -> R.string.settings_straight_another_account
        else -> SharedR.string.settings_ask_each_time
    },
)
