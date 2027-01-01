package dev.octave.tv.lab

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.octave.player.DolbyVisionProfile7Mode
import kotlinx.coroutines.delay
import okhttp3.OkHttpClient
import java.io.File

/** A developer tool, never in release: plays the files copied into this app's `test-media` folder. */
class LabActivity : ComponentActivity() {
    // The library asks for a client. The lab loads files only and has no INTERNET permission.
    private val client by lazy { OkHttpClient() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Asking for the folder creates it, so the app owns it before anything is copied in.
        val folder = getExternalFilesDir("test-media")
        setContent { Lab(folder, client) }
    }
}

@Composable
private fun Lab(folder: File?, client: OkHttpClient) {
    val context = LocalContext.current
    var chosen by remember { mutableStateOf<File?>(null) }
    var playing by remember { mutableStateOf(false) }
    var showingCapabilities by remember { mutableStateOf(false) }
    var focusCapabilities by remember { mutableStateOf(false) }
    var capabilities by remember { mutableStateOf<LabCapabilitiesReport?>(null) }
    var dvMode by remember { mutableStateOf(DolbyVisionProfile7Mode.MEL_TO_8_1) }

    LaunchedEffect(context, showingCapabilities) {
        if (showingCapabilities || capabilities == null) {
            capabilities = readLabCapabilities(context)
        }
    }

    val file = chosen
    if (playing && file != null) {
        PlayerScreen(file, client, dvMode, onBack = { playing = false })
        return
    }
    if (showingCapabilities) {
        BackHandler {
            showingCapabilities = false
            focusCapabilities = true
        }
        DeviceCapabilitiesScreen(capabilities)
        return
    }
    FileList(
        folder = folder,
        lastPlayed = file,
        dvMode = dvMode,
        preferCapabilitiesFocus = focusCapabilities,
        onCycleDvMode = {
            dvMode = DolbyVisionProfile7Mode.entries[(dvMode.ordinal + 1) % DolbyVisionProfile7Mode.entries.size]
        },
        onShowCapabilities = {
            focusCapabilities = false
            showingCapabilities = true
        },
        onPlay = {
            focusCapabilities = false
            chosen = it
            playing = true
        },
    )
}

@Composable
private fun FileList(
    folder: File?,
    lastPlayed: File?,
    dvMode: DolbyVisionProfile7Mode,
    preferCapabilitiesFocus: Boolean,
    onCycleDvMode: () -> Unit,
    onShowCapabilities: () -> Unit,
    onPlay: (File) -> Unit,
) {
    var files by remember { mutableStateOf(emptyList<File>()) }
    // Read again and again: neither a copy into the folder nor a relaunch with the lab already on top is sure to
    // send a lifecycle event.
    LaunchedEffect(folder) {
        while (true) {
            files = folder?.listFiles()?.filter(File::isFile)?.sortedBy(File::getName).orEmpty()
            delay(1_000)
        }
    }
    val focusTarget = lastPlayed?.takeIf { it in files } ?: files.firstOrNull()
    val capabilitiesFocus = remember { FocusRequester() }
    val fileFocus = remember { FocusRequester() }
    // Move focus when opening, when the first rows appear, or when returning from the capabilities screen.
    LaunchedEffect(files.isEmpty(), preferCapabilitiesFocus) {
        when {
            preferCapabilitiesFocus || files.isEmpty() -> capabilitiesFocus.requestFocus()
            else -> fileFocus.requestFocus()
        }
    }

    Column(Modifier.fillMaxSize().background(Color.Black).verticalScroll(rememberScrollState()).padding(48.dp)) {
        FileRow(
            name = "Device capabilities & statement",
            modifier = Modifier.focusRequester(capabilitiesFocus),
            onSelect = onShowCapabilities,
        )
        FileRow(
            name = "DV Profile 7 mode: ${dvModeLabel(dvMode)}",
            modifier = Modifier.padding(bottom = 16.dp),
            onSelect = onCycleDvMode,
        )
        if (files.isEmpty()) BasicText("No files in test-media", style = labText(Color.White))
        for (file in files) {
            val requester = if (file == focusTarget) Modifier.focusRequester(fileFocus) else Modifier
            key(file) { FileRow(file.name, requester) { onPlay(file) } }
        }
    }
}

private fun dvModeLabel(mode: DolbyVisionProfile7Mode): String = when (mode) {
    DolbyVisionProfile7Mode.OFF -> "OFF (Media3 HDR10 fallback)"
    DolbyVisionProfile7Mode.MEL_TO_8_1 -> "MEL only (libdovi -> 8.1, FEL -> HDR10)"
    DolbyVisionProfile7Mode.ALL_TO_8_1 -> "ALL - MEL + FEL (libdovi -> 8.1)"
    DolbyVisionProfile7Mode.NATIVE -> "Native, unconverted (DV decoder only, no HDR10 fallback)"
}

@Composable
private fun FileRow(name: String, modifier: Modifier, onSelect: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    BasicText(
        text = name,
        style = labText(if (focused) Color.Black else Color.White),
        modifier = modifier
            .fillMaxWidth()
            .onFocusChanged { focused = it.isFocused }
            .background(if (focused) Color.White else Color.Black)
            .clickable(onClick = onSelect)
            .padding(8.dp),
    )
}

internal fun labText(color: Color) = TextStyle(color = color, fontSize = 16.sp)
