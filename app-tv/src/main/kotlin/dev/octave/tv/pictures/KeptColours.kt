package dev.octave.tv.pictures

import android.graphics.Bitmap
import android.os.Build
import android.util.LruCache
import dev.octave.tv.ui.theme.TitleColour
import dev.octave.tv.ui.theme.colourOf
import dev.octave.tv.ui.theme.decodeColour
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Far more posters than a viewer browses in a sitting; each is a few bytes.
private const val KEPT_AT_MOST = 2_000

// Each poster's colour, worked out once and kept in memory: by server and poster name together, since two servers can
// give the same name. So a title's page usually knows its colour as it opens. The work runs off the main thread.
object KeptColours {
    private val kept = LruCache<String, TitleColour>(KEPT_AT_MOST)

    // How many times every colour was forgotten: a colour worked out before the latest time is not kept.
    @Volatile
    private var forgotten = 0

    fun kept(server: String, name: String): TitleColour? = kept.get(keyOf(server, name))

    // Every colour is forgotten, as when the server the posters came from is no longer the one signed in.
    fun forgetAll() = synchronized(kept) {
        forgotten++
        kept.evictAll()
    }

    // A card that has decoded the poster already gives its color from that picture, and answers it. The card keeps
    // its picture.
    suspend fun keepFrom(server: String, name: String, picture: Bitmap): TitleColour {
        kept(server, name)?.let { return it }
        val startedAfter = forgotten
        val colour = withContext(Dispatchers.Default) { readable(picture) { colourOf(it) } }
        keep(server, name, colour, startedAfter)
        return colour
    }

    // Kept, or fetched and worked out. Null while the poster can't be had, so it is asked again next time.
    suspend fun load(server: String, name: String, source: PictureSource): TitleColour? {
        kept(server, name)?.let { return it }
        val startedAfter = forgotten
        // Share the in-flight byte fetch when given the server's source directly; wrapped sources
        // that retry inside `fetch` already share each attempt through `fetchPatiently`.
        val raw = if (source.server == server) Pictures.fetchBytes(source, name) else source.fetch(name)
        val fetched = raw as? Fetched.Bytes ?: return null
        val colour = withContext(Dispatchers.Default) { decodeColour(fetched.bytes) } ?: return null
        keep(server, name, colour, startedAfter)
        return colour
    }

    private fun keep(server: String, name: String, colour: TitleColour, startedAfter: Int) = synchronized(kept) {
        if (startedAfter == forgotten) kept.put(keyOf(server, name), colour)
    }

    private fun keyOf(server: String, name: String) = "$server $name"
}

// A picture held by the graphics hardware can't have its pixels read, so it is read through a copy, dropped after.
private fun <T> readable(picture: Bitmap, read: (Bitmap) -> T): T {
    val onHardware = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && picture.config == Bitmap.Config.HARDWARE
    if (!onHardware) return read(picture)
    val copy = picture.copy(Bitmap.Config.ARGB_8888, false)
    try {
        return read(copy)
    } finally {
        copy.recycle()
    }
}
