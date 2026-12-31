package dev.octave.tv.player

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import dev.octave.tv.R
import dev.octave.tv.pictures.DrawnPicture
import dev.octave.tv.pictures.PictureState
import dev.octave.tv.pictures.rememberPictureState
import dev.octave.tv.sharedWords
import dev.octave.tv.title.stage.OnFill
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.cornerShape
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.isLargeText
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

private val STILL_WIDTH = 400.tvDp
private val STILL_HEIGHT = 225.tvDp
private val STILL_CORNER = 12.tvDp
private val STILL_GAP = 40.tvDp
private val FALLBACK_LINE = 1.tvDp
private const val FALLBACK_EDGE = 0.14f
private val FALLBACK_PADDING = 24.tvDp

private val BUTTON_HEIGHT = Tokens.sysSizeControl.tvDp
private val BUTTON_PADDING_X = 36.tvDp
private val BUTTONS_GAP = 28.tvDp
private val ABOVE_BUTTONS = 24.tvDp
private val LINE_GAP = 8.tvDp

private val OFFER_TITLE_STYLE = OctaveType.subheading.copy(fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
private val OFFER_COUNT_STYLE = OctaveType.body.copy(fontSize = 14.sp)
private val OFFER_NUMBER_FEATURES = "ss05, tnum"
private const val SECONDS_MARKER = "\u0001"

// The next-episode countdown offer at the foot of the picture, or the full-screen black Still watching? prompt after
// three episodes in a row with no press.
@Composable
internal fun BoxScope.NextEpisodeOverlay(
    controls: PlayerControls,
    lift: SubtitleLift,
    onPlayNext: () -> Unit,
    onDismiss: () -> Unit,
    onBackToShow: () -> Unit,
) {
    when (val offer = controls.next.offer) {
        is NextOffer.Counting -> CountingOverlay(controls, offer, lift, onPlayNext, onDismiss)
        is NextOffer.StillWatching -> StillWatchingOverlay(controls, offer, onPlayNext, onBackToShow)
        NextOffer.Hidden, NextOffer.Dismissed -> Unit
    }
}

@Composable
private fun BoxScope.CountingOverlay(
    controls: PlayerControls,
    offer: NextOffer.Counting,
    lift: SubtitleLift,
    onPlayNext: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = OctaveColors
    val primary = remember { FocusRequester() }
    val secondary = remember { FocusRequester() }
    val episodeLabel = nextEpisodeLabel(offer.episode)
    val initialCount = sharedWords(SharedR.string.player_next_in, "seconds" to offer.announcedSeconds.toString())
    val announcement = stringResource(R.string.a11y_next_episode_offer, episodeLabel, initialCount)

    DisposableEffect(lift) { onDispose { lift.offerTop = null } }
    LaunchedEffect(offer.openedAtMs, offer.focused) {
        if (offer.focused == OfferButton.Primary) primary.requestFocus() else secondary.requestFocus()
    }

    Box(
        Modifier
            .align(Alignment.BottomStart)
            .fillMaxWidth()
            .onGloballyPositioned { lift.offerTop = it.positionInRoot().y }
            .fadeAbove(colors.playerBand)
            .background(colors.playerBand)
            .padding(
                start = Tokens.sysSpaceInsetX.tvDp,
                end = Tokens.sysSpaceInsetX.tvDp,
                bottom = Tokens.sysSpaceInsetY.tvDp,
                top = Tokens.sysSpaceL.tvDp,
            ),
    ) {
        // Announced once when this offer opens; the live ticking number is hidden from live-region updates.
        key(offer.openedAtMs) {
            Box(
                Modifier
                    .size(1.tvDp)
                    .clearAndSetSemantics {
                        contentDescription = announcement
                        liveRegion = LiveRegionMode.Polite
                    },
            )
        }
        OfferRow(
            episode = offer.episode,
            title = episodeLabel,
            subline = { CountdownLine(offer.secondsLeft) },
            primaryLabel = sharedWords(SharedR.string.action_play_now),
            secondaryLabel = sharedWords(SharedR.string.action_watch_credits),
            focused = offer.focused,
            primaryRequester = primary,
            secondaryRequester = secondary,
            headingSemantics = false,
            onFocus = controls.next::moveFocus,
            onPrimary = onPlayNext,
            onSecondary = onDismiss,
        )
    }
}

@Composable
private fun StillWatchingOverlay(
    controls: PlayerControls,
    offer: NextOffer.StillWatching,
    onPlayNext: () -> Unit,
    onBackToShow: () -> Unit,
) {
    val primary = remember { FocusRequester() }
    val secondary = remember { FocusRequester() }
    val heading = sharedWords(SharedR.string.player_still_watching_title)
    val subline = stringResource(R.string.next_episode_still_watching_line, nextEpisodeLowerLabel(offer.episode))
    val announcement = "$heading $subline"

    LaunchedEffect(offer.episode.id, offer.focused) {
        if (offer.focused == OfferButton.Primary) primary.requestFocus() else secondary.requestFocus()
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .padding(
                start = Tokens.sysSpaceInsetX.tvDp,
                end = Tokens.sysSpaceInsetX.tvDp,
                bottom = Tokens.sysSpaceInsetY.tvDp,
            ),
        contentAlignment = Alignment.BottomStart,
    ) {
        Box(
            Modifier
                .size(1.tvDp)
                .clearAndSetSemantics {
                    contentDescription = announcement
                    liveRegion = LiveRegionMode.Polite
                },
        )
        OfferRow(
            episode = offer.episode,
            title = heading,
            subline = {
                OctaveText(
                    subline,
                    OFFER_COUNT_STYLE,
                    Modifier.padding(top = LINE_GAP).semantics { hideFromAccessibility() },
                    color = OctaveColors.playerTextSecondary,
                    maxLines = 1,
                )
            },
            primaryLabel = sharedWords(SharedR.string.action_play),
            secondaryLabel = sharedWords(SharedR.string.action_back_to_show),
            focused = offer.focused,
            primaryRequester = primary,
            secondaryRequester = secondary,
            headingSemantics = true,
            onFocus = controls.next::moveFocus,
            onPrimary = onPlayNext,
            onSecondary = onBackToShow,
        )
    }
}

@Composable
private fun OfferRow(
    episode: NextEpisode,
    title: String,
    subline: @Composable () -> Unit,
    primaryLabel: String,
    secondaryLabel: String,
    focused: OfferButton,
    primaryRequester: FocusRequester,
    secondaryRequester: FocusRequester,
    headingSemantics: Boolean,
    onFocus: (OfferButton) -> Unit,
    onPrimary: () -> Unit,
    onSecondary: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(STILL_GAP),
        verticalAlignment = Alignment.Bottom,
    ) {
        if (!isLargeText()) NextEpisodeStill(episode)
        Column(Modifier.weight(1f)) {
            OctaveText(
                title,
                OFFER_TITLE_STYLE,
                if (headingSemantics) Modifier.semantics { heading() } else Modifier,
                color = OctaveColors.playerTextPrimary,
                maxLines = 1,
            )
            subline()
            Row(
                Modifier.padding(top = ABOVE_BUTTONS),
                horizontalArrangement = Arrangement.spacedBy(BUTTONS_GAP),
            ) {
                OfferPillButton(
                    label = primaryLabel,
                    primary = true,
                    focused = focused == OfferButton.Primary,
                    requester = primaryRequester,
                    onFocused = { onFocus(OfferButton.Primary) },
                    onClick = onPrimary,
                )
                OfferPillButton(
                    label = secondaryLabel,
                    primary = false,
                    focused = focused == OfferButton.Secondary,
                    requester = secondaryRequester,
                    onFocused = { onFocus(OfferButton.Secondary) },
                    onClick = onSecondary,
                )
            }
        }
    }
}

