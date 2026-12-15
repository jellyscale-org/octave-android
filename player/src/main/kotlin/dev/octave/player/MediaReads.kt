package dev.octave.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.FileDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import java.io.IOException
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient

/**
 * How one media link is read: a file on this device, or addresses on the link's own origin and inside its own
 * folder, read with [client]. The folder is fixed for the life of what this makes, so a load still running for a
 * link after another is loaded keeps to its own link's folder. A link at the server's root covers the whole
 * server, and any other kind of link is not played: neither has a way to be read.
 */
@OptIn(UnstableApi::class)
internal fun mediaDataSources(client: OkHttpClient, link: Uri): DataSource.Factory? {
    if (link.scheme?.lowercase() == "file") return FileDataSource.Factory()
    val guard = mediaFolderGuardOf(link) ?: return null
    val guarded = client.newBuilder().addInterceptor(guard).build()
    return OkHttpDataSource.Factory(guarded)
}

/** A request this guard refused: never asked of the server, and never asked again. */
internal class OutsideTheFolder : IOException("Refused: outside the media link's folder")

/**
 * The addresses one media link may read: its own origin and folder only. The link's folder is its path up to and
 * including the last slash. Dot segments arrive already resolved, as the client requests them.
 */
private class FolderGuard(
    private val scheme: String,
    private val host: String,
    private val port: Int,
    private val folder: String,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): okhttp3.Response {
        if (!allows(chain.request().url)) throw OutsideTheFolder()
        return chain.proceed(chain.request())
    }

    private fun allows(url: HttpUrl): Boolean {
        if (url.scheme != scheme || url.host != host || url.port != port) return false
        if (url.username.isNotEmpty() || url.password.isNotEmpty()) return false
        if (!url.encodedPath.startsWith(folder)) return false
        // An escaped slash or backslash after the folder may be decoded by the server into another folder.
        val afterFolder = url.encodedPath.substring(folder.length)
        return !afterFolder.contains("%2f", ignoreCase = true) && !afterFolder.contains("%5c", ignoreCase = true)
    }
}

// None for a link that is not on the web, or whose folder is the server's root.
private fun mediaFolderGuardOf(link: Uri): FolderGuard? {
    val scheme = link.scheme?.lowercase() ?: return null
    if (scheme != "http" && scheme != "https") return null
    val host = link.host ?: return null
    val path = link.encodedPath ?: return null
    val folder = path.substring(0, path.lastIndexOf('/') + 1)
    if (folder.isEmpty() || folder == "/") return null
    val port = link.port.takeIf { it != -1 } ?: if (scheme == "https") 443 else 80
    return FolderGuard(scheme, host, port, folder)
}
