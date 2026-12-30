package dev.octave.tv.lab

import android.os.Bundle
import androidx.activity.ComponentActivity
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    var chosen by remember { mutableStateOf<File?>(null) }
    var playing by remember { mutableStateOf(false) }
    val file = chosen
    if (playing && file != null) {
        PlayerScreen(file, client, onBack = { playing = false })
        return
    }
    FileList(folder, lastPlayed = file) {
        chosen = it
        playing = true
    }
}

@Composable
private fun FileList(folder: File?, lastPlayed: File?, onPlay: (File) -> Unit) {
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
    val focus = remember { FocusRequester() }
    // Only when the first rows appear, so that a file copied in later does not move the focus.
    LaunchedEffect(files.isEmpty()) {
        if (files.isNotEmpty()) focus.requestFocus()
    }

    Column(Modifier.fillMaxSize().background(Color.Black).verticalScroll(rememberScrollState()).padding(48.dp)) {
        if (files.isEmpty()) BasicText("No files in test-media", style = labText(Color.White))
        for (file in files) {
            val requester = if (file == focusTarget) Modifier.focusRequester(focus) else Modifier
            key(file) { FileRow(file.name, requester) { onPlay(file) } }
        }
    }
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