@Composable
private fun CountdownLine(secondsLeft: Int) {
    val colors = OctaveColors
    val pattern = sharedWords(SharedR.string.player_next_in, "seconds" to SECONDS_MARKER)
    val at = pattern.indexOf(SECONDS_MARKER)
    val count = secondsLeft.toString()
    val text = buildAnnotatedString {
        if (at < 0) {
            append(sharedWords(SharedR.string.player_next_in, "seconds" to count))
            return@buildAnnotatedString
        }
        append(pattern.substring(0, at))
        pushStyle(
            SpanStyle(
                color = colors.playerFill,
                fontWeight = FontWeight.SemiBold,
                fontFeatureSettings = OFFER_NUMBER_FEATURES,
            ),
        )
        append(count)
        pop()
        append(pattern.substring(at + SECONDS_MARKER.length))
    }
    BasicText(
        text = text,
        modifier = Modifier.padding(top = LINE_GAP).semantics { hideFromAccessibility() },
        style = OFFER_COUNT_STYLE.copy(color = colors.playerTextSecondary),
        maxLines = 1,
    )
}

@Composable
private fun OfferPillButton(
    label: String,
    primary: Boolean,
    focused: Boolean,
    requester: FocusRequester,
    onFocused: () -> Unit,
    onClick: () -> Unit,
) {
    val colors = OctaveColors
    val fill = if (primary) colors.textPrimary else colors.surfaceControl
    val words = if (primary) colors.ground else colors.textPrimary
    val shape = RoundedCornerShape(50)
    // Focus shows the ring with no lift, matching the next-episode specification.
    Box(
        Modifier
            .heightIn(min = BUTTON_HEIGHT)
            .focusRequester(requester)
            .onFocusChanged { if (it.isFocused) onFocused() }
            .semantics { contentDescription = label }
            .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onClick)
            .focusRing(focused, colors.focusRing, corner = BUTTON_HEIGHT / 2)
            .background(fill, shape)
            .padding(horizontal = BUTTON_PADDING_X),
        contentAlignment = Alignment.Center,
    ) {
        OctaveText(label, OctaveType.label, color = words, maxLines = 1)
    }
}

