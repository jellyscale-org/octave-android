package dev.octave.tv.lab

import android.content.Context
import android.hardware.display.DisplayManager
import android.media.MediaCodecInfo
import android.media.MediaCodecInfo.CodecProfileLevel
import android.media.MediaCodecList
import android.os.Build
import android.view.Display
import android.view.Display.HdrCapabilities
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.octave.contract.DeviceStatement
import dev.octave.contract.VideoCapability
import dev.octave.player.DeviceCapabilities
import dev.octave.player.VideoDecoder
import dev.octave.player.deviceCapabilities
import dev.octave.tv.player.PlatformCodecs
import dev.octave.tv.player.statementOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private const val DOLBY_VISION_FORMAT = "video/dolby-vision"
private const val HEVC_FORMAT = "video/hevc"
private const val SCROLL_STEP_PX = 200f

private val RAW_INSPECT_FORMATS = listOf(DOLBY_VISION_FORMAT, HEVC_FORMAT)

@Suppress("InlinedApi")
private val HDR_TYPE_NAMES = mapOf(
    HdrCapabilities.HDR_TYPE_DOLBY_VISION to "Dolby Vision",
    HdrCapabilities.HDR_TYPE_HDR10 to "HDR10",
    HdrCapabilities.HDR_TYPE_HLG to "HLG",
    HdrCapabilities.HDR_TYPE_HDR10_PLUS to "HDR10+",
)

@Suppress("InlinedApi")
private val DOLBY_VISION_PROFILE_NAMES = mapOf(
    CodecProfileLevel.DolbyVisionProfileDvavPer to "0 - DvavPer",
    CodecProfileLevel.DolbyVisionProfileDvavPen to "1 - DvavPen",
    CodecProfileLevel.DolbyVisionProfileDvheDer to "2 - DvheDer",
    CodecProfileLevel.DolbyVisionProfileDvheDen to "3 - DvheDen",
    CodecProfileLevel.DolbyVisionProfileDvheDtr to "4 - DvheDtr",
    CodecProfileLevel.DolbyVisionProfileDvheStn to "5 - DvheStn",
    CodecProfileLevel.DolbyVisionProfileDvheDth to "6 - DvheDth",
    CodecProfileLevel.DolbyVisionProfileDvheDtb to "7 - DvheDtb",
    CodecProfileLevel.DolbyVisionProfileDvheSt to "8 - DvheSt",
    CodecProfileLevel.DolbyVisionProfileDvavSe to "9 - DvavSe",
    CodecProfileLevel.DolbyVisionProfileDvav110 to "10 - Dvav110",
)

@Suppress("InlinedApi")
private val HEVC_PROFILE_NAMES = mapOf(
    CodecProfileLevel.HEVCProfileMain to "Main",
    CodecProfileLevel.HEVCProfileMain10 to "Main 10",
    CodecProfileLevel.HEVCProfileMainStill to "Main Still",
    CodecProfileLevel.HEVCProfileMain10HDR10 to "Main 10 HDR10",
    CodecProfileLevel.HEVCProfileMain10HDR10Plus to "Main 10 HDR10+",
)

/** Snapshot of raw platform decoder/display facts, Octave's statement, and every rejected/collapsed entry. */
internal data class LabCapabilitiesReport(
    val passthrough: List<String>,
    val lines: List<String>,
)

/** Reads display HDR types, raw decoders, device capabilities, and the statement off the main thread. */
internal suspend fun readLabCapabilities(context: Context): LabCapabilitiesReport = withContext(Dispatchers.IO) {
    val device = deviceCapabilities(context)
    val rejections = mutableListOf<String>()
    val statement = statementOf(device, PlatformCodecs, rejections::add)
    val lines = buildReportLines(context, device, statement, rejections)
    LabCapabilitiesReport(passthrough = device.passthrough, lines = lines)
}

