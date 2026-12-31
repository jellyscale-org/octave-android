package dev.octave.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.hls.playlist.DefaultHlsPlaylistParserFactory
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParserFactory
import androidx.media3.exoplayer.upstream.ParsingLoadable
import java.io.InputStream

/**
 * Captures each HLS audio rendition's exact `STABLE-RENDITION-ID` from the multivariant playlist, keyed by the
 * rendition's `format.id` (`GROUP-ID:NAME`) so tracks are identified without relying on display name alone.
 */
@OptIn(UnstableApi::class)
internal class HlsRenditionIndex {
    private val stock = DefaultHlsPlaylistParserFactory()

    @Volatile
    private var byFormatId: Map<String, String> = emptyMap()

    val factory: HlsPlaylistParserFactory = object : HlsPlaylistParserFactory {
        override fun createPlaylistParser(): ParsingLoadable.Parser<HlsPlaylist> =
            recording(stock.createPlaylistParser())

        override fun createPlaylistParser(
            multivariantPlaylist: HlsMultivariantPlaylist,
            previousMediaPlaylist: HlsMediaPlaylist?,
        ): ParsingLoadable.Parser<HlsPlaylist> =
            recording(stock.createPlaylistParser(multivariantPlaylist, previousMediaPlaylist))
    }

    fun reset() {
        byFormatId = emptyMap()
    }

    fun of(format: Format): String? = format.id?.let(byFormatId::get)

    private fun recording(delegate: ParsingLoadable.Parser<HlsPlaylist>) =
        ParsingLoadable.Parser<HlsPlaylist> { uri: Uri, inputStream: InputStream ->
            delegate.parse(uri, inputStream).also { playlist ->
                if (playlist is HlsMultivariantPlaylist) record(playlist)
            }
        }

    private fun record(playlist: HlsMultivariantPlaylist) {
        val map = buildMap {
            for (rendition in playlist.audios) {
                val id = rendition.stableRenditionId?.takeIf { it.isNotEmpty() } ?: continue
                rendition.format.id?.let { put(it, id) }
            }
        }
        if (map.isNotEmpty()) byFormatId = map
    }
}
