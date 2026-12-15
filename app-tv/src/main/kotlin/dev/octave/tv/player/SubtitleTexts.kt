package dev.octave.tv.player

import dev.octave.playback.PickedSubtitle
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request

// A WebVTT file starts with its signature, after an optional byte order mark (https://www.w3.org/TR/webvtt1/#file-structure).
private const val SIGNATURE = "WEBVTT"
private const val BYTE_ORDER_MARK = "\uFEFF"

// The picked subtitle's text, read with the client for the server's media links, which sends no credential, reaches
// only the server's origin and follows no redirect. None if it doesn't arrive whole within `waitMs`, or isn't WebVTT.
// The link stays out of every log. Call it off the main thread.
internal fun subtitleText(client: OkHttpClient, subtitle: PickedSubtitle.Text, waitMs: Long): String? {
    val timed = client.newBuilder().callTimeout(waitMs, TimeUnit.MILLISECONDS).build()
    val request = Request.Builder().url(subtitle.link.url).build()
    val text = runCatching {
        timed.newCall(request).execute().use { answer -> answer.body.string().takeIf { answer.code == 200 } }
    }.getOrNull() ?: return null
    return text.takeIf { it.removePrefix(BYTE_ORDER_MARK).startsWith(SIGNATURE) }
}