private fun buildReportLines(
    context: Context,
    device: DeviceCapabilities,
    statement: DeviceStatement,
    rejections: List<String>,
): List<String> = buildList {
    add("=== Display & Audio Output ===")
    add("Raw display HDR types: ${rawDisplayHdrSummary(context)}")
    add("Octave display ranges: ${device.displayRanges.joinToString().ifEmpty { "none" }}")
    add("Reported audio passthrough: ${device.passthrough.joinToString().ifEmpty { "none" }}")
    add("Platform audio decoders: ${device.audioDecoders.joinToString().ifEmpty { "none" }}")

    add("")
    add("=== Raw MediaCodecList (DV & HEVC) ===")
    addAll(rawDecoderLines())

    add("")
    add("=== Decoders From deviceCapabilities ===")
    addAll(deviceDecoderLines(device.videoDecoders))

    add("")
    add("=== Octave Device Statement ===")
    addAll(statementLines(statement))

    add("")
    add("=== Rejected & Collapsed Capabilities (${rejections.size}) ===")
    if (rejections.isEmpty()) {
        add("none")
    } else {
        addAll(rejections)
    }
}

@Suppress("DEPRECATION")
private fun rawDisplayHdrSummary(context: Context): String {
    val display = context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
        ?: return "no default display"
    val types = display.hdrCapabilities?.supportedHdrTypes ?: return "null"
    if (types.isEmpty()) return "none"
    return types.joinToString { typeId -> "$typeId=${HDR_TYPE_NAMES[typeId] ?: "unknown"}" }
}

private fun rawDecoderLines(): List<String> {
    val decoders = runCatching {
        MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos.filterNot { it.isEncoder }
    }.getOrElse { error ->
        return listOf("MediaCodecList failed: ${error.javaClass.simpleName}: ${error.message}")
    }
    return RAW_INSPECT_FORMATS.flatMap { format ->
        val matching = decoders.filter { info -> info.supportedTypes.any { it.equals(format, ignoreCase = true) } }
        if (matching.isEmpty()) {
            listOf("$format: none")
        } else {
            matching.flatMap { info -> rawDecoderEntry(format, info) }
        }
    }
}

private fun rawDecoderEntry(format: String, info: MediaCodecInfo): List<String> = buildList {
    val kind = decoderKind(info)
    val capabilities = runCatching { info.getCapabilitiesForType(format) }.getOrNull()
    val video = capabilities?.videoCapabilities
    val sizeInfo = if (video != null) {
        "${video.supportedWidths.upper}x${video.supportedHeights.upper}"
    } else {
        "sizes unknown"
    }
    add("$format | ${info.name} ($kind) $sizeInfo")
    val profileLevels = capabilities?.profileLevels.orEmpty()
    addAll(formatRawProfiles(format, profileLevels))
}

private fun decoderKind(info: MediaCodecInfo): String {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return "hw/sw unknown"
    return when {
        info.hardwareAcceleratedAndNotSoftwareOnly() -> "hardware"
        info.isSoftwareOnly -> "software"
        else -> "hybrid/other"
    }
}

private fun MediaCodecInfo.hardwareAcceleratedAndNotSoftwareOnly(): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && isHardwareAccelerated && !isSoftwareOnly

private fun formatRawProfiles(format: String, profileLevels: Array<out CodecProfileLevel>): List<String> {
    if (profileLevels.isEmpty()) return listOf("  Profiles: none reported")
    val byProfile = profileLevels.groupBy { it.profile }.toSortedMap()
    val lines = byProfile.map { (profile, entries) ->
        val hex = formatHex(profile)
        val name = rawProfileName(format, profile)
        val maxLevel = entries.maxOfOrNull { it.level }?.takeIf { it > 0 }?.let(::formatHex) ?: "none"
        "  $hex ($name) maxLevel=$maxLevel"
    }.toMutableList()
    if (format == DOLBY_VISION_FORMAT) {
        val hasProfile7 = CodecProfileLevel.DolbyVisionProfileDvheDtb in byProfile
        lines += if (hasProfile7) {
            "  Profile 7 (0x80 DvheDtb): PRESENT"
        } else {
            "  Profile 7 (0x80 DvheDtb): ABSENT"
        }
    }
    return lines
}

private fun rawProfileName(format: String, profile: Int): String = when (format) {
    DOLBY_VISION_FORMAT -> DOLBY_VISION_PROFILE_NAMES[profile] ?: "unknown"
    HEVC_FORMAT -> HEVC_PROFILE_NAMES[profile] ?: "unknown"
    else -> "unknown"
}

