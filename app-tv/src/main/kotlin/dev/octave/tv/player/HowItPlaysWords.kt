package dev.octave.tv.player

import android.content.Context
import android.icu.text.MessageFormat
import androidx.annotation.StringRes
import dev.octave.tv.R
import java.util.Locale
import dev.octave.design.R as SharedR

// Bridges Android string resources into the pure model's word tables.
internal class ResourceHowWords(
    private val context: Context,
    private val locale: Locale,
) : HowItPlaysWords {
    private fun str(@StringRes id: Int): String = context.getString(id)
    private fun fmt(@StringRes id: Int, vararg args: Pair<String, Any>): String =
        MessageFormat(context.getString(id), locale).format(mapOf(*args))

    override val picture get() = str(SharedR.string.info_picture)
    override val range get() = str(R.string.how_row_range)
    override val sound get() = str(R.string.how_row_sound)
    override val subtitles get() = str(SharedR.string.heading_subtitles)
    override val off get() = str(SharedR.string.tracks_off)
    override val unknownLanguage get() = str(R.string.how_unknown_language)
    override val size4k get() = str(SharedR.string.picture_size4k)
    override val size1080 get() = str(SharedR.string.picture_size1080)
    override val size720 get() = str(SharedR.string.picture_size720)
    override val sizeSd get() = str(SharedR.string.picture_size_sd)
    override val standardRange get() = str(R.string.how_standard_range)
    override val hdr10 get() = str(SharedR.string.picture_hdr10)
    override val hdr10Plus get() = str(SharedR.string.picture_hdr10_plus)
    override val hlg get() = str(SharedR.string.picture_hlg)
    override val dolbyVision get() = str(SharedR.string.picture_dolby_vision)
    override val mono get() = str(SharedR.string.tracks_mono)
    override val stereo get() = str(SharedR.string.tracks_stereo)
    override val formatAc3 get() = str(SharedR.string.tracks_format_ac3)
    override val formatAc3Ex get() = str(R.string.how_format_ac3_ex)
    override val formatEac3 get() = str(SharedR.string.tracks_format_eac3)
    override val formatTruehd get() = str(SharedR.string.tracks_format_truehd)
    override val formatDts get() = str(SharedR.string.tracks_format_dts)
    override val formatDtsX get() = str(R.string.how_format_dts_x)
    override val formatDtsHdMa get() = str(SharedR.string.tracks_format_dts_hd_ma)
    override val formatDtsHdHra get() = str(R.string.how_format_dts_hd_hra)
    override val formatAac get() = str(SharedR.string.tracks_format_aac)
    override val formatFlac get() = str(R.string.how_format_flac)
    override val formatOpus get() = str(R.string.how_format_opus)
    override val formatAlac get() = str(R.string.how_format_alac)
    override val formatMp3 get() = str(R.string.how_format_mp3)
    override val formatVorbis get() = str(R.string.how_format_vorbis)
    override val formatPcm get() = str(R.string.how_format_pcm)
    override val summaryAsItIs get() = str(R.string.how_summary_as_it_is)
    override val summaryAsItIsNothingConverted get() = str(R.string.how_summary_as_it_is_nothing_converted)
    override val summaryPictureConverted get() = str(R.string.how_summary_picture_converted)
    override val summaryPictureOnlyAsItIs get() = str(R.string.how_summary_picture_only_as_it_is)
    override val summaryPictureOnlyConverted get() = str(R.string.how_summary_picture_only_converted)
    override val summaryRepackagedPictureOnly get() = str(R.string.how_summary_repackaged_picture_only)
    override val summarySoundConverted get() = str(R.string.how_summary_sound_converted)
    override val summaryBothConverted get() = str(R.string.how_summary_both_converted)
    override val summaryRepackaged get() = str(R.string.how_summary_repackaged)
    override val summaryTvChangesRange get() = str(R.string.how_summary_tv_changes_range)
    override val summaryTvChangesSound get() = str(R.string.how_summary_tv_changes_sound)
    override val summaryTvChangesBoth get() = str(R.string.how_summary_tv_changes_both)
    override val summaryTvConvertsDolbyVision get() = str(R.string.how_summary_tv_converts_dv)
    override val summaryTvConvertsDolbyVisionAndSound get() = str(R.string.how_summary_tv_converts_dv_and_sound)
    override val whyDolbyVisionConverted get() = str(R.string.how_why_dv_converted)
    override val whyDataCap get() = str(R.string.how_why_data_cap)
    override val whyLimitRange get() = str(SharedR.string.how_why_limit_range)
    override val whyLimitSound get() = str(SharedR.string.how_why_limit_sound)
    override val summaryLimitSound get() = str(SharedR.string.how_summary_limit_sound)
    override fun lines(lines: Int) = fmt(SharedR.string.picture_size_lines, "lines" to lines.toString())
    override fun whyLimit(size: String) = fmt(SharedR.string.how_why_limit, "size" to size)
    override fun summaryLimitPicture(size: String) = fmt(SharedR.string.how_summary_limit_picture, "size" to size)
    override fun summaryLimitPictureOnly(size: String) = fmt(SharedR.string.how_summary_limit_picture_only, "size" to size)
    override fun summaryLimitBoth(size: String) = fmt(SharedR.string.how_summary_limit_both, "size" to size)
    override fun summaryLimitPictureTvSound(size: String) =
        fmt(SharedR.string.how_summary_limit_picture_tv_sound, "size" to size)
    override val whyInterlacedNotPlayed get() = str(R.string.how_why_interlaced_not_played)
    override val whyFrameRateNotPlayed get() = str(R.string.how_why_frame_rate_not_played)
    override val whyFailedOnDevice get() = str(R.string.how_why_failed_on_device)
    override val whyPictureNotPlayed get() = str(R.string.how_why_picture_not_played)
    override val whyPictureNotKept get() = str(R.string.how_why_picture_not_kept)
    override val whyRangeNotConverted get() = str(R.string.how_why_range_not_converted)
    override val whyStandardRange get() = str(R.string.how_why_standard_range)
    override val whyRangeBusy get() = str(R.string.how_why_range_busy)
    override val whyRangeTooSlow get() = str(R.string.how_why_range_too_slow)
    override val whySoundUnknownFormat get() = str(R.string.how_why_sound_unknown_format)
    override val whyOnlyAtmosLost get() = str(R.string.how_why_only_atmos_lost)
    override val whyContainerNotPlayed get() = str(R.string.how_why_container_not_played)
    override val whyPlayerMisreadsFile get() = str(R.string.how_why_player_misreads_file)
    override val whyConvertedUnknown get() = str(R.string.how_why_converted_unknown)
    override val tvNoHdr get() = str(R.string.how_tv_no_hdr)
    override val versionAnother get() = str(R.string.how_version_another)
    override val textCopyInList get() = str(R.string.how_text_copy_in_list)
    override val textCopiesInList get() = str(R.string.how_text_copies_in_list)
    override val someTextCopiesInList get() = str(R.string.how_some_text_copies_in_list)
    override val picturesNotShownSome get() = str(R.string.how_pictures_not_shown_some)

    override fun channelCount(count: Int) = fmt(SharedR.string.tracks_channel_count, "count" to count)
    override fun withChannels(language: String, channels: String) =
        fmt(SharedR.string.tracks_with_channels, "language" to language, "channels" to channels)
    override fun withFormat(name: String, format: String) =
        fmt(SharedR.string.tracks_with_format, "name" to name, "format" to format)
    override fun formatAtmos(format: String) = fmt(SharedR.string.tracks_format_atmos, "format" to format)
    override fun withoutAtmos(sound: String) = fmt(R.string.how_without_atmos, "sound" to sound)
    override fun whySizeNotPlayed(size: String) = fmt(R.string.how_why_size_not_played, "size" to size)
    override fun whyRangeNotPlayed(range: String) = fmt(R.string.how_why_range_not_played, "range" to range)
    override fun whySoundNotPlayed(format: String) = fmt(R.string.how_why_sound_not_played, "format" to format)
    override fun tvDecodedUnsupported(format: String) = fmt(R.string.how_tv_decoded_unsupported, "format" to format)
    override fun tvDecodedTurnedOff(format: String) = fmt(R.string.how_tv_decoded_turned_off, "format" to format)
    override fun versionNotReady(playing: String, asked: String) =
        fmt(R.string.how_version_not_ready, "playing" to playing, "asked" to asked)
    override fun subtitlesForced(language: String) = fmt(R.string.how_subtitles_forced, "language" to language)
    override fun subtitlesForDeaf(language: String) = fmt(R.string.how_subtitles_for_deaf, "language" to language)
    override fun subtitlesForcedAndDeaf(language: String) =
        fmt(R.string.how_subtitles_forced_and_deaf, "language" to language)
    override val cantonese get() = str(R.string.subtitles_cantonese)
    override val mandarin get() = str(R.string.subtitles_mandarin)
    override val simplified get() = str(R.string.subtitles_simplified)
    override val traditional get() = str(R.string.subtitles_traditional)
    override val hongKong get() = str(R.string.subtitles_hong_kong)
    override fun subtitlesCommentary(language: String) = fmt(R.string.subtitles_commentary, "language" to language)
    override fun alsoCommentary(name: String) = fmt(R.string.subtitles_also_commentary, "name" to name)
    override fun languageVariant(language: String, variant: String) =
        fmt(R.string.subtitles_language_variant, "language" to language, "variant" to variant)
    override fun textCopy(name: String) = fmt(R.string.subtitles_text_copy, "name" to name)
    override fun numbered(name: String, number: Int) =
        fmt(R.string.subtitles_numbered, "name" to name, "number" to number.toString())
    override fun picturesNotShown(names: List<String>) = fmt(
        R.string.how_pictures_not_shown,
        "count" to names.size,
        "first" to names[0],
        "second" to names.getOrElse(1) { "" },
        "third" to names.getOrElse(2) { "" },
    )
    override fun picturesNotShownIn(count: Int) = fmt(R.string.how_pictures_not_shown_count, "count" to count)
}