@Composable
private fun NextEpisodeStill(episode: NextEpisode) {
    val (width, height) = with(LocalDensity.current) { STILL_WIDTH.roundToPx() to STILL_HEIGHT.roundToPx() }
    val state = rememberPictureState(episode.still?.takeIf { it.isNotBlank() }?.let { DrawnPicture(it, width, height) })
    val shape = cornerShape(STILL_CORNER)
    val slot = Modifier.size(STILL_WIDTH, STILL_HEIGHT).clip(shape)
    when (state) {
        is PictureState.Shown -> Image(state.picture, null, slot, contentScale = ContentScale.Crop)
        PictureState.Loading -> Box(slot.background(OctaveColors.placeholder))
        PictureState.Missing -> StillStandIn(
            episode,
            slot.border(FALLBACK_LINE, OctaveColors.textPrimary.copy(alpha = FALLBACK_EDGE), shape),
        )
    }
}

@Composable
private fun StillStandIn(episode: NextEpisode, modifier: Modifier) {
    val fill = OctaveColors.surfaceControl
    val label = episode.episodeNumber?.let {
        sharedWords(SharedR.string.format_episode_untitled, "episode" to it.toString())
    } ?: sharedWords(SharedR.string.action_next_episode)
    Box(
        modifier.background(fill).padding(FALLBACK_PADDING),
        contentAlignment = Alignment.BottomStart,
    ) {
        OnFill(fill) {
            OctaveText(label, OctaveType.meta, color = OctaveColors.textSecondary)
        }
    }
}

@Composable
internal fun nextEpisodeLabel(episode: NextEpisode): String {
    val number = episode.episodeNumber
    val title = episode.title?.takeIf { it.isNotBlank() }
    if (episode.seasonSpecials) {
        return when {
            number != null && title != null -> stringResource(R.string.next_episode_specials_long, number, title)
            number != null -> sharedWords(SharedR.string.format_specials_episode, "episode" to number.toString())
            title != null -> title
            else -> sharedWords(SharedR.string.action_next_episode)
        }
    }
    return when {
        number != null && title != null -> sharedWords(
            SharedR.string.format_episode_long,
            "season" to episode.seasonNumber.toString(),
            "episode" to number.toString(),
            "title" to title,
        )
        number != null -> sharedWords(
            SharedR.string.format_season_episode,
            "season" to episode.seasonNumber.toString(),
            "episode" to number.toString(),
        )
        title != null -> title
        else -> sharedWords(SharedR.string.action_next_episode)
    }
}

@Composable
private fun nextEpisodeLowerLabel(episode: NextEpisode): String {
    val label = nextEpisodeLabel(episode)
    if (episode.seasonSpecials) return label
    val locale = LocalConfiguration.current.locales[0]
    return label.replaceFirstChar { if (it.isUpperCase()) it.lowercase(locale) else it.toString() }
}