private fun deviceDecoderLines(decoders: List<VideoDecoder>): List<String> {
    if (decoders.isEmpty()) return listOf("none")
    return decoders.map { decoder ->
        val hw = when (decoder.hardware) {
            true -> "hw"
            false -> "sw"
            null -> "?"
        }
        val size = if (decoder.maxWidth != null && decoder.maxHeight != null) {
            "${decoder.maxWidth}x${decoder.maxHeight}"
        } else {
            "?"
        }
        val profiles = decoder.profiles.joinToString { profile ->
            val depth = profile.bitDepth?.let { " ${it}b" }.orEmpty()
            val ranges = profile.ranges.takeIf { it.isNotEmpty() }?.joinToString("/", prefix = " [", postfix = "]").orEmpty()
            val level = profile.level?.let { " L=${formatHex(it)}" }.orEmpty()
            "${profile.name}$depth$level$ranges"
        }.ifEmpty { "none" }
        "${decoder.format} | ${decoder.name} ($hw) $size | $profiles"
    }
}

private fun statementLines(statement: DeviceStatement): List<String> = buildList {
    val video = statement.video.orEmpty()
    add("Video capabilities (${video.size}):")
    if (video.isEmpty()) add("  none") else video.forEach { add("  ${formatVideoCapability(it)}") }

    val audio = statement.audio.orEmpty()
    add("Audio capabilities (${audio.size}):")
    if (audio.isEmpty()) {
        add("  none")
    } else {
        audio.forEach { add("  ${it.codec}: max ${it.maxChannels} ch") }
    }

    add("Deliveries: ${statement.delivery.orEmpty().joinToString().ifEmpty { "none" }}")
    add("Containers: ${statement.file?.containers.orEmpty().joinToString().ifEmpty { "none" }}")
    val subtitles = statement.file?.subtitlesByContainer.orEmpty()
    for ((container, list) in subtitles) {
        add("  Subtitles ($container): ${list.joinToString()}")
    }
}

private fun formatVideoCapability(entry: VideoCapability): String {
    val profiles = entry.profiles.joinToString("/").ifEmpty { "none" }
    val ranges = entry.ranges.joinToString("/")
    val dv = entry.dolbyVisionProfiles
        ?.takeIf { it.isNotEmpty() }
        ?.joinToString("/", prefix = " dv=[", postfix = "]")
        .orEmpty()
    val fps = String.format(Locale.ROOT, "%.1f", entry.maxFrameRate)
    return "${entry.codec} profiles=[$profiles] L${entry.maxLevel} ${entry.maxWidth}x${entry.maxHeight}@${fps}fps ranges=[$ranges]$dv"
}

private fun formatHex(value: Int): String = String.format(Locale.ROOT, "0x%x", value)

/** Full-screen scrollable capabilities report with D-pad Up/Down scrolling. */
@Composable
internal fun DeviceCapabilitiesScreen(report: LabCapabilitiesReport?, modifier: Modifier = Modifier) {
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(focus)
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (event.key) {
                    Key.DirectionDown -> {
                        scope.launch { scroll.scrollBy(SCROLL_STEP_PX) }
                        true
                    }
                    Key.DirectionUp -> {
                        scope.launch { scroll.scrollBy(-SCROLL_STEP_PX) }
                        true
                    }
                    else -> false
                }
            }
            .focusable()
            .verticalScroll(scroll)
            .padding(32.dp),
    ) {
        BasicText(
            text = "Device Capabilities & Statement (Up/Down: scroll, Back: return)",
            style = labReportText(Color.White),
            modifier = Modifier.padding(bottom = 12.dp),
        )
        ReportBody(report)
    }
}

/** Compact overlay version shown during playback; Up continues cycling player overlays. */
@Composable
internal fun DeviceCapabilitiesOverlay(report: LabCapabilitiesReport?, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(24.dp)
            .background(Color.Black.copy(alpha = 0.90f))
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
    ) {
        BasicText(
            text = "Device Capabilities & Statement (Up: next overlay)",
            style = labReportText(Color.White),
            modifier = Modifier.padding(bottom = 8.dp),
        )
        ReportBody(report)
    }
}

@Composable
private fun ReportBody(report: LabCapabilitiesReport?) {
    if (report == null) {
        BasicText("Reading device capabilities...", style = labReportText(Color.LightGray))
        return
    }
    BasicText(report.lines.joinToString("\n"), style = labReportText(Color.White))
}

private fun labReportText(color: Color) = TextStyle(color = color, fontSize = 12.sp)