internal class ResourceTechnicalWords(
    private val context: Context,
    private val locale: Locale,
) : TechnicalDetailsWords {
    override val how: HowItPlaysWords = ResourceHowWords(context, locale)
    private fun str(@StringRes id: Int): String = context.getString(id)
    private fun fmt(@StringRes id: Int, vararg args: Pair<String, Any>): String =
        MessageFormat(context.getString(id), locale).format(mapOf(*args))

    override val delivery get() = str(R.string.how_tech_delivery)
    override val video get() = str(R.string.how_tech_video)
    override val audio get() = str(R.string.how_tech_audio)
    override val originalFile get() = str(R.string.how_tech_original_file)
    override val directFile get() = str(R.string.how_tech_direct_file)
    override val hlsStream get() = str(R.string.how_tech_hls_stream)
    override val repackaged get() = str(R.string.how_tech_repackaged)
    override val reEncoded get() = str(R.string.how_tech_re_encoded)
    override val converted get() = str(R.string.how_tech_converted)
    override val sentAsItIs get() = str(R.string.how_tech_sent_as_it_is)
    override val shownInStandardRangeOnTv get() = str(R.string.how_tech_shown_standard_on_tv)
    override val convertedWithoutEnhancementLayer get() = str(R.string.how_tech_converted_without_el)
    override val baseLayerOnly get() = str(R.string.how_tech_base_layer_only)
    override val sentEnhancementLayerMayBeUnused get() = str(R.string.how_tech_sent_el_may_be_unused)
    override fun dvProfile(range: String, profile: String) =
        fmt(R.string.how_tech_dv_profile, "range" to range, "profile" to profile)
    override val decodedOnTv get() = str(R.string.how_tech_decoded_on_tv)
    override val inFile get() = str(R.string.how_tech_in_file)
    override val sidecar get() = str(R.string.how_tech_sidecar)
    override val webvtt get() = str(R.string.how_tech_webvtt)
    override val monoCap get() = str(R.string.how_tech_mono)
    override val stereoCap get() = str(R.string.how_tech_stereo)

    override fun channelsCount(count: Int) = fmt(R.string.how_tech_channels, "count" to count)
    override fun channelsWithLayout(count: Int, layout: String) =
        fmt(R.string.how_tech_channels_layout, "count" to count, "layout" to layout)
}
